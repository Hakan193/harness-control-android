"""App/agent wire protocol v1: validation of incoming JSON objects.

Pure functions, no I/O. See PROTOKOLL.md for the full description.
"""
import re

from . import procs

VERSION = 1
MAX_TEXT = 20000
SESSION_RE = re.compile(r"^[A-Za-z0-9_.:@-]{1,64}\Z")
TOOL_RE = re.compile(r"^[a-z0-9_-]{1,32}\Z")
ID_RE = re.compile(r"^[A-Za-z0-9_-]{1,64}\Z")
NAME_RE = re.compile(r"^[A-Za-z0-9_-]{1,56}\Z")           # harness name; its tmux session is hc-<name>
SOCK_RE = re.compile(r"^hc(-[A-Za-z0-9_.-]{1,40})?\Z")      # own tmux server (-L): never the default server
SECRET_RE = re.compile(r"^[A-Za-z0-9_-]{16,64}\Z")        # registration secret (set by hc-run only)
REQ_RE = re.compile(r"^[a-km-z]{5}\Z")  # Claude Code permission request id alphabet
AGENT_RE = re.compile(r"^[A-Za-z0-9_.:-]{1,128}\Z")      # id of a subagent (Claude Code, Codex: agent_id)
ENV_NAME_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]{0,63}\Z")  # name of an environment variable (request_secret)
SECRET_STATUS = ("ok", "failed", "missing", "cancelled")   # what the app may report after writing (the service itself adds denied/timeout)
STATES = ("working", "waiting", "done", "idle")
# keys the app may press in an unrecognised menu (fallback "terminal excerpt + arrows")
KEYS = frozenset(["Up", "Down", "Left", "Right", "Enter", "Escape", "Tab", "BTab", "Space",
                  "BSpace", "C-c"] + list("0123456789yn"))


class ProtocolError(Exception):
    def __init__(self, code, detail="", reason=None):
        super().__init__(code)
        self.code, self.detail, self.reason = code, detail, reason   # reason: short machine code (files), never a path


def _str(m, k, required=True, maxlen=MAX_TEXT, rx=None):
    v = m.get(k)
    if v is None:
        if required:
            raise ProtocolError("missing_field", k)
        return None
    if not isinstance(v, str) or (not v and required) or len(v) > maxlen:
        raise ProtocolError("bad_field", k)
    if rx and not rx.match(v):
        raise ProtocolError("bad_field", k)
    return v


def _options(m):
    raw = m.get("options")
    if not isinstance(raw, list) or not 1 <= len(raw) <= 12:
        raise ProtocolError("bad_field", "options")
    out = []
    for i, o in enumerate(raw, 1):
        if isinstance(o, str):
            o = {"label": o}
        if not isinstance(o, dict):
            raise ProtocolError("bad_field", "options")
        role = o.get("role", "")
        if role not in ("", "allow", "deny"):
            raise ProtocolError("bad_field", "role")
        out.append({"id": str(i), "label": _str(o, "label", maxlen=200),
                    "hint": _str(o, "hint", required=False, maxlen=500), "role": role})
    return out


def answer_text(labels, custom):
    """The answer of a card as text for the agent: the ticked labels and the own text TOGETHER ("A; B — own text": with both,
    only the text used to arrive). A text that already starts with the ticked labels (app 0.9.2 sends it so) is passed on unchanged;
    without ticks the text, without text the labels joined by commas (as before)."""
    if not custom:
        return ", ".join(labels)
    if not labels:
        return custom
    joined = "; ".join(labels)
    return custom if custom.startswith(joined) else joined + " — " + custom


def _proc(msg):
    """{"cpid", "cstart"}: the process of Claude Code as the shim or a hook names it (procs.py), or both None. Never an error: a message with a
    bad number is a message without the claim."""
    pid, start = procs.valid(msg.get("cpid"), msg.get("cstart")) or (None, None)
    return {"cpid": pid, "cstart": start}


def parse(msg, kind):
    """Validate msg for channel `kind` ('app' | 'agent' | 'hook' | 'enroll'); return a cleaned dict.

    agent and hook messages must carry `reg`, the registration secret of their session (hc-run).

    Raises ProtocolError. Unknown fields are dropped (forward compatible), a wrong
    protocol version is refused.
    """
    out = _parse(msg, kind)
    if kind in ("agent", "hook"):
        out["reg"] = _str(msg, "reg", maxlen=64, rx=SECRET_RE)
    return out


