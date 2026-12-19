"""hc-channeld: the hub between the app, Claude Code MCP shims, hooks and tmux menus.

Listens ONLY on 127.0.0.1 (TCP, bearer token) and on a 0600 Unix socket (no token).
Wire format: PROTOKOLL.md.
"""
import argparse
import hashlib
import json
import os
import queue
import re
import select
import socket
import sys
import threading
import time
import uuid
from collections import deque
from http.server import BaseHTTPRequestHandler, HTTPServer
from socketserver import ThreadingMixIn
from types import SimpleNamespace
from urllib.parse import parse_qs, urlparse
import hmac
import hashlib

import secrets
import stat

from . import __version__, claudehook, codexhook, config, files, menus, procs, protocol, snapshot, update, usage # snapshot
from .repeat import Recent
from .notify import Notifier
from .protocol import ProtocolError

LOCAL_HOST = re.compile(r"^(localhost|127\.0\.0\.1|\[::1\])(:\d+)?\Z", re.I)
APP_PATHS = ("/v1/hello", "/v1/events", "/v1/screen", "/v1/send", "/v1/upload", "/v1/upload/status")        # the app: token on every listener
FILES_PREFIX = "/v1/files/"                                                              # GET: the app fetches a file by id
UPDATE_APK = "/v1/update/apk"                                                            # GET: the newest app package of `update_dir` (token on every listener)
STATUS = {"terminal_only": 409, "still_running": 409, "too_large": 413, "quota": 413, "no_channel": 409,
          "file_not_found": 404, "files_unsafe": 500, "not_approved": 409, "cid_conflict": 409, "in_progress": 409, "too_many": 429, "offset_mismatch": 409, "checksum_mismatch": 422}
PART_RE, SHA_RE = re.compile(r"^[0-9a-f]{16}\Z"), re.compile(r"^[0-9a-f]{64}\Z")   # id of a resumable upload (chosen by the app), SHA-256 in hex
MAX_PARTS, PART_TTL = 5, 86400   # unfinished uploads kept per session, and for how long (seconds)
SUBAGENT_MAX, SUBAGENT_TTL = 200, 6 * 3600   # running subagents tracked per session; one never stopped (crash) is dropped after 6 h
SECRET_OPEN_MAX = 5                          # request_secret cards open at once per session
SECRET_FILE = re.compile(r"^(\.env(\.[A-Za-z0-9_-]{1,32})?|[A-Za-z0-9_-]{1,32}\.env)$")   # the only files a secret may be written to
CAPS = ["cid"]   # /v1/hello: what this service can beyond protocol 1. cid = repeats are recognised (message `id` + `dev`, upload `cid` + `dev`)
HTTP_HOOK = "/v1/hook/claude"   # Claude Code's `type: http` hook: the session secret in X-HC-Secret instead of the app token
LOCAL_PATHS = ("/v1/enroll", "/v1/hook", "/v1/hook/permission", "/v1/agent/out", "/v1/agent/stream")            # hc-run, hooks, hc-mcp: Unix socket only


_SHORT = ("command", "file_path", "notebook_path", "url", "pattern", "query", "skill", "path", "prompt")


def readable_request(tool, preview, description=""):
    """Lines of an approval card in plain German/English words: Bash -> `Befehl ausführen: <command>`, other tools -> the name
    plus one short value (file, URL, pattern ...). The raw JSON of the request is never shown. Works on cut-off JSON, too."""
    preview = preview or ""
    try:
        args = json.loads(preview) if preview.strip() else None
    except ValueError:
        args = None
    args = args if isinstance(args, dict) else None

    def field(k):
        if args is not None:
            return args[k] if isinstance(args.get(k), str) else None
        m = re.search(r'"%s"\s*:\s*"((?:[^"\\]|\\.)*)' % k, preview)   # JSON cut off by the sender
        if not m:
            return None
        try:
            return json.loads('"%s"' % m.group(1))
        except ValueError:
            return m.group(1)

    def one(v, n=240):
        return re.sub(r"\s+", " ", re.sub(r"[\x00-\x1f\x7f]", " ", v)).strip()[:n]
    desc = one(description or field("description") or "")
    if tool == "Bash" and field("command"):
        head = "Befehl ausführen: " + one(field("command"))
    else:
        val = next((one(field(k)) for k in _SHORT if field(k)), "")
        if not val and args is None and preview.strip() and not preview.lstrip().startswith("{"):
            val = one(preview, 120)
        head = "%s: %s" % (one(tool, 60), val) if val else one(tool, 60)
    return [head] + ([desc] if desc and desc != head else [])


