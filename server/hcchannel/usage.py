"""Limits of Codex and Antigravity for the app: `~/.config/harness-control/usage/<session>.json`.

The app reads that file every 30 s (Claude's status line writes the same file for Claude sessions). Format = what the app understands:
{"primary": {"usedPercent", "windowDurationMins", "resetsAt"}, "secondary": {...}, "planType", "quelle": "offiziell" | "geschaetzt", "estimated": bool, "stand": unix seconds}
primary = the 5-hour window, secondary = the weekly one. Nothing is made up: a tool that is not installed or not signed in, a call that fails or
an answer that cannot be read leaves the file as it is (no file: the app shows nothing). Values are never estimated here: "geschaetzt" exists only so the
file format can say it.

Codex: `codex app-server` (JSONL on stdio: initialize, initialized, account/rateLimits/read), https://learn.chatgpt.com/docs/app-server and
  openai/codex codex-rs/app-server/README.md, schema/typescript/v2/RateLimitWindow.ts + RateLimitSnapshot.ts. The server is its own process with the account's
  login, it needs no running TUI. UNVERIFIED against a real Codex (nobody is signed in on this server).
Antigravity: `agy usage --json` (https://antigravity.google/docs/cli/commands/usage). The documentation names NO field names: the parser takes only rows it can place with certainty.
"""
import calendar
import datetime
import json
import math
import os
import re
import select
import shutil
import subprocess
import tempfile
import time

from . import __version__, config
from .protocol import SESSION_RE

EXTRA_BIN = ("~/.npm-global/bin", "~/.local/bin", "~/.cargo/bin", "~/bin", "/usr/local/bin")   # the service runs with a short PATH
WINDOWS = {"primary": 300, "secondary": 10080}   # minutes: 5 hours, one week


def find_tool(name):
    """Full path of `name` in PATH or in the usual user folders, or None."""
    p = shutil.which(name)
    if p:
        return p
    for d in EXTRA_BIN:
        c = os.path.join(os.path.expanduser(d), name)
        if os.path.isfile(c) and os.access(c, os.X_OK):
            return c
    return None


def _pct(v):
    return v if isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v) and 0 <= v <= 100 else None


def _pos_int(v):
    return v if isinstance(v, int) and not isinstance(v, bool) and v > 0 else None


def _window(w):
    """{"usedPercent", "windowDurationMins", "resetsAt"} of a RateLimitWindow, or None when the percentage is not a real one."""
    if not isinstance(w, dict) or _pct(w.get("usedPercent")) is None:
        return None
    return {"usedPercent": w["usedPercent"], "windowDurationMins": _pos_int(w.get("windowDurationMins")), "resetsAt": _pos_int(w.get("resetsAt"))}


def _doc(primary, secondary, plan=None, quelle="offiziell"):
    out = {k: v for k, v in (("primary", primary), ("secondary", secondary)) if v}
    if not out:
        return None
    if isinstance(plan, str) and plan:
        out["planType"] = plan[:40]
    out.update(quelle=quelle, estimated=quelle != "offiziell")
    return out


def normalize_codex(result):
    """The answer of account/rateLimits/read (`rateLimits` = RateLimitSnapshot, or the snapshot itself, or one of `rateLimitsByLimitId`), or None."""
    if not isinstance(result, dict):
        return None
    snaps = [result.get("rateLimits"), result if "primary" in result or "secondary" in result else None]
    by = result.get("rateLimitsByLimitId")
    if isinstance(by, dict):
        snaps += [by.get("codex")] + list(by.values())
    for s in snaps:
        if isinstance(s, dict):
            d = _doc(_window(s.get("primary")), _window(s.get("secondary")), s.get("planType"))
            if d:
                return d
    return None


def _spawn(argv):
    return subprocess.Popen(argv, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=False, bufsize=0)


def _read(p, deadline):
    """The next JSON object line of the process before `deadline`, or None on timeout / end. Lines that are not JSON objects are skipped.
    Reads the raw pipe and splits lines itself: select() cannot see what a buffered reader already holds."""
    buf = getattr(p, "hcbuf", b"")
    fd = p.stdout.fileno()
    while True:
        while b"\n" in buf:
            line, _, buf = buf.partition(b"\n")
            p.hcbuf = buf
            try:
                m = json.loads(line.decode("utf-8", "replace"))
            except ValueError:
                continue
            if isinstance(m, dict):
                return m
        left = deadline - time.time()
        if left <= 0 or not select.select([fd], [], [], left)[0]:
            p.hcbuf = buf
            return None
        chunk = os.read(fd, 65536)
        if not chunk:
            p.hcbuf = buf
            return None
        buf += chunk


def _answer(p, want, deadline):
    """The response with id `want`; notifications and other lines on the way are skipped."""
    while True:
        m = _read(p, deadline)
        if m is None or m.get("id") == want and ("result" in m or "error" in m):
            return m