def _parse(msg, kind):
    if not isinstance(msg, dict):
        raise ProtocolError("bad_message")
    if msg.get("v", VERSION) != VERSION:
        raise ProtocolError("unsupported_version", str(msg.get("v")))
    t = msg.get("type")
    sess = lambda req=True: _str(msg, "session", req, 64, SESSION_RE)  # noqa: E731
    if kind == "app":
        if t == "message":
            return {"type": t, "session": sess(False), "text": _str(msg, "text"),
                    "id": _str(msg, "id", False, 64, ID_RE), "dev": _str(msg, "dev", False, 64, ID_RE)}
        if t == "choose":
            sel = msg.get("selected", [])
            if not isinstance(sel, list) or not all(isinstance(s, str) and len(s) < 16 for s in sel) \
                    or len(sel) > 12:
                raise ProtocolError("bad_field", "selected")
            custom = _str(msg, "custom", False)
            if not sel and not custom:
                raise ProtocolError("missing_field", "selected|custom")
            return {"type": t, "card": _str(msg, "card", maxlen=64, rx=ID_RE), "selected": sel,
                    "custom": custom}
        if t in ("stop", "forget"):
            return {"type": t, "session": sess()}
        if t == "key":
            keys = msg.get("keys")
            if not isinstance(keys, list) or not 1 <= len(keys) <= 10 or \
                    not all(isinstance(k, str) and k in KEYS for k in keys):
                raise ProtocolError("bad_field", "keys")
            return {"type": t, "session": sess(), "keys": keys, "terminal_view": msg.get("terminal_view") is True}
        if t == "secret_result":   # the app wrote (or did not write) the approved secret to the server: only the outcome comes here, never the value
            st = msg.get("status")
            if st not in SECRET_STATUS:
                raise ProtocolError("bad_field", "status")
            return {"type": t, "card": _str(msg, "card", maxlen=64, rx=ID_RE), "status": st}
        if t == "ping":
            return {"type": t}
    elif kind == "agent":
        if t == "register":
            return {"type": t, "session": sess(), "tool": _str(msg, "tool", maxlen=32, rx=TOOL_RE),
                    "cwd": _str(msg, "cwd", False, 500),
                    "channels": msg["channels"] if isinstance(msg.get("channels"), bool) else None, **_proc(msg)}
        if t == "reply":
            fl = msg.get("files", [])
            if not isinstance(fl, list) or len(fl) > 10 or not all(isinstance(f, str) and 0 < len(f) <= 4096 for f in fl):
                raise ProtocolError("bad_field", "files")
            return {"type": t, "session": sess(), "text": _str(msg, "text", required=not fl) or "", "files": fl}
        if t == "attachment":
            return {"type": t, "session": sess(), "id": _str(msg, "id", maxlen=16, rx=re.compile(r"^[0-9a-f]{16}\Z"))}
        if t == "ask":
            return {"type": t, "session": sess(), "question": _str(msg, "question", maxlen=2000),
                    "options": _options(msg), "multi": bool(msg.get("multi", False))}
        if t == "done":
            return {"type": t, "session": sess(), "summary": _str(msg, "summary", False, 2000)}
        if t == "state":
            s = msg.get("state")
            if s not in STATES:
                raise ProtocolError("bad_field", "state")
            return {"type": t, "session": sess(), "state": s}
        if t == "secret_request":
            return {"type": t, "session": sess(), "name": _str(msg, "name", maxlen=64, rx=ENV_NAME_RE),
                    "reason": _str(msg, "reason", False, 500) or "", "target": _str(msg, "target", False, 500)}
        if t == "permission_request":
            return {"type": t, "session": sess(), "request_id": _str(msg, "request_id", maxlen=5, rx=REQ_RE),
                    "tool_name": _str(msg, "tool_name", maxlen=200),
                    "description": _str(msg, "description", False, 4000) or "",
                    "input_preview": _str(msg, "input_preview", False, 8000) or ""}
    elif kind == "hook":
        if t == "hook":
            ev = msg.get("event")
            if ev not in ("working", "waiting", "done", "ready", "approval", "idle", "ended", "start", "subagent_start", "subagent_stop", "tool"):
                raise ProtocolError("bad_field", "event")
            outcome = msg.get("outcome")
            if outcome not in (None, "failed", "aborted"):
                raise ProtocolError("bad_field", "outcome")
            return {"type": t, "tool": _str(msg, "tool", maxlen=32, rx=TOOL_RE), "event": ev,
                    "session": sess(False), "agent": _str(msg, "agent", False, 128, AGENT_RE),
                    "text": _str(msg, "text", False, MAX_TEXT), "outcome": outcome,
                    "tool_name": _str(msg, "tool_name", ev == "tool", 100), **_proc(msg)}
        if t == "hook_permission":   # Codex PermissionRequest hook: waits for the app's answer
            if not isinstance(msg.get("payload"), dict):
                raise ProtocolError("bad_field", "payload")
            return {"type": t, "tool": _str(msg, "tool", maxlen=32, rx=TOOL_RE), "session": sess(False), "payload": msg["payload"]}
    elif kind == "enroll":
        if t == "enroll":
            return {"type": t, "session": _str(msg, "session", maxlen=56, rx=NAME_RE),
                    "tool": _str(msg, "tool", maxlen=32, rx=TOOL_RE), "sock": _str(msg, "sock", maxlen=44, rx=SOCK_RE),
                    "secret": _str(msg, "secret", maxlen=64, rx=SECRET_RE)}
    raise ProtocolError("unknown_type", str(t))