class Hub:
    PROOF_GONE_SECONDS = 3   # own choice: a process that the shim or a hook named is PROVEN gone (pid + start time); this only covers a scan and a hook in flight
    SHIM_GONE_SECONDS = 30   # own choice: mcp_shim.stream reconnects after at most 15 s (backoff cap), so 30 s leaves it two tries
    def __init__(self, cfg=None, notifier=None, tmux=menus.tmux_run, sleep=time.sleep):
        self.cfg = cfg or config.load()
        self.notifier = notifier
        self.tmux, self.sleep = tmux, sleep
        self.lock = threading.RLock()
        self.seq = 0
        self.ring = deque(maxlen=500)
        self.subs = set()           # app SSE queues
        self.agents = {}            # session -> queue of events for the MCP shim
        self.sessions = {}          # name -> {session, tool, tmux, cwd, state, channel}
        self.reg = {}               # name -> {secret, sock}: enrolled sessions, the ONLY tmux targets there are
        self.home = os.path.realpath(os.path.expanduser("~"))
        self.deny_dirs = [os.path.realpath(config.config_dir()),
                          os.path.realpath(os.path.dirname(self.cfg.get("unix") or "/nonexistent"))]
        self.workdir = {}           # session -> real path of the folder tmux started it in (never from the client)
        self.out_files = {}         # id -> record of a file Claude sent
        self.reserved = {}          # (inbox|outbox, session) -> [bytes, files] promised to running transfers (quota)
        self.now = time.time        # the clock (tests replace it)
        self.recent = Recent(self.lock, lambda: self.now(), lambda: os.path.join(self._fcfg()["dir"], "outbox", "recent.json"), lambda *a, **k: self.log(*a, **k))
        self.logger = lambda line: None   # main() sets the journal writer; values are logged as codes, never as content
        self.sent_at = {}           # claude session -> when we last pasted a text; cleared by the next UserPromptSubmit
        self.input_state = {}       # claude session -> "ready" | "working" | "approval", from the last hook event only
        self.cards = {}             # id -> card dict
        self.seen = {}              # session -> [candidate fingerprint, count] (watcher debounce)
        self.last_done = {}
        self.subagents = {}         # session -> {agent id: when it started}: the running subagents
        self.usage_fetchers = {}    # tool -> function that returns the account's limits (usage.py); serve() fills it, a bare Hub never asks anybody
        self.usage_dir = None       # where the files go (default: ~/.config/harness-control/usage)
        self.usage_at, self.usage_running, self.usage_threads = {}, set(), []
        self.uploading = set()      # (session, upload id) of resumable uploads that are being received right now
        self.turn_open = set() # sessions whose turn began with a text from the app and has had no reply/ask/secret request yet
        self.no_switch = set() # sessions whose shim says Claude runs WITHOUT the channel switch (an ordinary MCP server: its notifications are dropped)
        self.turn_start = {} # session -> (commit of the folder when the turn began, when)
        self.ended_at = {}          # session -> when it was last reported ended (for `forget_after`)
        self.proc = {}              # session -> [(pid, start time), ...] its Claude Code processes (oldest first, at most MAX_CLAIMS), as the shim or a hook named them and we verified them
        self.life = {}              # session -> last sign of life: enrolled, shim opened or closed, any hook. The 30 s of `_end_if_process_gone` count from it

    # ------------------------------------------------------------ events
    def log(self, event, **kv):
        """One journal line `event k=v ...`. Values are cut to plain characters: no line breaks, no escape codes, no text of
        chats, files or approvals, no paths."""
        self.logger(" ".join([event] + ["%s=%s" % (k, re.sub(r"[^A-Za-z0-9_.:@/,-]", "?", str(v))[:80]) for k, v in kv.items()]))

    def _journal(self, ev):
        t = ev["type"]
        if t == "choice":
            self.log("card_opened", session=ev["session"], source=ev["source"], kind=ev["kind"])
        elif t == "choice_resolved":
            self.log("card_resolved", session=ev["session"], by=ev["by"], selected=",".join(ev.get("selected") or []))
        elif t == "file_refused":
            self.log("file_refused", session=ev["session"], code=ev["code"], reason=ev["reason"])
        elif t == "state" and ev["state"] == "ended":
            self.log("session_ended", session=ev["session"])

    def publish(self, type, _ring=True, **kw):
        """_ring=False: to the connected apps only, not into the 500 events a reconnect replays (the tool line of W1: a long turn would push cards and messages out)."""
        with self.lock:
            self.seq += 1
            ev = {"v": protocol.VERSION, "seq": self.seq, "ts": round(time.time(), 3), "type": type, **kw}
            if _ring:
                self.ring.append(ev)
            self._journal(ev)
            for q in list(self.subs):
                q.put(ev)
            if type == "choice_resolved":   # the card is marked resolved before this is called (every caller)
                self._sync_cards(ev["session"])
        if self.notifier:
            self.notifier.maybe(ev)
        return ev

    def _sync_cards(self, name):
        """The number of open cards of a session rides on its session/state events (`cards`): the app shows a card as a sign of its own, next to
        "working". A change of the number alone is a state event with the same state."""
        with self.lock:
            s = self.sessions.get(name)
            if not s:
                return
            n = sum(1 for c in self.cards.values() if c["status"] != "resolved" and c["event"]["session"] == name)
            if s.get("cards", 0) == n:
                return
            s["cards"] = n
            self.publish("state", session=name, state=s["state"], subagents=s.get("subagents", 0), cards=n)

    def snapshot(self):
        with self.lock:
            return {"v": protocol.VERSION, "seq": self.seq, "type": "snapshot",
                    "server": __version__, "sessions": list(self.sessions.values()),
                    "cards": [c["event"] for c in self.cards.values() if c["status"] != "resolved"]}

    def subscribe(self, since=None):
        q = queue.Queue()
        with self.lock:
            q.put(self.snapshot())
            if since is not None:
                for ev in self.ring:
                    if ev["seq"] > since:
                        q.put(ev)
            self.subs.add(q)
        return q

    # ------------------------------------------------------------ sessions
    def _session(self, name):
        with self.lock:
            if name is None:
                if len(self.sessions) != 1:
                    raise ProtocolError("session_required")
                return next(iter(self.sessions.values()))
            if name not in self.sessions:
                raise ProtocolError("unknown_session", name)
            return self.sessions[name]

    def _upsert(self, name, tool=None, tmux=None, cwd=None, force=False, approvals=None):
        with self.lock:
            new = name not in self.sessions
            s = self.sessions.setdefault(name, {"session": name, "tool": tool or "default", "tmux": None,
                                                "cwd": None, "state": "idle", "channel": False,
                                                "approvals": "terminal", "subagents": 0, "cards": 0})
            before = dict(s)
            s.update({k: v for k, v in (("tool", tool), ("tmux", tmux), ("cwd", cwd), ("approvals", approvals)) if v})
            if new or force or s != before:
                self.publish("session", **s)
        return s

    def _state(self, name, state, **extra):
        with self.lock:
            s = self.sessions[name]
            if s["state"] == state:
                return
            s["state"] = state
            n = s.get("subagents", 0)
            cards = s.get("cards", 0)
        self.publish("state", session=name, state=state, subagents=n, cards=cards, **extra)

    def _subagent(self, name, agent, running):
        """The set of running subagents of a session by id (never counted blindly: an event twice or a stop that was never seen
        cannot skew it). The app gets the number in a state event; "waiting for subagents" is its decision."""
        with self.lock:
            now = self.now()
            run = {k: t for k, t in self.subagents.setdefault(name, {}).items() if now - t < SUBAGENT_TTL}
            if running:
                run.pop(agent, None)
                run[agent] = now
                while len(run) > SUBAGENT_MAX:
                    run.pop(next(iter(run)))
            else:
                run.pop(agent, None)
            self.subagents[name] = run
            self._set_subagents(name, len(run))

    def _set_subagents(self, name, n):
        with self.lock:
            s = self.sessions[name]
            if s.get("subagents", 0) == n:
                return
            s["subagents"] = n
            state = s["state"]
        self.publish("state", session=name, state=state, subagents=n, cards=s.get("cards", 0))

    def _to_agent(self, name, item):
        q = self.agents.get(name)
        if not q:
            return False
        q.put(item)
        return True

    # ------------------------------------------------------------ enrollment (hc-run, Unix socket only)
    def enroll(self, msg):
        """A tmux session becomes a target only here: it must be hc-<name> on an own tmux server (-L hc*) AND carry
        the same secret in its tmux environment (hc-run puts it there). Nothing is derived from the caller's environment."""
        m = protocol.parse(msg, "enroll")
        name, sock, secret = m["session"], m["sock"], m["secret"]
        target = "=hc-" + name
        try:
            old = self.reg.get(name)
            if old and old["sock"] != sock and self.tmux(["-L", old["sock"], "has-session", "-t", target])[0] == 0:
                raise ProtocolError("already_enrolled", name)  # the same name on another tmux server must not take over
            rc, out = self.tmux(["-L", sock, "show-environment", "-t", target, "HC_SECRET"])
        except (menus.TmuxError, OSError) as e:
            raise ProtocolError("tmux_error", str(e))
        if rc != 0 or not hmac.compare_digest(out.strip().encode(), ("HC_SECRET=" + secret).encode()):
            raise ProtocolError("not_a_harness_session", name)
        with self.lock:
            self.reg[name] = {"secret": secret, "sock": sock}
            self.workdir.pop(name, None)
            self.sent_at.pop(name, None)
            self.input_state.pop(name, None)   # a new enrollment is a new process: nothing is known about it
            self.subagents.pop(name, None)
            self.turn_open.discard(name)
            self.no_switch.discard(name)
            self.life[name] = self.now()
            self.proc.pop(name, None)   # a new enrollment is a new process: the one named before is not it
            if name in self.sessions:
                self.sessions[name]["subagents"] = 0
        self._upsert(name, m["tool"], "hc-" + name)
        if self.sessions[name]["state"] == "ended":   # the same name started again
            self._state(name, "idle")
        self._learn_workdir(name, sock)
        self.log("enroll", session=name, tool=m["tool"])
        return {"ok": True}

    def _learn_workdir(self, name, sock):
        """The working folder is what tmux says the session was started in. A folder that is the home directory or above it
        gives no folder access at all (it would reach ~/.ssh and everything else); the inbox still works."""
        try:
            rc, out = self.tmux(["-L", sock, "display-message", "-p", "-t", "=hc-%s:" % name, "#{session_path}"])
        except (menus.TmuxError, OSError):
            return
        p = os.path.realpath(out.strip()) if rc == 0 and out.strip().startswith("/") else None
        if p and p != "/" and not files.inside(self.home, p):
            self.workdir[name] = p

    # ------------------------------------------------------------ files
    def _fcfg(self):
        return self.cfg["files"]

    def _fdir(self, kind, session, create=True):
        """<files dir>/<kind>/<session>: real directories only (no symlinks), ours, the session folder private (0700)."""
        base = self._fcfg()["dir"]
        d = os.path.join(base, kind, session)
        if not create and not os.path.lexists(d):
            return None
        try:
            if create:
                os.makedirs(os.path.join(base, kind), exist_ok=True)
            for p in (base, os.path.join(base, kind)):
                st = os.lstat(p)
                if not stat.S_ISDIR(st.st_mode) or st.st_uid != os.getuid():
                    raise PermissionError(p)
            if create and not os.path.lexists(d):
                try:
                    os.mkdir(d, 0o700)
                except FileExistsError:                       # another upload made it a moment ago
                    pass
            if os.path.lexists(d):
                config.check_private_dir(d)
            elif create:
                raise PermissionError(d)
            else:
                return None
        except OSError as e:
            raise ProtocolError("files_unsafe", str(e)[:120])
        return d

    def _reserve(self, kind, session, d, nbytes):
        """Quota and file count are decided under one lock together with what running transfers already promised, so parallel
        transfers cannot all pass the check and overrun it. Pair with _release."""
        cfg = self._fcfg()
        with self.lock:
            used = count = 0
            for n in os.listdir(d):
                if n.startswith(".part-"):                       # a running transfer: it is in `reserved`
                    continue
                try:
                    st = os.lstat(os.path.join(d, n))
                except OSError:
                    continue
                count += 1
                used += st.st_size if stat.S_ISREG(st.st_mode) else 0
            r = self.reserved.setdefault((kind, session), [0, 0])
            if count + r[1] >= files.MAX_FILES:
                raise ProtocolError("quota", "at most %d files per session" % files.MAX_FILES, "quota")
            if used + r[0] + nbytes > cfg["quota_bytes"]:
                raise ProtocolError("quota", "session quota %d bytes" % cfg["quota_bytes"], "quota")
            r[0] += nbytes
            r[1] += 1

    def _release(self, kind, session, nbytes):
        with self.lock:
            r = self.reserved[(kind, session)]
            r[0] -= nbytes
            r[1] -= 1

    @staticmethod
    def _public(rec):
        return {k: rec[k] for k in ("id", "name", "mime", "size", "image")}

    def receive_file(self, session, orig_name, length, read, text="", cid="", dev=""):
        """An upload from the app. With a `cid` (and optional `dev`) a repeat of the same upload is recognised: it stores nothing, announces
        nothing and gets the first answer + `duplicate`; the same cid with other content is `cid_conflict`."""
        if not cid:
            return self._receive_checked(session, orig_name, length, read, text)
        if session not in self.reg:
            raise ProtocolError("unknown_session", "")
        h = hashlib.sha256()

        def hashed(n):
            b = read(n)
            h.update(b)
            return b
        old = self.recent.claim(session, dev, "f", cid)
        if old:
            return self._file_again(old, orig_name, length, hashed, h, text)
        try:
            rec = self._receive_checked(session, orig_name, length, hashed, text)
        except BaseException:
            self.recent.drop(session, dev, "f", cid)
            raise
        self._remember(session, dev, "f", cid, self._file_fp(h, orig_name, text), self._public(rec))
        return rec

    @staticmethod
    def _file_fp(h, orig_name, text):
        return hashlib.sha256(("%s\0%s\0%s" % (h.hexdigest(), orig_name or "", (text or "")[:2000])).encode("utf-8", "surrogatepass")).hexdigest()

    def _file_again(self, old, orig_name, length, hashed, h, text):
        """The body of a repeat is read to its end (the connection stays usable) and compared by its digest, then dropped."""
        if not isinstance(length, int) or isinstance(length, bool) or not 0 < length <= self._fcfg()["max_bytes"]:
            raise ProtocolError("bad_field", "length")
        self._drain(length, hashed)
        return self.recent.again(old, self._file_fp(h, orig_name, text))

    @staticmethod
    def _drain(length, read):
        left = length
        while left > 0:
            chunk = read(min(65536, left))
            if not chunk:
                raise ProtocolError("bad_field", "body is shorter than Content-Length")
            left -= len(chunk)

    def _receive_checked(self, session, orig_name, length, read, text):
        """An upload from the app, streamed to <inbox>/<session>/<random>_<clean name><extension from the content>, 0600."""
        if session not in self.reg:
            raise ProtocolError("unknown_session", "")
        if not (self.agents.get(session) and self.sessions.get(session, {}).get("channel")): # an open stream of a shim without the channel switch is no channel
            raise ProtocolError("no_channel", "Claude is not connected through the channel: the file would not reach it")
        cfg = self._fcfg()
        if not isinstance(length, int) or isinstance(length, bool) or length < 0:
            raise ProtocolError("bad_field", "length")
        if length > cfg["max_bytes"]:
            raise ProtocolError("too_large", "limit %d bytes" % cfg["max_bytes"])
        if length == 0:
            raise ProtocolError("bad_field", "an empty file is not sent")
        d = self._fdir("inbox", session)
        self._reserve("inbox", session, d, length)
        try:
            return self._receive(session, orig_name, length, read, text, d)
        finally:
            self._release("inbox", session, length)

    def _receive(self, session, orig_name, length, read, text, d):
        fid = secrets.token_hex(8)
        tmp = os.path.join(d, ".part-" + fid)
        fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
        head, got = b"", 0
        try:
            with os.fdopen(fd, "wb") as f:
                while got < length:
                    b = read(min(65536, length - got))
                    if not b:
                        break
                    if not head:
                        head = b[:4096]
                    f.write(b)
                    got += len(b)
            if got != length:
                raise ProtocolError("bad_field", "body is %d bytes, Content-Length said %d" % (got, length))
            return self._publish_upload(session, d, tmp, fid, orig_name, got, head, text)
        except BaseException:
            try:
                os.unlink(tmp)
            except OSError:
                pass
            raise

    def _publish_upload(self, session, d, tmp, fid, orig_name, got, head, text):
        """A complete upload in `tmp`: name and type from the content, final name, then Claude and the app are told."""
        mime, ext, image = files.sniff(head)
        name = files.sanitize_name(orig_name) + ext
        final = os.path.join(d, "%s_%s" % (fid, name))
        os.rename(tmp, final)
        rec = {"id": fid, "name": name, "mime": mime, "size": got, "image": image, "path": final}
        text = (text or "")[:2000]
        mid = uuid.uuid4().hex[:8]
        self._to_agent(session, {"type": "message", "id": mid, "text": text, "attachment": rec})
        self.publish("message", session=session, id=mid, role="user", text=text, files=[self._public(rec)])
        self.turn_open.add(session) # a file without text starts a turn as well; an answer at the terminal only becomes the bubble
        self._state(session, "working")
        self.cleanup_files()
        return rec

    # ---- resumable upload: the app names the upload (16 hex), sends from `offset` and says `total` and the SHA-256 of the whole file;
    # what arrived is kept as .part-<id> (1 day), the next try asks `upload_status` and sends the rest. The checksum decides at the end.
    def upload_status(self, session, uid):
        """Bytes of the upload `uid` that the service holds (0: none)."""
        if session not in self.reg:
            raise ProtocolError("unknown_session", "")
        if not isinstance(uid, str) or not PART_RE.match(uid):
            raise ProtocolError("bad_field", "upload")
        d = self._fdir("inbox", session, create=False)
        if not d:
            return 0
        try:
            st = os.lstat(os.path.join(d, ".part-" + uid))
        except OSError:
            return 0
        return st.st_size if stat.S_ISREG(st.st_mode) and st.st_uid == os.getuid() else 0

    def receive_part(self, session, orig_name, length, read, text, uid, offset, total, sha, cid="", dev=""):
        """A piece of a resumable upload. With a `cid` the memory of repeats works here as well (one try per cid, as for a whole file): a
        piece that fails frees the key, so the next piece from the same offset is simply the next try; only the try that completes the
        file is remembered, and a repeat of the finished upload is answered `duplicate` (its body is read and dropped)."""
        if session not in self.reg:
            raise ProtocolError("unknown_session", "")
        if not isinstance(uid, str) or not PART_RE.match(uid) or not isinstance(sha, str) or not SHA_RE.match(sha):
            raise ProtocolError("bad_field", "upload|sha256")
        if any(not isinstance(v, int) or isinstance(v, bool) for v in (length, offset, total)):
            raise ProtocolError("bad_field", "offset|total")
        if total > self._fcfg()["max_bytes"]:
            raise ProtocolError("too_large", "limit %d bytes" % self._fcfg()["max_bytes"])
        if not 0 <= offset < total or length != total - offset:
            raise ProtocolError("bad_field", "offset, total and Content-Length do not fit")
        if not cid:
            return self._part_checked(session, orig_name, length, read, text, uid, offset, total, sha)
        fp = self._file_fp(SimpleNamespace(hexdigest=lambda: sha), orig_name, text)   # the same digest as a whole-file upload of this content
        old = self.recent.claim(session, dev, "f", cid)
        if old:
            self._drain(length, read)
            return self.recent.again(old, fp)
        try:
            rec = self._part_checked(session, orig_name, length, read, text, uid, offset, total, sha)
        except BaseException:
            self.recent.drop(session, dev, "f", cid)
            raise
        self._remember(session, dev, "f", cid, fp, self._public(rec))
        return rec

    def _part_checked(self, session, orig_name, length, read, text, uid, offset, total, sha):
        if not (self.agents.get(session) and self.sessions.get(session, {}).get("channel")): # an open stream of a shim without the channel switch is no channel
            raise ProtocolError("no_channel", "Claude is not connected through the channel: the file would not reach it")
        d = self._fdir("inbox", session)
        with self.lock:
            if (session, uid) in self.uploading:
                raise ProtocolError("busy", "this upload is being received")
            self.uploading.add((session, uid))
        try:
            self._reserve("inbox", session, d, total)   # the whole file counts, not only the rest
            try:
                return self._receive_part(session, orig_name, length, read, text, d, uid, offset, total, sha)
            finally:
                self._release("inbox", session, total)
        finally:
            with self.lock:
                self.uploading.discard((session, uid))

    def _receive_part(self, session, orig_name, length, read, text, d, uid, offset, total, sha):
        part = os.path.join(d, ".part-" + uid)
        if offset == 0:
            if sum(1 for n in os.listdir(d) if n.startswith(".part-") and n != ".part-" + uid) >= MAX_PARTS:
                raise ProtocolError("quota", "at most %d unfinished uploads per session" % MAX_PARTS, "quota")
            flags = os.O_WRONLY | os.O_CREAT | os.O_TRUNC | os.O_NOFOLLOW
        else:
            flags = os.O_WRONLY | os.O_NOFOLLOW
        try:
            fd = os.open(part, flags, 0o600)
        except FileNotFoundError:
            raise ProtocolError("offset_mismatch", "received=0")
        except OSError as e:
            raise ProtocolError("files_unsafe", str(e)[:120])
        try:
            st = os.fstat(fd)
            if not stat.S_ISREG(st.st_mode) or st.st_uid != os.getuid():
                raise ProtocolError("files_unsafe", "not our file")
            if st.st_size != offset:
                raise ProtocolError("offset_mismatch", "received=%d" % st.st_size)
            os.lseek(fd, offset, os.SEEK_SET)
            got = 0
            while got < length:
                b = read(min(65536, length - got))
                if not b:
                    break
                os.write(fd, b)
                got += len(b)
        finally:
            os.close(fd)
        if got != length:   # the connection dropped: what arrived stays for the next try
            raise ProtocolError("bad_field", "body is %d bytes, Content-Length said %d" % (got, length))
        h, head = hashlib.sha256(), b""
        with open(part, "rb") as f:
            for chunk in iter(lambda: f.read(1 << 20), b""):
                head = head or chunk[:4096]
                h.update(chunk)
        if h.hexdigest() != sha:
            os.unlink(part)   # a file that is not what the app announced is never handed on
            raise ProtocolError("checksum_mismatch", "")
        try:
            return self._publish_upload(session, d, part, secrets.token_hex(8), orig_name, total, head, text)
        except BaseException:
            try:
                os.unlink(part)
            except OSError:
                pass
            raise

    def _deny(self):
        return self.deny_dirs + [os.path.realpath(self._fcfg()["dir"])]

    @staticmethod
    def _workdir_bad(wd, deny):
        """Why a working folder gives no folder access at all, or None: it lies in a secret folder (.aws, .config, .ssh ...)
        or in the service's own folders."""
        if any(p.lower() in files.DENY_COMPONENTS for p in wd.split(os.sep)):
            return "the working folder is inside a secret folder (.ssh, .config, .aws ...)"
        if any(files.inside(wd, d) for d in deny):
            return "the working folder is inside the service's own folders"
        return None

    @staticmethod
    def _workdir_reason(bad):
        return "workdir_secret_folder" if "secret folder" in bad else "workdir_service_folder"

    def _check_send(self, session, path):
        if session not in self.reg:
            raise ProtocolError("unknown_session", "")
        deny, wd = self._deny(), self.workdir.get(session)
        bad = self._workdir_bad(wd, deny) if wd else None
        inbox = self._fdir("inbox", session, create=False)
        inbox = os.path.realpath(inbox) if inbox else None
        roots = ([wd] if wd and not bad else []) + ([inbox] if inbox else [])
        why = files.refusal(path, roots, deny, inbox)
        if why == files.OUTSIDE and bad:
            raise ProtocolError("workdir_refused", "%s: %s" % (str(path)[:200], bad), self._workdir_reason(bad))
        if why:
            raise ProtocolError("file_refused", "%s: %s" % (str(path)[:200], why), files.reason_code(why))
        return os.path.realpath(path)

    def _copy_out(self, session, real):
        """A private copy under <outbox>/<session>/ made now: what the app downloads is this copy, so a swap afterwards
        (symlink, other content) changes nothing. The copy is made from an fd opened without following links; the fd must
        still be the file that was checked (/proc/self/fd names its path: a folder swapped for a link, or the file moved,
        shows), and the content is scanned for secrets while it is copied."""
        cfg = self._fcfg()

        def refuse(why, reason):
            raise ProtocolError("file_refused", "%s: %s" % (real[:200], why), reason)
        try:
            fd = os.open(real, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)   # a fifo must not block the service
        except OSError as e:
            refuse(e.strerror, "unreadable")
        with os.fdopen(fd, "rb") as src:
            st = os.fstat(src.fileno())
            if not stat.S_ISREG(st.st_mode) or st.st_size > cfg["max_bytes"]:
                refuse("not a regular file or larger than %d bytes" % cfg["max_bytes"],
                       "not_regular" if not stat.S_ISREG(st.st_mode) else "too_large")
            if st.st_size == 0:
                refuse("an empty file is not sent", "empty")
            if st.st_nlink > 1:
                refuse("has several hard links (it may be a second name for a secret)", "hardlink")
            try:
                opened = os.readlink("/proc/self/fd/%d" % src.fileno())
            except OSError:
                opened = None
            if opened != real:
                refuse("the path changed while the file was being sent", "changed")
            d = self._fdir("outbox", session)
            self._reserve("outbox", session, d, st.st_size)
            try:
                return self._copy_checked(session, real, src, st.st_size, d)
            finally:
                self._release("outbox", session, st.st_size)

    def _copy_checked(self, session, real, src, allowed, d):
        fid = secrets.token_hex(8)
        tmp = os.path.join(d, ".part-" + fid)
        out = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
        size, head, tail = 0, None, b""
        deadline = time.monotonic() + files.scan_budget(allowed)
        try:
            with os.fdopen(out, "wb") as o:
                while True:
                    chunk = src.read(files.SCAN_CHUNK)
                    if not chunk:
                        break
                    size += len(chunk)
                    if size > allowed:                                  # the size seen at fstat time (max_bytes was checked there)
                        raise ProtocolError("file_refused", "%s: the file grew while it was being copied" % real[:200], "grew")
                    try:
                        found = files.secret_like(tail + chunk, deadline)
                    except files.ScanTimeout:
                        raise ProtocolError("file_refused", "%s: scan_timeout (the content check took too long)" % real[:200],
                                            "scan_timeout")
                    if found:
                        raise ProtocolError("file_refused", "%s: the content looks like a secret (key, token, password)" % real[:200],
                                            "secret_content")
                    head = head if head is not None else chunk[:4096]
                    tail = chunk[-files.SCAN_OVERLAP:]
                    o.write(chunk)
            stem, ext = os.path.splitext(os.path.basename(real))
            mime, sext, image = files.sniff(head or b"")
            ext = ext.lower() if re.fullmatch(r"\.[a-z0-9]{1,8}", ext.lower()) and not image else sext
            name = files.sanitize_name(stem) + ext
            dst = os.path.join(d, "%s_%s" % (fid, name))
            os.rename(tmp, dst)
        except BaseException:
            try:
                os.unlink(tmp)
            except OSError:
                pass
            raise
        rec = {"id": fid, "name": name, "mime": mime, "size": size, "image": image, "path": dst, "session": session}
        self.out_files[fid] = rec
        while len(self.out_files) > 500:
            self.out_files.pop(next(iter(self.out_files)))
        return rec

    def export_file(self, session, path):
        return self._copy_out(session, self._check_send(session, path))

    def file_path(self, session, fid, inbox_only=False):
        """(path, record) of a file of this session by id, or ProtocolError(file_not_found). Ids are 16 hex characters; the
        session binds: a file of another session is not found."""
        nf = ProtocolError("file_not_found", "")
        if session not in self.reg or not isinstance(fid, str) or not files.ID_RE.match(fid):
            raise nf
        rec = None if inbox_only else self.out_files.get(fid)
        if rec and rec["session"] == session:
            path = rec["path"]
        else:
            d = self._fdir("inbox", session, create=False)
            if not d:
                raise nf
            hit = [n for n in os.listdir(d) if n.startswith(fid + "_")]
            if len(hit) != 1:
                raise nf
            path = os.path.join(d, hit[0])
            rec = {"name": hit[0][17:]}
        try:
            st = os.lstat(path)
        except OSError:
            raise nf
        if not stat.S_ISREG(st.st_mode):
            raise nf
        rec = {**rec, "size": st.st_size, "id": fid}
        return path, rec

    def cleanup_files(self, now=None):
        """Files older than ttl_days go (uploads and sent copies); links are removed, never followed; empty session folders too."""
        cfg, now = self._fcfg(), now or self.now()
        limit = now - cfg["ttl_days"] * 86400
        for kind in ("inbox", "outbox"):
            kd = os.path.join(cfg["dir"], kind)
            try:
                sessions = os.listdir(kd)
            except OSError:
                continue
            for s in sessions:
                d = os.path.join(kd, s)
                try:
                    if not stat.S_ISDIR(os.lstat(d).st_mode):
                        continue
                    for n in os.listdir(d):
                        p = os.path.join(d, n)
                        if os.lstat(p).st_mtime < (now - PART_TTL if n.startswith(".part-") else limit):
                            os.unlink(p)
                    os.rmdir(d) if not os.listdir(d) else None
                except OSError:
                    pass
        for fid, r in list(self.out_files.items()):
            if not os.path.lexists(r["path"]):
                del self.out_files[fid]

    def recover(self, sock):
        """After a restart: re-enroll the hc-* sessions of the own tmux server that carry a secret."""
        try:
            rc, out = self.tmux(["-L", sock, "list-sessions", "-F", "#{session_name}"])
        except (menus.TmuxError, OSError):
            return
        for sess in out.split() if rc == 0 else []:
            try:
                if not sess.startswith("hc-"):
                    continue
                sec = self.tmux(["-L", sock, "show-environment", "-t", "=" + sess, "HC_SECRET"])[1].strip()
                tool = self.tmux(["-L", sock, "show-environment", "-t", "=" + sess, "HC_TOOL"])[1].strip()
                self.enroll({"type": "enroll", "session": sess[3:], "sock": sock, "secret": sec.partition("=")[2],
                             "tool": tool.partition("=")[2] or "default"})
            except (ProtocolError, menus.TmuxError, OSError):
                pass

    def who(self, secret):
        """Name of the enrolled session that owns `secret`; ProtocolError(not_registered) if there is none."""
        with self.lock:
            for name, r in self.reg.items():
                if hmac.compare_digest(r["secret"].encode(), secret.encode()):
                    return name
        raise ProtocolError("not_registered")

    def _tm(self, s):
        """(target, runner) for an enrolled session: its own tmux server, its hc-<name> session, nothing else."""
        r = self.reg.get(s["session"])
        if not r:
            raise ProtocolError("no_tmux", s["session"])
        return "=hc-%s:" % s["session"], lambda args, input=None, timeout=5: self.tmux(
            ["-L", r["sock"], *args], input=input, timeout=timeout)

    # ------------------------------------------------------------ app -> hub
    def app(self, msg):
        m = protocol.parse(msg, "app")
        return getattr(self, "_app_" + m["type"])(m)

    def _app_ping(self, m):
        return {"ok": True, "seq": self.seq}

    def _app_message(self, m):
        """With an `id` (and optional `dev`) a repeat of the same message is recognised: nothing is delivered twice, the first answer
        comes again with `duplicate`; the same id with another text is `cid_conflict`."""
        s = self._session(m["session"])
        name, cid, dev = s["session"], m["id"], m["dev"] or ""
        if not cid:
            return self._deliver(s, name, m, uuid.uuid4().hex[:8])
        fp = hashlib.sha256(m["text"].encode("utf-8", "surrogatepass")).hexdigest()
        old = self.recent.claim(name, dev, "m", cid)
        if old:
            return self.recent.again(old, fp)
        try:
            answer = self._deliver(s, name, m, cid)
        except BaseException:
            self.recent.drop(name, dev, "m", cid)
            raise
        self._remember(name, dev, "m", cid, fp, answer)
        return answer

    def _remember(self, name, dev, kind, cid, fp, answer):
        """The first try is answered. What went to the shim is queued: the file is written when the stream has written it (`handed_over`),
        so a stop in between never leaves a file that calls the message delivered."""
        self.recent.finish(name, dev, kind, cid, fp, answer)
        self.handed_over(name, self.agents.get(name))

    def handed_over(self, name, q):
        """The stream of `name` wrote what was queued (or there is no stream): memory entries that waited for it go to the file."""
        if q is None or q.empty():
            self.recent.save_dirty()

    def _deliver(self, s, name, m, mid):
        if s["state"] == "ended":
            raise ProtocolError("session_ended", "the session was closed (/exit): start it again")
        if s["channel"] and self._to_agent(name, {"type": "message", "id": mid, "text": m["text"]}): # a shim without the channel switch is no route
            route = "channel"
            self.turn_open.add(name)
        elif s["tmux"]:
            try:
                target, run = self._tm(s)
                prof = menus.load_profile(s["tool"])
                hooked = s["tool"] == "claude" or bool(prof.get("hook_ready"))
                if hooked:   # the hooks say when the tool waits for input; the screen only adds a second lock
                    st = self.input_state.get(name)
                    if st is None:
                        who = "Claude" if s["tool"] == "claude" else s["tool"].capitalize()
                        how = "Beispiel examples/claude-settings.json" if s["tool"] == "claude" else "hc-hook install " + s["tool"]
                        text = "%s meldet noch keinen Status – Hooks einrichten (%s) oder einmal im Terminal tippen" % (who, how)
                        self.publish("notice", session=name, code="no_hook_state", text=text)
                        raise ProtocolError("no_hook_state", text)
                    if st != "ready":
                        raise ProtocolError("busy", "hook state: " + st)
                if not menus.screen_ready(menus.capture(target, run), prof):  # a dialog or a draft: paste + Enter would answer it
                    raise ProtocolError("busy", "terminal is not at an empty prompt")
                menus.send_text(target, m["text"], prof.get("submit_key", "Enter"), run, self.sleep, prof.get("submit_delay", 0.2))
                if hooked:
                    self.input_state[name] = "working"   # one text per ready state
                    self.sent_at[name] = self.now()
            except menus.TmuxError as e:
                raise ProtocolError("tmux_error", str(e))
            route = "tmux"
            self.turn_open.discard(name)
        else:
            raise ProtocolError("no_route", name)
        self.last_done.pop(name, None)   # the text starts a new turn
        self.publish("message", session=name, id=mid, role="user", text=m["text"])
        self._state(name, "working")
        return {"ok": True, "id": mid, "route": route}

    def _app_stop(self, m):
        s = self._session(m["session"])
        if not s["tmux"]:
            raise ProtocolError("no_tmux", s["session"])
        try:
            target, run = self._tm(s)
            menus.send_keys(target, menus.load_profile(s["tool"]).get("abort_keys", ["Escape"]), run)
        except menus.TmuxError as e:
            raise ProtocolError("tmux_error", str(e))
        if s["tool"] == "claude" and self.input_state.get(s["session"]) == "working":
            # Claude Code before v2.1.335 sends no Interrupt hook and no Stop after Esc: without this the turn would stay
            # "working" until the next prompt. The screen check (empty prompt, no dialog) still guards every text.
            self.input_state[s["session"]] = "ready"
        if self.sessions[s["session"]]["state"] == "working": # Claude stands at its prompt, no text follows: the light must not stay on "working"
            self.turn_open.discard(s["session"])
            self._state(s["session"], "waiting", outcome="aborted")
        return {"ok": True}

    def _app_forget(self, m):
        name = self._session(m["session"])["session"]
        if not self._is_over(name):
            raise ProtocolError("still_running", name)   # a running session is never ended or touched from here
        self._forget(name)
        return {"ok": True}

    def _app_key(self, m):
        """Raw keys exist for the app's terminal view only (the user typing into the terminal they see). The chat never
        sends keys: without `terminal_view: true` nothing is sent, so no chat action can answer a dialog."""
        if not m["terminal_view"]:
            raise ProtocolError("terminal_view_required")
        s = self._session(m["session"])
        if not s["tmux"]:
            raise ProtocolError("no_tmux", s["session"])
        try:
            target, run = self._tm(s)
            menus.send_keys(target, m["keys"], run)
        except menus.TmuxError as e:
            raise ProtocolError("tmux_error", str(e))
        return {"ok": True}

    def screen(self, session, lines=60):
        s = self._session(session)
        if not s["tmux"]:
            raise ProtocolError("no_tmux", s["session"])
        try:
            target, run = self._tm(s)
            text = menus.capture(target, run)
        except menus.TmuxError as e:
            raise ProtocolError("tmux_error", str(e))
        return {"ok": True, "session": s["session"], "screen": "\n".join(text.splitlines()[-lines:])}

    def _app_choose(self, m):
        with self.lock:
            card = self.cards.get(m["card"])
            if not card:
                raise ProtocolError("unknown_card", m["card"])
            if not card["event"]["actionable"]:  # read from the screen: shown only, the app opens the terminal instead
                raise ProtocolError("terminal_only", m["card"])
            if card["status"] != "open":
                raise ProtocolError(("timeout" if card.get("by") == "timeout" else "already_resolved")
                                    if card["status"] == "resolved" else "busy", m["card"])
            card["status"] = "busy"
        ids = [o["id"] for o in card["event"]["options"]]
        sel, custom = m["selected"], m["custom"]
        try:
            if any(x not in ids for x in sel):
                raise ProtocolError("bad_choice", ",".join(sel))
            if len(sel) > 1 and not card["event"]["multi"]:
                raise ProtocolError("bad_choice", "multi")
            if len(set(sel)) != len(sel):
                raise ProtocolError("bad_choice", "duplicate")
            if custom and not card["event"]["allow_custom"]:
                raise ProtocolError("no_custom")
            {"channel": self._choose_channel,
             "permission": self._choose_permission, "hook": self._choose_hook,
             "secret": self._choose_secret}[card["event"]["source"]](card, sel, custom)
        except Exception:
            card["status"] = "open"
            raise
        card["status"] = "resolved"
        self.publish("choice_resolved", card=m["card"], session=card["event"]["session"], by="app",
                     selected=sel, custom=custom)
        self._state(card["event"]["session"], "working")  # the agent carries on after an answer
        return {"ok": True}

    def _choose_channel(self, card, sel, custom):
        labels = {o["id"]: o["label"] for o in card["event"]["options"]}
        text = protocol.answer_text([labels[x] for x in sel], custom) # ticks AND own text, nothing dropped
        if not self._to_agent(card["event"]["session"], {"type": "answer", "card": card["event"]["card"],
                                                         "text": text}):
            raise ProtocolError("agent_gone")

    def _choose_hook(self, card, sel, custom):
        card["answer"] = (sel, custom)
        card["waiter"].set()

    # ------------------------------------------------------------ request_secret (the AI asks, the app's vault answers)
    # The value never passes this service: the AI sends a NAME and a reason, the user approves in the app, the app writes the value to the
    # file over its own SSH channel and reports only the outcome (secret_result). The AI gets ok / denied / failed / ... as a channel message.
    def _secret_target(self, name, target):
        """The real path an approved secret may be written to, or ProtocolError(secret_target): a file named .env / .env.<x> / <x>.env in the
        session's working folder (never a link, never in a secret folder, the folder must exist)."""
        wd = self.workdir.get(name)
        if not wd or self._workdir_bad(wd, self._deny()):
            raise ProtocolError("secret_target", "the session has no usable working folder", "no_workdir")
        if not target or "\x00" in target or target.endswith("/"):
            raise ProtocolError("bad_field", "target")
        full = os.path.normpath(os.path.join(wd, target))
        if full == wd or not files.inside(full, wd):
            raise ProtocolError("secret_target", "outside the working folder", "outside")
        rel = os.path.relpath(full, wd).split(os.sep)
        if any(p.lower() in files.DENY_COMPONENTS for p in rel[:-1]) or not SECRET_FILE.match(rel[-1]):
            raise ProtocolError("secret_target", "only .env files", "not_env_file")
        parent = os.path.realpath(os.path.dirname(full))
        if not files.inside(parent, wd) or not os.path.isdir(parent):
            raise ProtocolError("secret_target", "folder missing or outside", "outside")
        final = os.path.join(parent, rel[-1])
        if os.path.islink(final) or (os.path.lexists(final) and not os.path.isfile(final)):
            raise ProtocolError("secret_target", "not a plain file", "not_a_file")
        return final

    def _secret_request(self, name, m):
        if not self.agents.get(name):   # the answer travels over the channel stream: without it nobody could be told
            raise ProtocolError("no_stream", name)
        target = self._secret_target(name, ".env" if m["target"] is None else m["target"])
        with self.lock:
            open_now = sum(1 for c in self.cards.values() if c.get("secret") and c["event"]["session"] == name
                           and (c["status"] != "resolved" or c["secret"]["phase"] == "approved"))
            if open_now >= SECRET_OPEN_MAX:
                raise ProtocolError("too_many", "at most %d open requests" % SECRET_OPEN_MAX)
        rid, reason = uuid.uuid4().hex[:10], re.sub(r"\s+", " ", re.sub(r"[\x00-\x1f\x7f]", " ", m["reason"])).strip()
        opts = [{"id": "allow", "label": "Erlauben", "role": "allow"}, {"id": "deny", "label": "Ablehnen", "role": "deny"}]
        self._open_card(name, "secret", "secret", "Write %s to %s?" % (m["name"], os.path.basename(target)),
                        ([reason] if reason else []) + ["Datei: " + target], opts, False, False,
                        fields={"secret": {"request": rid, "name": m["name"], "target": target}},
                        secret={"request": rid, "name": m["name"], "phase": "open", "born": self.now(), "deadline": None})
        self._state(name, "waiting")
        self.log("secret_request", session=name)
        return {"ok": True, "request": rid}

    def _secret_tell(self, card, status):
        s = card["secret"]
        self.log("secret_result", session=card["event"]["session"], status=status)
        return self._to_agent(card["event"]["session"], {"type": "secret_result", "request": s["request"], "name": s["name"],
                                                         "status": status})

    def _choose_secret(self, card, sel, custom):
        if custom or len(sel) != 1:
            raise ProtocolError("bad_choice")
        if sel[0] == "deny":
            card["secret"]["phase"] = "done"
            if not self._secret_tell(card, "denied"):
                raise ProtocolError("agent_gone")
        else:   # approved: the app writes now (biometrics, SSH) and reports with secret_result
            card["secret"].update(phase="approved", deadline=self.now() + self.cfg["secret_wait"])

    def _app_secret_result(self, m):
        with self.lock:
            card = self.cards.get(m["card"])
            if not card:
                raise ProtocolError("unknown_card", m["card"])
            if not card.get("secret") or card["secret"]["phase"] != "approved":
                raise ProtocolError("not_approved", m["card"])
            card["secret"]["phase"] = "done"   # once only
        self._secret_tell(card, m["status"])
        return {"ok": True}

    def _expire_secrets(self):
        now = self.now()
        with self.lock:
            for c in list(self.cards.values()):
                s = c.get("secret")
                if not s:
                    continue
                if c["status"] == "open" and now - s["born"] > self.cfg["secret_ask_wait"]:
                    c["status"], c["by"] = "resolved", "timeout"
                    s["phase"] = "done"
                    self.publish("choice_resolved", card=c["event"]["card"], session=c["event"]["session"], by="timeout",
                                 selected=[], custom="")
                    self._secret_tell(c, "timeout")
                elif s["phase"] == "approved" and now > s["deadline"]:
                    s["phase"] = "done"
                    self._secret_tell(c, "timeout")

    def _choose_permission(self, card, sel, custom):
        if custom or len(sel) != 1:
            raise ProtocolError("bad_choice")
        if not self._to_agent(card["event"]["session"], {
                "type": "verdict", "request_id": card["request_id"],
                "behavior": "allow" if sel[0] == "allow" else "deny"}):
            raise ProtocolError("agent_gone")

    # ------------------------------------------------------------ agent shim -> hub
    def agent(self, msg):
        m = protocol.parse(msg, "agent")
        t = m["type"]
        if self.who(m["reg"]) != m["session"]:
            raise ProtocolError("not_registered")
        if t == "register":
            if self.sessions[m["session"]]["tool"] != m["tool"]:   # same rule as hook(): enrollment fixed the tool
                raise ProtocolError("tool_mismatch", "%s != %s" % (self.sessions[m["session"]]["tool"], m["tool"]))
            self._upsert(m["session"], None, None, m["cwd"])
            self._claim(m["session"], m)
            with self.lock: # the shim looked at the command line of Claude; no field = unknown = with channel
                (self.no_switch.add if m["channels"] is False else self.no_switch.discard)(m["session"])
                s = self.sessions[m["session"]]
                if self.agents.get(m["session"]) and s["channel"] != (m["channels"] is not False):
                    s["channel"] = m["channels"] is not False
                    self.publish("session", **s)
            return {"ok": True}
        self._session(m["session"])
        name = m["session"]
        if t in ("reply", "ask", "secret_request"):
            self.turn_open.discard(name) # the app has its answer
        if t == "reply":
            try:
                reals = [self._check_send(name, p) for p in m["files"]]   # every file is checked before any is copied or shown
                recs = [self._copy_out(name, r) for r in reals]
            except ProtocolError as e:
                if e.code in ("file_refused", "workdir_refused", "quota"):   # the app shows its own message: code only, no path
                    self.publish("file_refused", session=name, code=e.code, reason=e.reason or e.code)
                raise
            self.publish("message", session=name, id=uuid.uuid4().hex[:8], role="assistant", text=m["text"],
                         **({"files": [self._public(r) for r in recs]} if recs else {}))
            self._state(name, "waiting")
            return {"ok": True, "files": [r["id"] for r in recs]}
        elif t == "attachment":   # Claude asks where an uploaded file of its own session lies
            path, rec = self.file_path(name, m["id"], inbox_only=True)
            return {"ok": True, "path": path, "name": rec["name"]}
        elif t == "secret_request":
            return self._secret_request(name, m)
        elif t == "ask":
            self._open_card(name, "channel", "ask", m["question"], [], m["options"], m["multi"], True)
            if self.input_state.get(name) is None:   # no hook state: nothing else would say that the turn is over
                self._state(name, "waiting")
        elif t == "permission_request":
            if not self.agents.get(name):  # only the registered shim's open stream is a relay; the secret alone is not
                raise ProtocolError("no_stream", name)
            dup = [c for c in self.cards.values() if c.get("request_id") == m["request_id"] and c["event"]["session"] == name]
            if dup:  # Claude Code drops every verdict for an id that came twice: close what is open, refuse the new one
                with self.lock:
                    for c in dup:
                        if c["status"] == "open":
                            c["status"], c["by"] = "resolved", "timeout"
                            self.publish("choice_resolved", card=c["event"]["card"], session=name, by="timeout",
                                         selected=[], custom="")
                raise ProtocolError("duplicate_request", m["request_id"])
            self.input_state[name] = "approval"
            self._upsert(name, approvals="relay")   # Claude Code really sent a relay request: only this proves the relay is live
            ctx = readable_request(m["tool_name"], m["input_preview"], m["description"])
            opts = [{"id": "allow", "label": "Erlauben", "role": "allow"}, {"id": "deny", "label": "Ablehnen", "role": "deny"}]
            self._open_card(name, "permission", "permission", "Allow " + m["tool_name"] + "?", ctx, opts, False,
                            False, request_id=m["request_id"])
            self._state(name, "waiting")   # the call really waits for the answer (unlike `ask`, which does not block)
        elif t == "done":
            self._done(name, m["summary"])
        elif t == "state":
            self._state(name, m["state"])
        return {"ok": True}

    def hook_claude(self, payload, secret):
        """Claude Code PermissionRequest hook (type http): AskUserQuestion and ExitPlanMode are asked in the app. The reply
        is the hook's JSON decision; {} (no decision) when the app does not answer in time, then the terminal dialog stays."""
        name = self.who(secret if protocol.SECRET_RE.match(secret) else "")
        specs = claudehook.build_ask(payload)   # None for every form we do not know: no decision, the terminal dialog stays
        if not specs:
            return {}
        self.input_state[name] = "approval"
        deadline, answers = time.time() + self.cfg["hook_wait"], []
        for sp in specs:
            left = deadline - time.time()
            if left < 1:
                return {}
            r = self._ask(name, sp, left)
            if r is None:
                return {}
            answers.append(r)
        return claudehook.decide(payload, specs, answers)

    def hook_permission(self, msg):
        """Codex PermissionRequest hook (command hook, Unix socket): approval asked in the app. {"ok", "decision": the hook's JSON answer} or
        decision None when the app does not answer in time or the payload is not the documented form: Codex then asks in its own dialog."""
        m = protocol.parse(msg, "hook")
        name = self.who(m["reg"])
        if self.sessions[name]["tool"] != m["tool"]:
            raise ProtocolError("tool_mismatch", "%s != %s" % (self.sessions[name]["tool"], m["tool"]))
        built = codexhook.build(m["payload"])
        if not built:
            return {"ok": True, "decision": None}
        tool, preview, desc = built
        self.input_state[name] = "approval"
        self._upsert(name, approvals="relay")   # the app can answer approvals of this session from now on
        sp = {"kind": "permission", "title": "Allow %s?" % re.sub(r"[\x00-\x1f\x7f]", " ", tool)[:60].strip(),
              "context": readable_request(tool, preview, desc),
              "options": [{"label": "Erlauben", "role": "allow"}, {"label": "Ablehnen", "role": "deny"}],
              "multi": False, "allow_custom": True}
        r = self._ask(name, sp, self.cfg["hook_wait"])
        return {"ok": True, "decision": codexhook.decide(*r) if r else None}

    def _ask(self, name, sp, wait):
        """Open a hook card and block until the app answers: (selected ids, custom text), or None on timeout/keyboard."""
        waiter = threading.Event()
        cid = self._open_card(name, "hook", sp["kind"], sp["title"], sp["context"],
                              protocol._options(sp), sp["multi"], sp["allow_custom"], waiter=waiter, answer=None)
        self._state(name, "waiting")
        waiter.wait(wait)
        card, end = self.cards[cid], time.time() + 3
        while card["status"] == "busy" and time.time() < end:  # a tap is being applied right now: it wins, wait for it
            time.sleep(0.01)
        with self.lock:
            if card["answer"] is not None:
                return card["answer"]
            if card["status"] == "open":  # nobody answered: the timeout wins, a later tap is told "timeout"
                card["status"], card["by"] = "resolved", "timeout"
                self.publish("choice_resolved", card=cid, session=name, by="timeout", selected=[], custom="")
        return None

    def _open_card(self, session, source, kind, title, context, options, multi, allow_custom, menu=None, fields=None, **extra):
        cid = uuid.uuid4().hex[:10]
        with self.lock:  # card must be answerable the moment the event is out
            ev = self.publish("choice", card=cid, session=session, source=source, kind=kind, title=title,
                              context=context, options=options, multi=multi, allow_custom=allow_custom,
                              actionable=source != "terminal",
                              custom_option=menu.custom_option if menu else "", **(fields or {}))
            self.cards[cid] = {"event": ev, "status": "open", "menu": menu, **extra}
            for old in [k for k, c in self.cards.items() if c["status"] == "resolved"][:-50]:
                del self.cards[old]  # keep the last 50 resolved cards only
            self._sync_cards(session)
        return cid

    def _done(self, name, summary):
        now = time.time()
        if now - self.last_done.get(name, 0) < 5:  # Stop hook + done tool for the same turn
            return
        self.last_done[name] = now
        self._turn_end(name) # before `done` goes out, so the app finds the snapshot when it hears it
        self._state(name, "done")
        self.publish("done", session=name, summary=summary or "")
        self.refresh_usage(name)   # a turn used up some of the limit

    # ------------------------------------------------------------ limits of Codex / Antigravity for the app (usage.py)
    def refresh_usage(self, name, gap=None):
        """Asks the tool of session `name` for the account's limits (in a thread: it starts a process) and writes the file of every session of that tool.
        At most one call per tool and `gap` seconds; nothing for tools without a fetcher; a failed call changes nothing."""
        with self.lock:
            s = self.sessions.get(name)
            fn = self.usage_fetchers.get(s["tool"]) if s else None
            gap = self.cfg["usage"]["gap"] if gap is None else gap
            now = self.now()
            if not fn or fn in self.usage_running or now - self.usage_at.get(fn, -1e18) < gap:
                return False
            self.usage_at[fn] = now
            self.usage_running.add(fn)
        t = threading.Thread(target=self._usage_job, args=(fn,), daemon=True)
        self.usage_threads.append(t)
        t.start()
        return True

    def _usage_job(self, fn):
        try:
            doc = fn()
            if doc:
                with self.lock:
                    names = [n for n, s in self.sessions.items() if n in self.reg and self.usage_fetchers.get(s["tool"]) is fn]
                for n in names:
                    if usage.write(n, doc, self.usage_dir, self.now()):
                        self.log("usage_written", session=n, quelle=doc.get("quelle"))
            else:
                self.log("usage_none")   # not installed, not signed in, no limits for this account: the file stays as it is
        except Exception as e:  # noqa: BLE001 - the helper must never hurt the service
            self.log("usage_failed", error=type(e).__name__)
        finally:
            with self.lock:
                self.usage_running.discard(fn)

    def refresh_all_usage(self):
        for name in list(self.sessions):
            self.refresh_usage(name, self.cfg["usage"]["interval"])

    def usage_wait(self):
        for t in list(self.usage_threads):
            t.join(10)
        self.usage_threads = [t for t in self.usage_threads if t.is_alive()]

    # what the answer changed in the folder (snapshot.py). Never stops the turn: any failure is a journal line and no snapshot.
    def _turn_root(self, name):
        wd = self.workdir.get(name)
        root = snapshot.toplevel(wd) if wd else None
        return root if root and not files.inside(self.home, root) else None   # the home directory (or above) is never snapshotted

    def _turn_begin(self, name):
        self.turn_start.pop(name, None)
        try:
            root = self._turn_root(name)
            if root:
                self.turn_start[name] = (snapshot.commit(root, snapshot.tree(root)), time.time())
        except Exception as e:
            self.log("turn_snapshot_failed", session=name, why=type(e).__name__)

    def _turn_end(self, name):
        start, t0 = self.turn_start.pop(name, (None, 0.0))
        try:
            root = self._turn_root(name)
            r = snapshot.finish(root, snapshot.ref_session(name), start, t0, time.time()) if root else None
            if r:
                self.log("turn_snapshot", session=name, n=r["n"], files=r["files"])
        except Exception as e:
            self.log("turn_snapshot_failed", session=name, why=type(e).__name__)

    def stream_opened(self, name, q):
        with self.lock:
            old = self.agents.get(name)
            if old:
                old.put(None)
            self.agents[name] = q
            self.life[name] = self.now()
            self.sessions.setdefault(name, {"session": name, "tool": "claude", "tmux": None, "cwd": None,
                                            "state": "idle", "channel": False, "approvals": "terminal", "subagents": 0, "cards": 0})
            self.sessions[name]["channel"] = name not in self.no_switch # an open stream is a channel only if Claude loads it
            self.sessions[name]["approvals"] = "terminal"   # a new connection proves nothing yet
            ev = dict(self.sessions[name])
        self.log("shim_connected", session=name)
        self.publish("session", **ev)

    def stream_closed(self, name, q):
        with self.lock:
            if self.agents.get(name) is not q:
                return
            del self.agents[name]
            self.life[name] = self.now()
            self.sessions[name]["channel"] = False
            self.sessions[name]["approvals"] = "terminal"   # no channel, no relay: approvals only at the terminal
            ev = dict(self.sessions[name])
            for c in self.cards.values():  # open channel questions can no longer be answered
                if c["status"] == "open" and c["event"]["session"] == name and c["event"]["source"] != "terminal":
                    c["status"], c["by"] = "resolved", "timeout"
                    if c.get("waiter"):
                        c["waiter"].set()
                    self.publish("choice_resolved", card=c["event"]["card"], session=name, by="timeout",
                                 selected=[], custom="")
        self.log("shim_closed", session=name)
        self.publish("session", **ev)

    # ------------------------------------------------------------ hooks (codex, gemini, aider, claude)
    def hook(self, msg):
        m = protocol.parse(msg, "hook")
        name = self.who(m["reg"])  # the secret names the session, not the caller's environment
        if self.sessions[name]["tool"] != m["tool"]:  # enrollment fixed the tool; a hook must not change the profile
            raise ProtocolError("tool_mismatch", "%s != %s" % (self.sessions[name]["tool"], m["tool"]))
        self.life[name] = self.now()   # a hook comes from the process itself
        if m["event"] == "ended":            # SessionEnd: Claude Code left (/exit, logout)
            with self.lock:   # the look at the other processes and the end are one step: a claim cannot come in between
                if not self._another_lives(name, m):
                    self._ended(name)
            return {"ok": True}
        self._claim(name, m)
        if m["event"] == "tool":             # W1: PreToolUse (async): what the agent does now
            return self._tool(name, m)
        if m["event"] in ("subagent_start", "subagent_stop"):
            if not m["agent"]:               # without its id a subagent cannot be tracked: better no number than a wrong one
                return {"ok": True, "ignored": "no agent id"}
            self._subagent(name, m["agent"], m["event"] == "subagent_start")
            return {"ok": True}
        if m["event"] == "start":            # SessionStart: a new process or conversation at its prompt (also after a restart in the same pane)
            self.subagents.pop(name, None)
            self._set_subagents(name, 0)
        if m["event"] == "working":
            self.last_done.pop(name, None)   # a new turn: its answer is no duplicate of the last one (a quick Codex turn ends within 5 s)
            self.sent_at.pop(name, None)     # the prompt arrived: this turn is real, an idle_prompt can no longer be "unclear"
            self._turn_begin(name)
        if m["event"] == "idle" and self.input_state.get(name) == "working" and not self._sent_unclear(name):
            return {"ok": True, "ignored": "idle_prompt during a turn"}   # idle_prompt of an older turn
        self._upsert(name)
        if m["event"] in ("working", "done"):
            self._close_asked_at_keyboard(name)
        # what the last hook event says about the input: Stop/idle_prompt = ready, prompt submitted = working, anything
        # that asks the user (permission_prompt, the legacy "waiting") = approval open
        if m["event"] in ("done", "ready", "idle", "start"):
            self.sent_at.pop(name, None)
        self.input_state[name] = {"done": "ready", "ready": "ready", "idle": "ready", "start": "ready",
                                  "working": "working"}.get(m["event"], "approval")
        if m["event"] == "done":
            if name in self.turn_open: # a turn from the app ended without reply (Claude answered at the terminal only): the Stop text is the bubble
                self.turn_open.discard(name)
                if m["text"]:
                    self.publish("message", session=name, id=uuid.uuid4().hex[:8], role="assistant", text=m["text"])
            self._done(name, m["text"])
        else:
            self._state(name, "working" if m["event"] == "working" else "waiting",
                        **({"outcome": m["outcome"]} if m["event"] == "ready" and m["outcome"] else {}))
        return {"ok": True}

    def _tool(self, name, m):
        """The agent starts a tool (PreToolUse). Shown in the app as "<tool>  <target>" (hook.tool_target: no contents, no arguments). A tool starting
        proves the turn goes on: a state that a reply in the middle of the turn or an answered card left on "waiting" goes back to "working".
        Ignored: a turn that is over (a late async hook), an ended session, and an approval that is open for real (the call waits for you)."""
        st = self.input_state.get(name)
        if st in ("ready", "ended"):
            return {"ok": True, "ignored": "no turn running"}
        with self.lock:
            blocked = any(c["status"] != "resolved" and c["event"]["session"] == name and c["event"]["source"] in ("hook", "permission")
                          for c in self.cards.values())
        if st == "approval" and blocked:
            return {"ok": True, "ignored": "approval open"}
        self.input_state[name] = "working"
        self._state(name, "working")
        self.publish("tool", _ring=False, session=name, tool=m["tool_name"], target=m["text"] or "")
        return {"ok": True}

    def _ended(self, name):
        """The session is over (SessionEnd hook, or its tmux session is gone): state `ended`, open questions are closed."""
        self.sent_at.pop(name, None)
        self.ended_at[name] = self.now()
        self.input_state[name] = "ended"
        self.subagents.pop(name, None)
        self._set_subagents(name, 0)
        with self.lock:
            for c in self.cards.values():
                if c["status"] == "open" and c["event"]["session"] == name:
                    c["status"], c["by"] = "resolved", "timeout"
                    if c.get("waiter"):
                        c["waiter"].set()
                    self.publish("choice_resolved", card=c["event"]["card"], session=name, by="timeout", selected=[], custom="")
        self._state(name, "ended")

    MAX_CLAIMS = 16   # ponytail: a team of more living Claude processes than this loses its oldest claims; raise it if that is ever seen

    def _claim(self, name, m):
        """The shim or a hook of Claude Code names the process of Claude Code. Taken only if we can see it ourselves: that process exists, is ours, is
        no zombie, has that start time (so a late message of an old process never replaces the living new one), is Claude, and the session is a
        Claude session. A session has a small set of such processes (a second Claude with the same hooks does not replace the first); the dead ones
        go when a message comes, named or not. Otherwise nothing changes (the old rules count). Only /proc is read, no signal is sent."""
        if self.sessions[name]["tool"] != "claude":
            return
        with self.lock:   # read and write back as one step: two hooks at once must not lose a claim (only /proc is read in here)
            keep = [c for c in self.proc.get(name, []) if procs.gone(*c) is not True]
            if m.get("cpid") and procs.verify(m["cpid"], m["cstart"]):
                keep = [c for c in keep if c != (m["cpid"], m["cstart"])] + [(m["cpid"], m["cstart"])]
            if keep:
                self.proc[name] = keep[-self.MAX_CLAIMS:]
            else:
                self.proc.pop(name, None)

    def _another_lives(self, name, m):
        """SessionEnd from a process that named itself: only its claim goes. True if another named process of the session still lives (the session
        goes on; the last one ending ends it, see `_end_if_process_gone`). Without a name: the session goes on while a named process of it lives
        (a second process that does not know itself as Claude must not end it); with no claim at all, or for a tool without claims: False (as it
        always was). Called under the lock (`hook`)."""
        with self.lock:
            c = (m["cpid"], m["cstart"]) if m.get("cpid") else None
            keep = [x for x in self.proc.get(name, []) if x != c and procs.gone(*x) is False]
            if c is None:
                return bool(keep)   # nothing is taken away: it did not say who it is
            if keep:
                self.proc[name] = keep
            else:
                self.proc.pop(name, None)
            return bool(keep)

    def _forget(self, name):
        """Takes a finished session out of the service's tables (never its usage file, that belongs to the user) and tells the apps."""
        if self.sessions[name]["state"] != "ended":
            self._ended(name)   # closes its open questions for the app first
        with self.lock:
            for table in (self.sessions, self.reg, self.workdir, self.sent_at, self.input_state, self.subagents, self.seen,
                          self.last_done, self.turn_start, self.ended_at, self.life, self.proc):
                table.pop(name, None)
            self.turn_open.discard(name)
            self.no_switch.discard(name)
            self.cards = {k: c for k, c in self.cards.items() if c["event"]["session"] != name}
        self.publish("session_removed", session=name)
        self.log("session_forgotten", session=name)

    def _is_over(self, name):
        """Reported ended, or no tmux session left for it (a hiccup of tmux counts as running)."""
        return self.sessions[name]["state"] == "ended" or name not in self.reg or self._tmux_gone(name)

    def _forget_old(self):
        """An ended session whose tmux session is gone leaves by itself after `forget_after` seconds."""
        limit = self.now() - self.cfg["forget_after"]
        with self.lock:
            old = [n for n, s in self.sessions.items() if s["state"] == "ended" and self.ended_at.get(n, self.now()) < limit]
        for name in old:
            if name not in self.reg or self._tmux_gone(name):
                self._forget(name)

    def _tmux_gone(self, name):
        """True only if tmux itself says the session does not exist (a hiccup of tmux is not the end)."""
        r = self.reg.get(name)
        try:
            return bool(r) and self.tmux(["-L", r["sock"], "has-session", "-t", "=hc-" + name])[0] != 0
        except (menus.TmuxError, OSError):
            return False

    def _sent_unclear(self, name):
        """We pasted a text and no UserPromptSubmit followed within the profile's sent_timeout (default 20 s): "working" is
        unclear now. This only lets the NEXT ready event (idle_prompt, Stop) count; time alone never makes anything ready."""
        t = self.sent_at.get(name)
        return t is not None and self.now() - t > menus.load_profile(self.sessions[name]["tool"]).get("sent_timeout", 20)

    def _close_asked_at_keyboard(self, name):
        """Relay / hook cards cannot see an answer given at the keyboard. The turn going on (prompt, Stop) means it is over."""
        with self.lock:
            for c in self.cards.values():
                if c["status"] == "open" and c["event"]["session"] == name and c["event"]["source"] in ("hook", "permission"):
                    c["status"] = "resolved"
                    if c.get("waiter"):
                        c["waiter"].set()
                    self.publish("choice_resolved", card=c["event"]["card"], session=name, by="terminal", selected=[], custom="")

    # ------------------------------------------------------------ terminal menu watcher
    def scan_once(self):
        self._expire_secrets()
        self._forget_old()
        for name in [n for n, s in list(self.sessions.items()) if not s["tmux"] and n in self.reg and s["state"] != "ended"]:
            self._regain_tmux(name)   # tmux failed once (below): the session gets it back as soon as the same tmux session answers again
            self._end_if_tmux_lost(name)
        with self.lock:
            targets = [(s["session"], s["tool"]) for s in self.sessions.values() if s["tmux"]]
        watched = set()
        for name, tool in targets:
            try:
                target, run = self._tm(self.sessions[name])
                prof, scr = menus.load_profile(tool), menus.capture(target, run)
                menu = menus.detect(scr, prof) or menus.detect_first_start(scr, prof)   # the second one is display only
            except (menus.TmuxError, ProtocolError):
                with self.lock:
                    self.sessions[name]["tmux"] = None
                self._upsert(name, force=True)
                if self._tmux_gone(name):
                    self._ended(name)
                continue
            self._observe(name, menu)
            self._end_if_process_gone(name)
            watched.add(name)
        with self.lock:
            rest = [n for n in self.proc if n not in watched]
        for name in rest:
            self._end_if_process_gone(name)   # no tmux answer this time (or none): a named process that is proven gone ends the session all the same

    def _regain_tmux(self, name):
        """Only the tmux session that still carries the secret this session enrolled with (what `enroll` checks) is taken back; anything else stays."""
        r = self.reg[name]
        try:
            rc, out = self.tmux(["-L", r["sock"], "show-environment", "-t", "=hc-" + name, "HC_SECRET"])
        except (menus.TmuxError, OSError):
            return
        if rc == 0 and hmac.compare_digest(out.strip().encode(), ("HC_SECRET=" + r["secret"]).encode()):
            self._upsert(name, tmux="hc-" + name, force=True)

    def _end_if_tmux_lost(self, name):
        """No tmux, no claim, no shim (tmux failed once, then it really ended): nothing else would ever end it. Ended after SHIM_GONE_SECONDS without a sign of
        life, and only if tmux itself answers that the session does not exist (an error or a timeout of tmux is not an answer)."""
        s = self.sessions.get(name)
        if not s or s["tmux"] or s["state"] == "ended" or self.agents.get(name) or self.proc.get(name):
            return
        t = self.life.get(name)
        if t is not None and self.now() - t > self.SHIM_GONE_SECONDS and self._tmux_gone(name):
            self.log("tmux_gone_ended", session=name)
            self._ended(name)

    def _end_if_process_gone(self, name):
        """No SessionEnd came (killed, crashed) and the tmux pane lives on. Ended only on a sure sign that the process of the pane is over
        (`_process_gone`), no shim stream open, and SHIM_GONE_SECONDS without a sign of life (shim opened or closed, hook): whatever the
        state (a crash while `waiting` or `done` is no different), also after a restart of the service (the grace starts at enrolling).
        Not sure (tmux hiccup, odd answer, process alive: a restarted Claude, a crashed MCP server, a session that never had a shim)
        is never a reason. The next prompt (hook `working`) brings an ended session back."""
        s = self.sessions.get(name)
        if not s or s["state"] == "ended" or self.agents.get(name):
            return
        t = self.life.get(name)
        with self.lock:
            claims = list(self.proc.get(name, []))
        gone = [procs.gone(*c) for c in claims]   # each named process: True gone, False lives, None unclear
        if any(g is False for g in gone):   # one of them lives (the main Claude, a second one): never a reason, whatever else is said
            return
        proof = True if gone and all(g is True for g in gone) else None   # True: every one is proven gone; None: nothing proven (old rules)
        wait = self.SHIM_GONE_SECONDS if proof is None else self.PROOF_GONE_SECONDS
        if t is not None and self.now() - t > wait and (self._process_gone(name) if proof is None else proof):
            with self.lock:
                if self.proc.get(name, []) != claims:   # a hook named a process while we looked (tmux asked): that decision is outdated, the next scan decides
                    return
                self.log("process_gone_ended", session=name)
                self._ended(name)

    def _process_gone(self, name):
        """True only if tmux says the pane is dead (remain-on-exit) or the process id of the pane is no longer there. The pane runs the
        harness itself (hc-run `exec`s it). Anything unclear is False."""
        try:
            target, run = self._tm(self.sessions[name])
            rc, out = run(["display-message", "-p", "-t", target, "#{pane_dead} #{pane_pid}"])
        except (menus.TmuxError, ProtocolError, OSError):
            return False
        parts = out.split()
        if rc != 0 or len(parts) != 2 or parts[0] not in ("0", "1") or not parts[1].isdigit():
            return False
        if parts[0] == "1":
            return True
        pid = int(parts[1])
        if pid < 2:
            return False
        try:
            os.kill(pid, 0)
        except ProcessLookupError:
            return True
        except OSError:
            return False
        return False

    def _observe(self, name, menu):
        """Debounce: a menu must be seen on 2 scans to open a card, and missing on 2 to close it."""
        with self.lock:
            cur = next((c for c in self.cards.values() if c["status"] == "open"
                        and c["event"]["session"] == name and c["event"]["source"] == "terminal"), None)
            if any(c["status"] == "busy" and c["event"]["session"] == name for c in self.cards.values()):
                return
            fp = menu.fingerprint if menu else None
            same = cur and menu and cur["menu"].fingerprint == fp
            if same:
                self.seen.pop(name, None)
                return
            cand = self.seen.get(name)
            if cand and cand[0] == fp:
                cand[1] += 1
            else:
                cand = self.seen[name] = [fp, 1]
            if cand[1] < 2:
                return
            self.seen.pop(name, None)
            if cur:
                cur["status"] = "resolved"
                self.publish("choice_resolved", card=cur["event"]["card"], session=name, by="terminal",
                             selected=[], custom="")
        if cur and not menu:
            # a question of the tool that is answered carries the agent on ("working"); the first-start dialogs only lead to the empty prompt: it waits for the first text
            self._state(name, "waiting" if cur["event"].get("kind") == "first_start" else "working")
        if menu:
            self._open_card(name, "terminal", menu.kind, menu.title, menu.context,
                            menu.to_card()["options"], menu.multi, False, menu=menu)
            self._state(name, "waiting")

    def watch(self, stop):
        last_clean = self.now()
        while not stop.is_set():
            try:
                if self.now() - last_clean > 3600:   # old uploads and copies go within the hour after their time is up
                    last_clean = self.now()
                    self.cleanup_files()
                self.scan_once()
                self.refresh_all_usage()
            except Exception as e:  # keep the watcher alive
                print("watcher error:", e, file=sys.stderr)
            stop.wait(self.cfg["poll_interval"])


