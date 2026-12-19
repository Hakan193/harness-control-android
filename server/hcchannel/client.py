"""Tiny HTTP-over-Unix-socket client for the local shim and the hooks, plus session discovery."""
import http.client
import json
import os
import socket

from . import config


class UnixConn(http.client.HTTPConnection):
    def __init__(self, path, timeout=5):
        super().__init__("localhost", timeout=timeout)
        self.path = path

    def connect(self):
        self.sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        self.sock.settimeout(self.timeout)
        self.sock.connect(self.path)


def sock_path():
    """HC_SOCKET if set, else the configured socket; the latter only if its directory is private and ours
    (the fallback /tmp/hc-<uid> could have been made by somebody else, who could then read the secrets we send)."""
    if os.environ.get("HC_SOCKET"):
        return os.environ["HC_SOCKET"]
    path = config.load()["unix"]
    for d in config.private_runtime_dirs(path):
        if os.path.lexists(d):
            config.check_private_dir(d)
    return path


def post(path, obj, timeout=5):
    c = UnixConn(sock_path(), timeout)
    try:
        c.request("POST", path, json.dumps(obj).encode(), {"Content-Type": "application/json"})
        r = c.getresponse()
        return json.loads(r.read() or b"{}")
    finally:
        c.close()


def whoami():
    """(session name, registration secret) from HC_SESSION and HC_SECRET, or (None, None).

    Only hc-run sets these. TMUX, TMUX_PANE and the working directory are never consulted: every process that runs
    inside some other tmux session (an agent's shell, a test) inherits them and would steer that session."""
    name, secret = os.environ.get("HC_SESSION"), os.environ.get("HC_SECRET")
    return (name, secret) if name and secret else (None, None)