def codex_limits(argv=None, timeout=20):
    """Asks `codex app-server` for the account's rate limits. The normalized document, or None (not installed, not signed in, no usage for this provider, timeout, junk)."""
    if argv is None:
        exe = find_tool("codex")
        if not exe:
            return None
        argv = [exe, "app-server"]
    try:
        p = _spawn(argv)
    except OSError:
        return None
    deadline = time.time() + timeout
    try:
        def send(obj):
            p.stdin.write((json.dumps(obj) + "\n").encode())
            p.stdin.flush()
        send({"method": "initialize", "id": 0, "params": {"clientInfo": {"name": "harness-control", "title": "Harness Control", "version": __version__}}})
        r = _answer(p, 0, deadline)
        if not r or "result" not in r:
            return None
        send({"method": "initialized", "params": {}})
        send({"method": "account/rateLimits/read", "id": 1})
        r = _answer(p, 1, deadline)
        return normalize_codex(r.get("result")) if r and "result" in r else None   # an "error" (usageUnavailable ...) is no answer
    except (OSError, ValueError):
        return None
    finally:
        for step in (p.kill, lambda: p.wait(2)):
            try:
                step()
            except Exception:  # noqa: BLE001 - the process is gone either way
                pass


_FIVE = re.compile(r"(?i)\b5[\s-]*(h|hr|hrs|hour|hours)\b|five[\s-]*hour")
_WEEK = re.compile(r"(?i)week|\b7[\s-]*day")
_REMAIN = ("remainingPercent", "remaining_percent", "percentRemaining", "percent_remaining", "percentLeft")
_USED = ("usedPercent", "used_percent", "percentUsed", "percent_used")
_RESET = ("resetsAt", "resets_at", "resetAt", "reset_at", "resetTime", "reset_time")


def _when(v):
    """A reset time as Unix seconds: seconds, milliseconds or an ISO 8601 string; else None."""
    if isinstance(v, (int, float)) and not isinstance(v, bool) and v > 0:
        return int(v / 1000) if v > 1e11 else int(v)
    if isinstance(v, str):
        try:
            return calendar.timegm(datetime.datetime.fromisoformat(v.replace("Z", "+00:00")).utctimetuple())
        except ValueError:
            return None
    return None


def normalize_agy(doc):
    """`agy usage --json`. Rows (a list, or a list under limits/quotas/rows/usage/entries) with a percentage (used or remaining) and a text that says
    5-hour or weekly; the tightest row of each window wins. Anything else is left out: a count of requests is not turned into a percentage."""
    if isinstance(doc, dict):
        doc = next((doc[k] for k in ("limits", "quotas", "rows", "usage", "entries") if isinstance(doc.get(k), list)), None)
    if not isinstance(doc, list):
        return None
    best = {}
    for row in doc:
        if not isinstance(row, dict):
            continue
        used = next((_pct(row[k]) for k in _USED if k in row), None)
        if used is None:
            rem = next((_pct(row[k]) for k in _REMAIN if k in row), None)
            used = None if rem is None else 100 - rem
        text = " ".join(str(v) for v in row.values() if isinstance(v, str))
        which = "primary" if _FIVE.search(text) else "secondary" if _WEEK.search(text) else None
        if used is None or which is None:
            continue
        w = {"usedPercent": used, "windowDurationMins": WINDOWS[which], "resetsAt": next((_when(row[k]) for k in _RESET if k in row and _when(row[k])), None)}
        if which not in best or used > best[which]["usedPercent"]:
            best[which] = w
    return _doc(best.get("primary"), best.get("secondary"))


def agy_limits(timeout=30):
    exe = find_tool("agy")
    if not exe:
        return None
    try:
        r = subprocess.run([exe, "usage", "--json"], capture_output=True, text=True, timeout=timeout, stdin=subprocess.DEVNULL)
    except (OSError, subprocess.TimeoutExpired):
        return None
    if r.returncode != 0:
        return None
    try:
        return normalize_agy(json.loads(r.stdout))
    except ValueError:
        return None


# tool name (HC_TOOL of hc-run) -> function. The same account values go to every session of the tool.
FETCHERS = {"codex": codex_limits, "agy": agy_limits, "antigravity": agy_limits}


def usage_dir():
    return os.path.join(config.config_dir(), "usage")


def write(session, doc, directory=None, now=None):
    """Atomically writes the file of `session` (folder 0700, file 0600); returns its path, or None for a name that is not a plain session name."""
    if not isinstance(session, str) or not SESSION_RE.match(session) or session in (".", ".."):
        return None
    d = directory or usage_dir()
    os.makedirs(d, mode=0o700, exist_ok=True)
    os.chmod(d, 0o700)
    fd, tmp = tempfile.mkstemp(dir=d, prefix=".usage-")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            quelle = "geschaetzt" if doc.get("quelle") == "geschaetzt" else "offiziell"
            json.dump({**doc, "quelle": quelle, "estimated": quelle != "offiziell", "stand": int(now if now is not None else time.time())}, f, ensure_ascii=False)
        os.chmod(tmp, 0o600)
        path = os.path.join(d, session + ".json")
        os.replace(tmp, path)   # a link at the target is replaced, never followed
        return path
    except BaseException:
        try:
            os.unlink(tmp)
        except OSError:
            pass
        raise