# ---------------------------------------------------------------- HTTP
MAX_DEPTH = 32


def _depth(data):
    """Nesting depth of a JSON text (brackets outside of strings)."""
    depth = deepest = 0
    instr = esc = False
    for c in data:
        if instr:
            esc = (c == 0x5C) and not esc
            if c == 0x22 and not esc:
                instr = False
        elif c == 0x22:
            instr = True
        elif c in (0x5B, 0x7B):
            depth += 1
            deepest = max(deepest, depth)
        elif c in (0x5D, 0x7D):
            depth -= 1
    return deepest


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    timeout = 15  # seconds per socket read/write: a stalled client cannot hold a thread forever
    server_version = "hc-channeld"

    def log_message(self, *a):  # never log: bodies can contain private chat text
        pass

    def _json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _guard(self):
        """TCP (the app): Host/Origin checks, token for everything, only the app paths. Unix socket: the app paths also
        need the token; enroll, hook and agent stay open for the local user (0600 socket)."""
        srv = self.server
        path = urlparse(self.path).path
        tcp = srv.kind == "tcp"
        if tcp and (self.headers.get("Origin") is not None or not LOCAL_HOST.match(self.headers.get("Host", ""))):
            srv.hub.log("forbidden", via=srv.kind, route=path[:40])
            self._json(403, {"ok": False, "error": "forbidden"})  # browsers on this machine can reach 127.0.0.1 too
            return False
        if (tcp or path in APP_PATHS or path == UPDATE_APK or path.startswith(FILES_PREFIX)) and path != HTTP_HOOK:
            if not srv.token or len(srv.token) < config.MIN_TOKEN:  # an empty token must never mean "no login"
                self._json(503, {"ok": False, "error": "no_token"})
                return False
            got = self.headers.get("Authorization", "")
            if not hmac.compare_digest(got.encode(), ("Bearer " + srv.token).encode()):
                srv.hub.log("auth_failed", via=srv.kind, route=path[:40])
                self._json(401, {"ok": False, "error": "unauthorized"})
                return False
        if tcp and path in LOCAL_PATHS:
            self._json(403, {"ok": False, "error": "unix_socket_only"})
            return False
        return True

    def _body(self):
        raw = (self.headers.get("Content-Length") or "0").strip()
        if not re.fullmatch(r"\d{1,9}", raw):
            self.close_connection = True
            raise ProtocolError("bad_field", "content-length")
        n = int(raw)
        if n > 1_000_000:
            self.close_connection = True  # body is not read: the connection cannot be reused
            raise ProtocolError("too_large")
        data = self.rfile.read(n) or b"{}"
        try:
            if data.count(b"[") + data.count(b"{") > MAX_DEPTH and _depth(data) > MAX_DEPTH:
                raise ValueError("too deep")
            return json.loads(data)
        except (ValueError, RecursionError):
            raise ProtocolError("bad_json")

    def _run(self, fn, extra=None):
        try:
            self._json(200, fn())
        except ProtocolError as e:
            self._json({**STATUS, **(extra or {})}.get(e.code, 400), {"ok": False, "error": e.code, "detail": e.detail})

    def _upload(self):
        """POST /v1/upload?session=&name=&text= : the body is the file, streamed to disk (never held in memory)."""
        q = parse_qs(urlparse(self.path).query)
        one = lambda k: (q.get(k) or [""])[0]  # noqa: E731
        raw = (self.headers.get("Content-Length") or "").strip()
        self.close_connection = True  # an error leaves body bytes unread: the connection is not reused
        if self.headers.get("Transfer-Encoding") or not re.fullmatch(r"\d{1,12}", raw):
            return self._json(411, {"ok": False, "error": "length_required", "detail": "send Content-Length, no chunking"})
        if not protocol.SESSION_RE.match(one("session")):
            return self._json(400, {"ok": False, "error": "bad_field", "detail": "session"})

        cid, dev = one("cid"), one("dev")
        if any(v and not protocol.ID_RE.match(v) for v in (cid, dev)):
            return self._json(400, {"ok": False, "error": "bad_field", "detail": "cid|dev"})

        def go():
            hub = self.server.hub
            if "upload" in q:   # resumable: needs offset, total and the SHA-256 of the whole file (PROTOKOLL 7c)
                num = lambda k: int(one(k)) if re.fullmatch(r"\d{1,12}", one(k)) else None  # noqa: E731
                if None in (num("offset"), num("total")) or not one("sha256"):
                    raise ProtocolError("bad_field", "offset|total|sha256")
                r = hub.receive_part(one("session"), one("name"), int(raw), self.rfile.read, one("text"), one("upload"),
                                     num("offset"), num("total"), one("sha256"), cid, dev)
            else:
                r = hub.receive_file(one("session"), one("name"), int(raw), self.rfile.read, one("text"), cid, dev)
            self.close_connection = False
            return {"ok": True, **hub._public(r), "route": "channel", **({"duplicate": True} if r.get("duplicate") else {})}
        self._run(go, {"unknown_session": 404, "busy": 409})

    def _download(self, fid, session):
        hub = self.server.hub
        try:
            path, rec = hub.file_path(session, fid)
            fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW)
        except ProtocolError as e:
            return self._json(STATUS.get(e.code, 400), {"ok": False, "error": e.code})
        except OSError:
            return self._json(404, {"ok": False, "error": "file_not_found"})
        self._send_fd(fd, rec)

    def _update_download(self, version):
        """The app package of `update_dir`: only a version the folder holds (none given = the newest), never a client path."""
        folder = self.server.hub.cfg.get("update_dir")
        u = update.lookup(folder, version) if version else update.best(folder)
        try:
            fd = os.open(u["path"], os.O_RDONLY | os.O_NOFOLLOW)
        except (OSError, TypeError):
            return self._json(404, {"ok": False, "error": "update_not_found"})
        self._send_fd(fd, {"name": u["name"], "mime": update.MIME})

    def _send_fd(self, fd, rec):
        with os.fdopen(fd, "rb") as f:
            st = os.fstat(f.fileno())
            if not stat.S_ISREG(st.st_mode):
                return self._json(404, {"ok": False, "error": "file_not_found"})
            size, h, head = st.st_size, hashlib.sha256(), b""
            for chunk in iter(lambda: f.read(1 << 20), b""):   # the checksum of the WHOLE file, also for a ranged answer
                head = head or chunk[:4096]
                h.update(chunk)
            mime = rec.get("mime") or files.sniff(head)[0]
            safe = re.sub(r"[^A-Za-z0-9._ -]", "_", rec["name"])
            start, end, code = 0, size - 1, 200
            m = re.fullmatch(r"bytes=(\d{1,15})-(\d{0,15})", self.headers.get("Range", ""))   # one open or closed range; anything else: the whole file
            if m:
                start, end = int(m[1]), min(int(m[2]), size - 1) if m[2] else size - 1
                if start >= size or end < start:
                    self.send_response(416)
                    self.send_header("Content-Range", "bytes */%d" % size)
                    self.send_header("Content-Length", "0")
                    self.end_headers()
                    return
                code = 206
            self.send_response(code)
            self.send_header("Content-Type", mime)
            self.send_header("Content-Length", str(end - start + 1) if size else "0")
            if code == 206:
                self.send_header("Content-Range", "bytes %d-%d/%d" % (start, end, size))
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("X-HC-SHA256", h.hexdigest())
            self.send_header("Content-Disposition", 'attachment; filename="%s"' % safe)
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            f.seek(start)
            left = end - start + 1 if size else 0
            while left > 0:
                chunk = f.read(min(65536, left))
                if not chunk:
                    break
                self.wfile.write(chunk)
                left -= len(chunk)

    def do_GET(self):
        if not self._guard():
            return
        u = urlparse(self.path)
        q = parse_qs(u.query)
        hub = self.server.hub
        if u.path.startswith(FILES_PREFIX):
            return self._download(u.path[len(FILES_PREFIX):], (q.get("session") or [""])[0])
        if u.path == "/v1/upload/status":
            sess, uid = (q.get("session") or [""])[0], (q.get("upload") or [""])[0]
            if not protocol.SESSION_RE.match(sess):
                return self._json(400, {"ok": False, "error": "bad_field", "detail": "session"})
            return self._run(lambda: {"ok": True, "received": hub.upload_status(sess, uid)}, {"unknown_session": 404})
        if u.path == "/v1/hello":
            offer = update.best(hub.cfg.get("update_dir"))
            return self._json(200, {"ok": True, "protocol": protocol.VERSION, "server": __version__, "caps": CAPS,
                                    **({"update": {k: offer[k] for k in ("version", "size", "sha256")}} if offer else {})})
        if u.path == UPDATE_APK:
            return self._update_download((q.get("version") or [""])[0])
        if u.path == "/v1/screen":
            n = (q.get("lines") or ["60"])[0]
            return self._run(lambda: hub.screen((q.get("session") or [None])[0],
                                                min(int(n), 200) if n.isdigit() else 60))
        if u.path == "/v1/events":
            last = self.headers.get("Last-Event-ID") or (q.get("since") or [None])[0]
            return self._sse(hub.subscribe(int(last) if last and last.isdigit() else None), None)
        if u.path == "/v1/agent/stream":
            name, reg = (q.get("session") or [""])[0], (q.get("reg") or [""])[0]
            if not protocol.SESSION_RE.match(name) or not protocol.SECRET_RE.match(reg):
                return self._json(400, {"ok": False, "error": "bad_field", "detail": "session|reg"})
            try:
                if hub.who(reg) != name:
                    raise ProtocolError("not_registered")
            except ProtocolError as e:
                return self._json(403, {"ok": False, "error": e.code})
            aq = queue.Queue()
            hub.stream_opened(name, aq)
            return self._sse(aq, (hub, name))
        self._json(404, {"ok": False, "error": "not_found"})

    def do_POST(self):
        if not self._guard():
            return
        hub = self.server.hub
        path = urlparse(self.path).path
        if path == "/v1/upload":
            return self._upload()
        fn = {"/v1/send": hub.app, "/v1/agent/out": hub.agent, "/v1/hook": hub.hook, "/v1/hook/permission": hub.hook_permission,
                                   "/v1/enroll": hub.enroll, HTTP_HOOK: lambda body: hub.hook_claude(
                                       body, self.headers.get("X-HC-Secret", ""))}.get(path)
        if not fn:
            return self._json(404, {"ok": False, "error": "not_found"})
        self._run(lambda: fn(self._body()))

    def _peer_gone(self):
        try:
            r, _, _ = select.select([self.connection], [], [], 0)
            return bool(r) and self.connection.recv(1, socket.MSG_PEEK) == b""
        except OSError:
            return True

    def _sse(self, q, agent):
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-cache")
        self.send_header("Connection", "close")
        self.end_headers()
        self.close_connection = True
        hub = self.server.hub
        if not agent:
            hub.log("app_connected", via=self.server.kind)
        try:
            idle = 0
            while not self.server.stopping:
                try:
                    ev = q.get(timeout=0.5)
                except queue.Empty:
                    if self._peer_gone():   # the shim / app went away: do not wait for the next keepalive to notice
                        break
                    idle += 1
                    if idle >= 30:
                        self.wfile.write(b": keepalive\n\n")
                        self.wfile.flush()
                        idle = 0
                    continue
                idle = 0
                if ev is None:
                    break
                self.wfile.write(("id: %s\ndata: %s\n\n" % (ev.get("seq", ""), json.dumps(ev, ensure_ascii=False))).encode())
                self.wfile.flush()
                if agent:
                    hub.handed_over(agent[1], q)
        except OSError:
            pass
        finally:
            if agent:
                hub.stream_closed(agent[1], q)
            else:
                with hub.lock:
                    hub.subs.discard(q)
                hub.log("app_closed", via=self.server.kind)


