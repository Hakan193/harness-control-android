"""Configuration and paths. Defaults work without any file."""
import json
import os
import secrets
import stat
import sys

DEFAULTS = {
    "listen": {"host": "127.0.0.1", "port": 7437},   # TCP for the app (through the SSH tunnel), token required
    "unix": None,                                     # local socket for MCP shim and hooks (no token, 0600)
    "notify": {"url": "", "mode": "ntfy", "token": "", "include_text": False, "lang": "en"},
    "tmux_socket": "hc",                              # tmux -L label of the own server that hc-run uses
    "hook_wait": 100,                                 # seconds a Claude hook waits for the app's answer (hook timeout: 120)
    "poll_interval": 0.7,
    "usage": {"enabled": True, "gap": 60, "interval": 300},   # limits of Codex/Antigravity for the app: at most one call per `gap` s, the watcher asks every `interval` s
    "secret_ask_wait": 600,                           # seconds a request_secret card may stay unanswered
    "forget_after": 24 * 3600,                        # seconds after which an ended session whose tmux session is gone leaves the service's tables by itself
    "update_dir": "",                                 # folder with harness-control-<version>.apk + .sha256: the app is offered the newest one (empty = off)
    "secret_wait": 180,                               # seconds the app has to write an approved secret to the server
    # files between the app and Claude: <dir>/inbox/<session>/ (uploads), <dir>/outbox/<session>/ (copies of what Claude sends)
    "files": {"dir": None, "max_bytes": 100 * 1024 * 1024, "quota_bytes": 1024 * 1024 * 1024, "ttl_days": 7},
}


def config_dir():
    return os.path.expanduser(os.environ.get("HC_CONFIG_DIR", "~/.config/harness-control"))


def runtime_socket():
    base = os.environ.get("XDG_RUNTIME_DIR") or "/tmp/hc-%d" % os.getuid()
    return os.path.join(base, "harness-control", "channel.sock")


def load(path=None):
    path = path or os.path.join(config_dir(), "channel.json")
    cfg = json.loads(json.dumps(DEFAULTS))
    if os.path.isfile(path):
        with open(path, encoding="utf-8") as f:
            user = json.load(f)
        for k, v in user.items():
            cfg[k] = {**cfg[k], **v} if isinstance(cfg.get(k), dict) and isinstance(v, dict) else v
    cfg["unix"] = cfg["unix"] or runtime_socket()
    cfg["files"]["dir"] = cfg["files"].get("dir") or os.path.expanduser("~/.local/share/harness-control")
    cfg["token_file"] = cfg.get("token_file") or os.path.join(config_dir(), "token")
    return cfg


MIN_TOKEN = 32


def check_private_dir(path):
    """The directory must be a real directory (no symlink), ours and closed to others (no group/other bits).
    The fallback /tmp/hc-<uid> is world-creatable: somebody else could have made it first."""
    st = os.lstat(path)
    if not stat.S_ISDIR(st.st_mode):
        raise PermissionError("%s is not a directory" % path)
    if st.st_uid != os.getuid():
        raise PermissionError("%s belongs to uid %d, not to us" % (path, st.st_uid))
    if st.st_mode & 0o077:
        raise PermissionError("%s has mode %o, needs 0700" % (path, stat.S_IMODE(st.st_mode)))


def private_runtime_dirs(sock):
    """The directories that hold the socket and must pass check_private_dir (incl. the /tmp/hc-<uid> fallback base)."""
    d = os.path.dirname(sock)
    base = os.path.dirname(d)
    return [base, d] if os.path.basename(base) == "hc-%d" % os.getuid() else [d]


def read_token(cfg, create=False):
    """The app token. An empty or short token file is an error: it must never switch authentication off."""
    p = cfg["token_file"]
    if not os.path.isfile(p):
        if not create:
            return None
        d = os.path.dirname(p)
        os.makedirs(d, mode=0o700, exist_ok=True)
        tmp = os.path.join(d, ".token.%d.tmp" % os.getpid())  # complete file or none: no empty file after a crash
        fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        with os.fdopen(fd, "w") as f:
            f.write(secrets.token_urlsafe(32) + "\n")
        try:
            os.link(tmp, p)
        except FileExistsError:
            pass
        finally:
            os.unlink(tmp)
    if os.stat(p).st_mode & 0o077:  # the token is a password: others must not read it
        print("hc-channeld: token file %s had mode %04o, now 0600" % (p, stat.S_IMODE(os.stat(p).st_mode)), file=sys.stderr)
        os.chmod(p, 0o600)
    with open(p, encoding="utf-8") as f:
        tok = f.read().strip()
    if len(tok) < MIN_TOKEN:
        raise SystemExit("token file %s is empty or shorter than %d characters: delete it and run `hc-channeld init`"
                         % (p, MIN_TOKEN))
    return tok
