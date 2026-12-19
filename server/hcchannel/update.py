"""Update offer: the newest harness-control-<version>.apk of ONE folder (`update_dir`), with its .sha256 file.

Only a fixed file-name pattern is looked at; nothing the client sends ever becomes a path (a version is matched against what the
folder holds). Debug builds (`-debug.apk`) never match. A file without a good checksum file is not offered.
"""
import functools
import hashlib
import os
import re
import stat

MIME = "application/vnd.android.package-archive"
MAX_APK_BYTES = 256 * 1024 * 1024    # hard limit of this one download (an APK is ~70 MB); the 100 MiB `files.max_bytes` is for uploads and not used here
APK_RE = re.compile(r"^harness-control-(\d{1,4}(?:\.\d{1,4}){0,3})\.apk\Z")
SUM_RE = re.compile(r"^([0-9A-Fa-f]{64}) [ *]?(\S{1,100})[ \t]*\n?\Z")


def version_key(v):
    """'0.10.0' -> (0, 10): compared per part as numbers; trailing zeros do not count (1.0 == 1.0.0)."""
    parts = [int(x) for x in v.split(".")]
    while parts and parts[-1] == 0:
        parts.pop()
    return tuple(parts)


def newer(offered, own):
    return version_key(offered) > version_key(own)


@functools.lru_cache(maxsize=8)
def _sha256(path, size, mtime_ns):   # size and mtime are only the cache key: a changed file is hashed again
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def _regular(path):
    st = os.lstat(path)
    return st if stat.S_ISREG(st.st_mode) else None


def _read_sum(path, name):
    """The hex of `<hex>  <name>` in the checksum file, or None if the file is missing, no regular file, too big or names another file."""
    try:
        fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW)
        with os.fdopen(fd, "rb") as f:
            m = SUM_RE.match(f.read(512).decode("ascii"))
    except (OSError, UnicodeDecodeError):
        return None
    return m[1].lower() if m and m[2] == name else None


def candidates(folder):
    """The usable files, highest version first (checked one by one, only as far as the caller reads): {version, size, sha256, name, path}."""
    try:
        found = [(m[1], n) for n in os.listdir(folder) for m in [APK_RE.match(n)] if m] if folder else []
    except OSError:
        return
    for version, name in sorted(found, key=lambda f: version_key(f[0]), reverse=True):
        path = os.path.join(folder, name)
        try:
            st = _regular(path)
            claimed = _read_sum(path + ".sha256", name) if st else None
            if claimed and 0 < st.st_size <= MAX_APK_BYTES and _sha256(path, st.st_size, st.st_mtime_ns) == claimed:
                yield {"version": version, "size": st.st_size, "sha256": claimed, "name": name, "path": path}
        except OSError:
            continue


def best(folder):
    return next(candidates(folder), None)


def lookup(folder, version):
    """The file for [version] if the folder holds it (the string is only compared, never joined into a path)."""
    return next((c for c in candidates(folder) if c["version"] == version), None)