class _Quiet:
    def handle_error(self, request, client_address):  # peers vanish all the time (tunnel, phone sleep)
        if not isinstance(sys.exc_info()[1], OSError):
            super().handle_error(request, client_address)


class TcpServer(_Quiet, ThreadingMixIn, HTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(self, addr, hub, token):
        self.hub, self.token, self.stopping, self.kind = hub, token, False, "tcp"
        super().__init__(addr, Handler)


class UnixServer(_Quiet, ThreadingMixIn, HTTPServer):
    daemon_threads = True
    address_family = socket.AF_UNIX

    def __init__(self, path, hub, token=None):
        self.hub, self.token, self.stopping, self.path, self.kind = hub, token, False, path, "unix"
        try:  # /tmp/hc-<uid> is the fallback when there is no XDG_RUNTIME_DIR: it may have been made by someone else
            for d in config.private_runtime_dirs(path):
                os.makedirs(d, mode=0o700, exist_ok=True)
                config.check_private_dir(d)
        except PermissionError as e:
            raise SystemExit("refusing to put the socket there: %s" % e)
        if os.path.exists(path):
            os.unlink(path)
        super().__init__(path, Handler)

    def server_bind(self):
        self.socket.bind(self.server_address)
        os.chmod(self.server_address, 0o600)
        self.server_name, self.server_port = "unix", 0

    def get_request(self):
        conn, _ = self.socket.accept()
        return conn, ("unix", 0)


def usage_fetchers_for(cfg):
    """The limit fetchers the service really uses: all of them, unless switched off in channel.json (usage.enabled) or by HC_NO_USAGE (tests, never a real call)."""
    return {} if os.environ.get("HC_NO_USAGE") or not cfg["usage"]["enabled"] else dict(usage.FETCHERS)


def serve(cfg, notifier=None, token=None, logger=None):
    """Start both listeners and the watcher; returns (hub, tcp, unix, stop_event, threads). `logger`: the journal writer, set before anything is logged."""
    hub = Hub(cfg, notifier or Notifier(cfg["notify"]))
    if logger:
        hub.logger = logger
    hub.usage_fetchers = usage_fetchers_for(cfg)
    if token is None:
        token = config.read_token(cfg, create=True)
    if not token or len(token) < config.MIN_TOKEN:
        raise SystemExit("refusing to start: the app token is empty or shorter than %d characters" % config.MIN_TOKEN)
    host = cfg["listen"]["host"]
    if host not in ("127.0.0.1", "localhost", "::1"):
        raise SystemExit("refusing to listen on %s: loopback only (use the SSH tunnel)" % host)
    tcp = TcpServer((host, cfg["listen"]["port"]), hub, token)
    unix = UnixServer(cfg["unix"], hub, token)
    stop = threading.Event()
    try:
        hub.recent.load()
    except Exception as e:   # the memory is an extra: whatever is wrong with its file, the service must start (Restart=on-failure would loop)
        hub.log("recent_ignored", why="load_failed", error=type(e).__name__)
    hub.recover(cfg["tmux_socket"])
    hub.cleanup_files()
    threads = [threading.Thread(target=s.serve_forever, daemon=True) for s in (tcp, unix)]
    threads.append(threading.Thread(target=hub.watch, args=(stop,), daemon=True))
    for t in threads:
        t.start()
    return hub, tcp, unix, stop, threads


def main(argv=None):
    ap = argparse.ArgumentParser(prog="hc-channeld")
    ap.add_argument("cmd", choices=["run", "token", "init"], nargs="?", default="run")
    ap.add_argument("--config")
    a = ap.parse_args(argv)
    cfg = config.load(a.config)
    if a.cmd == "token":
        print(config.read_token(cfg, create=True))
        return 0
    if a.cmd == "init":
        config.read_token(cfg, create=True)
        print("token file:", cfg["token_file"])
        return 0
    hub, tcp, unix, stop, threads = serve(cfg, logger=lambda line: print("hc-channeld: " + line, file=sys.stderr, flush=True))   # the journal of the user unit
    print("hc-channeld %s: tcp %s:%d, unix %s" % (__version__, cfg["listen"]["host"], cfg["listen"]["port"],
                                                   cfg["unix"]), file=sys.stderr, flush=True)
    try:
        while True:
            time.sleep(3600)
    except KeyboardInterrupt:
        stop.set()
        for s in (tcp, unix):
            s.stopping = True
            s.shutdown()
    return 0


if __name__ == "__main__":
    sys.exit(main())
