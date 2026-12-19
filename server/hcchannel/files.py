"""Files between the app and Claude: names, content sniffing and the hard rules for what Claude may send.

Nothing here trusts a client: a name is cleaned to plain characters, the type comes from the first bytes and never from
the extension, and a path Claude wants to send must resolve (realpath) into the session's working folder or its own
inbox, and not into anything secret.
"""
import os
import re
import stat
import time

IMAGES = {b"\x89PNG\r\n\x1a\n": ("image/png", ".png"), b"\xff\xd8\xff": ("image/jpeg", ".jpg"),
          b"GIF87a": ("image/gif", ".gif"), b"GIF89a": ("image/gif", ".gif")}
ID_RE = re.compile(r"^[0-9a-f]{16}\Z")
# path components and file names that are never sent, wherever they are
DENY_COMPONENTS = frozenset(".ssh .gnupg .aws .kube .docker .config .git .password-store".split())
DENY_NAMES = frozenset(".netrc .npmrc .pypirc authorized_keys known_hosts kubeconfig .git-credentials .pgpass .htpasswd .my.cnf "
                       ".bash_history .zsh_history .psql_history .mysql_history .python_history .node_repl_history "
                       ".rediscli_history .lesshst .viminfo".split())
DENY_SUFFIX = (".pem", ".key", ".p12", ".pfx", ".kdbx", ".keystore", ".jks", ".ppk", ".gpg", ".p8", ".env", ".tfvars", ".kubeconfig")
# id_rsa, id_ed25519_gh ... / token.json, secrets.yml, credentials.json, service-account-x.json (not "tokenizer.py", "secretary.txt")
DENY_PATTERN = re.compile(r"^(id_(rsa|dsa|ecdsa|ed25519)|tokens?|secrets?|credentials?|service[-_]?account)([._-].*)?$")
EXAMPLE_SUFFIX = (".example", ".sample", ".template")
MAX_FILES = 500                      # files in one session folder (inbox or outbox)
OUTSIDE = "outside the working folder and the inbox of this session"
SCAN_CHUNK = 1 << 20
SCAN_OVERLAP = 512
SCAN_SECONDS = 5                     # hard time limit of the content scan of one file ...
SCAN_PER_MIB = 0.25                  # ... plus this much per MiB (a 100 MiB file takes ~3-12 s of honest scanning)
# Every repetition below has an upper bound: the run time is linear in the size, whatever the input looks like.
_SECRET = [re.compile(x) for x in (
    rb"-----BEGIN (?:[A-Z0-9]{1,20} ){0,4}PRIVATE KEY(?: BLOCK)?-----",
    rb"\b(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{20,}|sk-[A-Za-z0-9_-]{20,}|AKIA[0-9A-Z]{16}"
    rb"|xox[abprs]-[A-Za-z0-9-]{10,}|glpat-[A-Za-z0-9_-]{20,}|AIza[0-9A-Za-z_-]{35})",
    rb"(?i)\bBearer[ \t]{1,5}[A-Za-z0-9._~+/=-]{20,}",
    rb"\b[A-Za-z][A-Za-z0-9+.-]{1,10}://[^\s/:@]{1,64}:[^\s/@]{1,64}@",                     # https://user:pass@host
    rb"(?m)^[^\s:#]{1,255}:(?:\d{1,5}|\*):[^\s:]{1,255}:[^\s:]{1,255}:[^\s:]{1,255}$",       # .pgpass: five fields, numeric port
    rb"(?i)[\"'](?:password|passwd|secret|client_secret|api_?key|access_token|refresh_token|private_key)[\"'][ \t]{0,5}:[ \t]{0,5}[\"'][^\"'\n]{6,200}[\"']")]
# NAME=value / NAME: value lines (any case): KEY/SECRET/... as a whole word of the name (MONKEY does not count), then the value
_ENV = re.compile(rb"(?mi)^[ \t]{0,40}(?:export[ \t]{1,5})?(?:[A-Za-z0-9]{1,20}_){0,5}"
                  rb"(?:KEY|SECRET|PASSWORD|PASSWD|TOKEN|CREDENTIAL|APIKEY)(?:_[A-Za-z0-9]{1,20}){0,5}\d{0,3}[ \t]{0,5}[=:][ \t]{0,5}([^\n]{1,300})")
_QUOTED = re.compile(rb"""^(["'])([^"'\n]*)\1""")
_NO_VALUE = frozenset(b"none null nil true false undefined".split())
_CODE_PREFIX = (b"os.", b"config.", b"settings.", b"env.", b"self.", b"process.env.", b"ENV[", b"getenv")


class ScanTimeout(Exception):
    pass


def scan_budget(size):
    return SCAN_SECONDS + SCAN_PER_MIB * size / (1 << 20)


