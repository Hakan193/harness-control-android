"""Memory for repeated sends: the app sends a message or an upload again because no answer came (time-out, cut line, restart of the service).
The first answer is kept under (chat, device, kind, id) and given again; nothing is delivered or stored twice. See PROTOKOLL.md 4 and 7c.

Limits (own choices, see the tests):
  SECONDS 3600   a repeat comes while the app still tries (outbox, "send again" after a time-out): minutes. An hour covers a phone that was
                 offline for a while; much longer would only keep the memory full of things nobody will repeat.
  MAX 500        as many as the event buffer of the service (`ring`, 500): what is older than that the app cannot replay either. 500 entries of
                 about 250 bytes are about 125 KB in memory and in the file.
  PER_SCOPE 100  one chat on one device keeps at most 100, so a loop that sends thousands of different ids cannot push out the entries of the
                 others. 100 is far more than anybody sends within the hour; a share of 10 pictures takes 10.
What is kept: a digest of the content (never the text), the first answer (ids, names, sizes: what the sender got anyway). Nothing of a failed try:
only an answered send is remembered, and a try that is running holds its key until it ends (a second one at the same time is `in_progress`)."""
import json
import os
import re
import secrets
import stat
import threading

from .protocol import ID_RE, SESSION_RE, ProtocolError

SECONDS = 3600
MAX = 500
PER_SCOPE = 100
MAX_FILE = 1 << 20          # a saved memory is about 125 KB: a bigger file is not ours
_ANSWER_KEYS = {"ok", "id", "route", "name", "mime", "size", "image"}
_TMP = re.compile(r"\A\.recent-[0-9a-f]{8}\.tmp\Z")   # what save() leaves behind when the service is killed between write and replace
_MAX_T = 1e12               # a time in seconds: year 33658. Nothing a clock writes is beyond it; NaN, infinity and 400-digit numbers all fail this test


class Recent:
    def __init__(self, lock, now, path, log):
        self.lock, self.now, self.path, self.log = lock, now, path, log   # path: callable -> file name; lock: the hub's lock
        self.entries = {}       # (session, device, kind "m"|"f", id) -> {"t", "done", "fp", "answer"}, oldest first
        self.io = threading.Lock()
        self.dirty = False      # an answer is in memory that the file does not hold yet (see finish)

    def claim(self, session, dev, kind, cid):
        """None: the caller owns the key now and must finish() or drop() it. Else the entry of the first try (`done`).
        A first try that still runs: ProtocolError in_progress, so two at once never both go through."""
        key = (session, dev, kind, cid)
        with self.lock:
            now = self.now()
            for k in [k for k, e in self.entries.items() if now - e["t"] >= SECONDS]:
                del self.entries[k]
            e = self.entries.get(key)
            if e:
                if not e["done"]:
                    raise ProtocolError("in_progress", "the first try is still running: wait, do not send again")
                return e
            self._make_room(session, dev)
            self.entries[key] = {"t": now, "done": False}
            return None

    def _make_room(self, session, dev):
        done = [k for k, e in self.entries.items() if e["done"]]
        mine = [k for k in done if k[:2] == (session, dev)]
        if len(mine) >= PER_SCOPE:
            del self.entries[mine[0]]
        elif len(self.entries) >= MAX:
            if not done:
                raise ProtocolError("busy", "too many sends are running")
            # the place comes from the fullest chat and device (its oldest entry), not from whoever is oldest: a device that sends a lot
            # cannot wipe the memory of a quiet one. ponytail: somebody who invents many `dev` values still spreads thin; the token holder is trusted.
            count = {}
            for k in done:
                count[k[:2]] = count.get(k[:2], 0) + 1
            top = max(count.values())
            del self.entries[next(k for k in done if count[k[:2]] == top)]

    def drop(self, session, dev, kind, cid):
        """The first try failed: nothing is remembered, a repeat is a new try."""
        with self.lock:
            e = self.entries.get((session, dev, kind, cid))
            if e and not e["done"]:
                del self.entries[(session, dev, kind, cid)]

    def finish(self, session, dev, kind, cid, fp, answer):
        """The first try is answered. The file is not written here: the hub calls save_dirty() once the shim has what was queued for it
        (a stop in between must not leave a file that calls the message delivered)."""
        with self.lock:
            self.entries.pop((session, dev, kind, cid), None)
            self.entries[(session, dev, kind, cid)] = {"t": self.now(), "done": True, "fp": fp, "answer": answer}
            self.dirty = True

    def save_dirty(self):
        with self.lock:
            d, self.dirty = self.dirty, False
        if d:
            self.save()

    @staticmethod
    def again(old, fp):
        """The answer of the first try for the same content; for other content under the same id an error that says nothing about the first."""
        if old["fp"] != fp:
            raise ProtocolError("cid_conflict", "this id was used for something else")
        return {**old["answer"], "duplicate": True}

    # ------------------------------------------------------------ file (survives a restart of the service)
    def save(self):
        """<files dir>/outbox/recent.json (the unit lets the service write only below inbox/ and outbox/), 0600, whole or not at all. A failure is logged and never fails the send: the memory in RAM stays."""
        with self.io:
            with self.lock:
                self.dirty = False
                rows = [{"s": k[0], "d": k[1], "k": k[2], "c": k[3], "t": e["t"], "f": e["fp"], "a": e["answer"]}
                        for k, e in self.entries.items() if e["done"]]
            path = self.path()
            tmp = os.path.join(os.path.dirname(path), ".recent-%s.tmp" % secrets.token_hex(4))
            try:
                os.makedirs(os.path.dirname(path), mode=0o700, exist_ok=True)
                st = os.lstat(os.path.dirname(path))
                if not stat.S_ISDIR(st.st_mode) or st.st_uid != os.getuid():
                    raise PermissionError("folder")
                fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
                try:
                    with os.fdopen(fd, "w", encoding="utf-8") as f:
                        json.dump({"v": 1, "entries": rows}, f)
                    os.replace(tmp, path)
                except BaseException:
                    try:
                        os.unlink(tmp)
                    except OSError:
                        pass
                    raise
            except OSError as e:
                self.log("recent_not_saved", error=type(e).__name__)

    def load(self):
        """After a restart. A file that is missing, damaged, too big, not ours or open to others gives an empty memory, never an error.
        Rows that are over (an hour) or not valid are dropped from the file as well; tmp files of a crash are removed."""
        self._remove_tmp()
        rows, seen = self._read()
        now = self.now()
        with self.lock:
            for r in sorted(rows, key=lambda r: r["t"]):
                if now - r["t"] >= SECONDS:
                    continue
                key = (r["s"], r["d"], r["k"], r["c"])
                self._make_room(r["s"], r["d"])
                self.entries[key] = {"t": min(r["t"], now), "done": True, "fp": r["f"], "answer": r["a"]}
            kept = len(self.entries)
        if seen and kept < seen:
            self.save()

    def _remove_tmp(self):
        d = os.path.dirname(self.path())
        try:
            names = os.listdir(d)
        except OSError:
            return
        for n in names:
            if _TMP.match(n):
                try:
                    st = os.lstat(os.path.join(d, n))
                    if st.st_uid == os.getuid():
                        os.unlink(os.path.join(d, n))
                except OSError:
                    pass

    def _read(self):
        """(valid rows, number of rows the file held)."""
        try:
            fd = os.open(self.path(), os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
        except OSError:
            return [], 0
        try:
            st = os.fstat(fd)
            if not stat.S_ISREG(st.st_mode) or st.st_uid != os.getuid() or st.st_mode & 0o077 or st.st_size > MAX_FILE:
                self.log("recent_ignored", why="not_ours")
                return [], 0
            with os.fdopen(fd, "r", encoding="utf-8") as f:
                fd = -1
                data = json.load(f)
            rows = data["entries"] if isinstance(data, dict) and isinstance(data.get("entries"), list) else []
            return [r for r in rows if _row_ok(r)], len(rows)
        except Exception as e:   # not only ValueError: a nested file is a RecursionError, and Claude Code can write this file (same user)
            self.log("recent_ignored", why="damaged", error=type(e).__name__)
            return [], 0
        finally:
            if fd >= 0:
                os.close(fd)


def _row_ok(r):
    return (isinstance(r, dict) and isinstance(r.get("s"), str) and SESSION_RE.match(r["s"])
            and isinstance(r.get("d"), str) and (r["d"] == "" or ID_RE.match(r["d"])) and r.get("k") in ("m", "f")
            and isinstance(r.get("c"), str) and ID_RE.match(r["c"])
            and isinstance(r.get("t"), (int, float)) and not isinstance(r["t"], bool) and 0 < r["t"] < _MAX_T
            and isinstance(r.get("f"), str) and re.fullmatch(r"[0-9a-f]{64}", r["f"])
            and isinstance(r.get("a"), dict) and set(r["a"]) <= _ANSWER_KEYS
            and all(v is None or isinstance(v, (str, int, float, bool)) for v in r["a"].values()))