def _literal(value):
    """Is the right side of NAME=value / NAME: value a literal? Only these are an expression or placeholder: it contains `(`,
    `[` or `${`, it is in angle brackets, None/null/true/false, or it starts with a code prefix (os. config. settings. env.
    self. process.env. ENV[ getenv). Everything else is a literal, a dotted value like hunter2.x included. A quoted string is
    a literal unless it is a placeholder."""
    v = value.strip()
    q = _QUOTED.match(v)
    tok = q.group(2) if q else (v.split(None, 1)[0].rstrip(b",;") if v else b"")
    if len(tok) < 4 or tok.lower() in _NO_VALUE or tok.startswith(b"<") or b"${" in tok:
        return False
    if q:
        return True
    return not (any(c in tok for c in b"([") or tok.startswith(_CODE_PREFIX))


def secret_like(data, deadline=None):
    """True if these bytes contain what looks like a secret: a private key block, a well-known token, a Bearer token, a URL
    with a password, NAME=value lines, a .pgpass line, a JSON password field. A guess in the safe direction. Not scanned: what
    is packed or encoded (zip, gzip, base64, UTF-16, PDF streams) or split over several files. `deadline` (time.monotonic) ->
    ScanTimeout."""
    def late():
        if deadline is not None and time.monotonic() > deadline:
            raise ScanTimeout()
    late()
    for r in _SECRET:
        if r.search(data):
            return True
        late()
    for m in _ENV.finditer(data):
        if _literal(m.group(1)):
            return True
        late()
    return False


def secret_name(name):
    n = name.lower()
    if n.endswith(EXAMPLE_SUFFIX):                                  # .env.example, config.sample: templates, no secrets
        return False
    return n in DENY_NAMES or n.startswith(".env") or n.endswith(DENY_SUFFIX) or bool(DENY_PATTERN.match(n))


def sanitize_name(orig):
    """A plain file name stem: no directories, no dots in front, only [A-Za-z0-9._ -], at most 60 characters, never empty.
    The extension is NOT taken from here (see sniff)."""
    base = re.split(r"[\\/]", str(orig or ""))[-1]
    base = re.sub(r"[^A-Za-z0-9._ -]", "_", base)
    stem = os.path.splitext(base)[0].strip(" .")[:60]
    return re.sub(r"\.{2,}", "_", stem) or "file"


def sniff(head):
    """(mime, extension, is_image) from the first bytes. The extension the client gave is never used."""
    for magic, (mime, ext) in IMAGES.items():
        if head.startswith(magic):
            return mime, ext, True
    if head[:4] == b"RIFF" and head[8:12] == b"WEBP":
        return "image/webp", ".webp", True
    if head.startswith(b"%PDF-"):
        return "application/pdf", ".pdf", False
    if head.startswith(b"PK\x03\x04"):
        return "application/zip", ".zip", False
    try:
        if b"\x00" not in head:
            head.decode("utf-8")
            return "text/plain", ".txt", False
    except UnicodeDecodeError:
        pass
    return "application/octet-stream", ".bin", False


_REASONS = (("the path must be absolute", "not_absolute"), ("no such file", "not_found"), (OUTSIDE, "outside_workdir"),
            ("the service's own state", "service_state"), ("looks like a secret", "secret_name"),
            ("not a regular file", "not_regular"), ("has several hard links", "hardlink"))


def reason_code(why):
    """Short machine code for a refusal text (what the app gets, never a path)."""
    return next((c for t, c in _REASONS if why.startswith(t)), "refused")


def inside(real, root):
    return real == root or real.startswith(root.rstrip(os.sep) + os.sep)


def refusal(path, roots, deny_dirs=(), inbox=None):
    """Why `path` may not be sent, or None. `roots` are real paths (the working folder, the session's inbox); every part
    of the decision is on the resolved path, so `..` and symlinks cannot get out. `inbox` (the session's own) may lie inside a
    denied folder (the service's storage)."""
    if not isinstance(path, str) or not path or "\x00" in path or not os.path.isabs(path):
        return "the path must be absolute"
    try:
        real = os.path.realpath(path)
        st = os.lstat(real)
    except OSError:
        return "no such file"
    root = next((r for r in roots if inside(real, r)), None)
    if root is None:
        return OUTSIDE
    if any(inside(real, d) for d in deny_dirs) and not (inbox and inside(real, inbox)):
        return "the service's own state"
    rel = os.path.relpath(real, root).split(os.sep)
    name = rel[-1].lower()
    if any(p.lower() in DENY_COMPONENTS for p in rel[:-1]) or name in DENY_COMPONENTS or secret_name(name):
        return "looks like a secret (.env, keys, .ssh, .config ...)"
    if not stat.S_ISREG(st.st_mode):
        return "not a regular file"
    if st.st_nlink > 1:
        return "has several hard links (it may be a second name for a secret)"
    return None
