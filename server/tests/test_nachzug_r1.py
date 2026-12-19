"""Nachzug R1 (first review round of the 0.9.5 channel package): a damaged memory file never stops the start, a session is only ended on a
sure sign that its process is gone, repeats of resumable uploads, and the guards that the review found untested (M3, M4, M7, M13, M14, M18).
Every hub has its own folder, the HTTP tests their own port; the real-tmux test its own tmux server."""
import hashlib
import json
import os
import queue
import signal
import subprocess
import sys
import threading
import time
import unittest
from unittest import mock

from hcchannel import client, daemon, repeat
from tests import helpers
from tests.helpers import FakeTmux, enroll
from tests.test_daemon import events, make_hub
from tests import test_repeat_095 as R

BODY = R.PNG + b"\x07" * 3000
SHA = hashlib.sha256(BODY).hexdigest()
UID = "0123456789abcdef"


class FileBase(R.Base):
    def path(self):
        return os.path.join(self.tmp, "state", "outbox", "recent.json")

    def write(self, raw, mode=0o600):
        os.makedirs(os.path.dirname(self.path()), mode=0o700, exist_ok=True)
        with open(self.path(), "wb") as f:
            f.write(raw if isinstance(raw, bytes) else raw.encode())
        os.chmod(self.path(), mode)

    def row(self, **kw):
        r = {"s": "main", "d": "", "k": "m", "c": "m1", "t": self.clock[0] - 10, "f": "a" * 64,
             "a": {"ok": True, "id": "m1", "route": "channel"}}
        r.update(kw)
        return r

    def doc(self, *rows, t=None):
        """The file text; `t` is a literal that replaces the time of the first row (a number JSON itself would not write)."""
        text = json.dumps({"v": 1, "entries": list(rows)})
        return text if t is None else text.replace('"@@"', t)

    def load(self):
        hub = self.new_hub()
        hub.now = lambda: self.clock[0]
        lines = []
        hub.logger = lines.append
        hub.recent.load()
        return hub, lines


class DamagedFileTests(FileBase):
    def test_a_deeply_nested_file_gives_an_empty_memory_and_a_journal_line(self):
        self.write('{"entries":' + "[" * 100000 + "]" * 100000 + "}")
        hub, lines = self.load()
        self.assertEqual(hub.recent.entries, {})
        self.assertTrue(any(l.startswith("recent_ignored") for l in lines), lines)

    def test_numbers_that_break_the_clock_drop_their_row_and_keep_the_others(self):
        for lit in ("1" + "0" * 400, "NaN", "Infinity", "-Infinity", "1e999", "-5", "0", "1e13", '"1"', "null", "true"):
            self.write(self.doc(self.row(t="@@"), self.row(c="m2"), t=lit))
            hub, lines = self.load()
            self.assertEqual([k[3] for k in hub.recent.entries], ["m2"], lit)

    def test_serve_starts_even_when_loading_fails_in_a_way_nobody_thought_of(self):
        with mock.patch.object(daemon.Recent, "load", side_effect=RuntimeError("x")):
            h = R.HttpBase.make(self)
        self.assertEqual(h.hub.recent.entries, {})
        self.assertEqual(h.req("GET", "/v1/hello")[0], 200)

    def test_serve_starts_with_a_nested_file(self):
        self.write('{"entries":' + "[" * 100000 + "]" * 100000 + "}")
        h = R.HttpBase.make(self)
        self.assertEqual(h.hub.recent.entries, {})

    def test_an_entry_dated_in_the_future_expires_an_hour_after_loading_not_later(self):
        self.write(self.doc(self.row(t=self.clock[0] + 3000)))
        hub, _ = self.load()
        self.assertEqual(list(hub.recent.entries.values())[0]["t"], self.clock[0])

    def test_an_entry_exactly_an_hour_old_is_not_loaded_one_second_younger_is(self):
        self.write(self.doc(self.row(t=self.clock[0] - 3600), self.row(c="m2", t=self.clock[0] - 3599)))
        hub, _ = self.load()
        self.assertEqual([k[3] for k in hub.recent.entries], ["m2"])

    def test_a_file_over_the_size_limit_is_not_ours(self):
        self.write(self.doc(self.row()) + " " * (repeat.MAX_FILE + 10))
        hub, lines = self.load()
        self.assertEqual(hub.recent.entries, {})
        self.assertTrue(any(l.startswith("recent_ignored") for l in lines), lines)

    def test_a_file_of_another_owner_is_not_ours(self):
        self.write(self.doc(self.row()))
        with mock.patch("hcchannel.repeat.os.getuid", return_value=os.getuid() + 1):
            hub, lines = self.load()
        self.assertEqual(hub.recent.entries, {})
        self.assertTrue(any(l.startswith("recent_ignored") for l in lines), lines)

    def test_loading_drops_what_is_over_or_broken_from_the_file_too(self):
        self.write(self.doc(self.row(), self.row(c="old", t=self.clock[0] - 7200), {"s": 1}))
        self.load()
        with open(self.path(), encoding="utf-8") as f:
            self.assertEqual([r["c"] for r in json.load(f)["entries"]], ["m1"])

    def test_tmp_files_left_by_a_crash_are_removed_at_the_start_and_only_those(self):
        d = os.path.dirname(self.path())
        os.makedirs(d, mode=0o700, exist_ok=True)
        for n in (".recent-deadbeef.tmp", ".recent-01234567.tmp", "other.tmp", ".recent-zz.tmp"):
            with open(os.path.join(d, n), "w") as f:
                f.write("x")
        self.load()
        self.assertEqual(sorted(os.listdir(d)), [".recent-zz.tmp", "other.tmp"])


class GuardTests(R.Base):
    def test_a_surprise_in_the_first_try_frees_the_message_key(self):
        orig = self.hub._deliver
        calls = []

        def flaky(*a, **k):
            calls.append(1)
            if len(calls) == 1:
                raise RuntimeError("boom")
            return orig(*a, **k)
        self.hub._deliver = flaky
        with self.assertRaises(RuntimeError):
            self.hub.app(R.msg())
        r = self.hub.app(R.msg())                       # not `in_progress` for an hour: a new try
        self.assertEqual((r["ok"], "duplicate" in r), (True, False))
        self.assertEqual(len(self.delivered()), 1)

    def test_a_surprise_in_the_first_upload_frees_the_key_of_a_whole_file_and_of_a_resumable_one(self):
        with mock.patch.object(self.hub, "_receive_checked", side_effect=RuntimeError("boom")), \
                mock.patch.object(self.hub, "_part_checked", side_effect=RuntimeError("boom")):
            with self.assertRaises(RuntimeError):
                self.hub.receive_file("main", "a.png", len(R.PNG), R.Reader(R.PNG), "", "c1", "")
            with self.assertRaises(RuntimeError):
                self.hub.receive_part("main", "a.png", len(BODY), R.Reader(BODY), "", UID, 0, len(BODY), SHA, "c2", "")
        self.assertNotIn("duplicate", self.hub.receive_file("main", "a.png", len(R.PNG), R.Reader(R.PNG), "", "c1", ""))
        self.assertNotIn("duplicate", self.hub.receive_part("main", "a.png", len(BODY), R.Reader(BODY), "", UID, 0, len(BODY), SHA, "c2", ""))

    def test_the_repeat_of_a_file_with_a_false_length_is_refused_without_reading(self):
        self.hub.receive_file("main", "a.png", len(R.PNG), R.Reader(R.PNG), "", "c1", "")
        calls = []
        for length in (10 ** 12, 0, -1):
            self.assertEqual(R.code(self.hub.receive_file, "main", "a.png", length, lambda n: calls.append(n) or b"", "", "c1", ""),
                             "bad_field", length)
        self.assertEqual(calls, [])

    def test_a_repeat_is_recognised_until_the_hour_is_full_and_not_a_moment_longer(self):
        self.hub.app(R.msg(id="b"))
        self.clock[0] += 3599.9
        self.assertTrue(self.hub.app(R.msg(id="b"))["duplicate"])
        self.hub.app(R.msg(id="c"))
        self.clock[0] += 3600
        self.assertNotIn("duplicate", self.hub.app(R.msg(id="c")))

    def test_the_fullest_chat_gives_up_a_place_not_the_oldest_of_somebody_else(self):
        self.hub.app(R.msg(id="mine", dev="a"))                                   # the oldest of all, alone in its chat and device
        for d in "bcde":
            for i in range(100):
                self.hub.app(R.msg(id="i%d" % i, dev=d))
        for i in range(99):
            self.hub.app(R.msg(id="j%d" % i, dev="f"))
        self.hub.app(R.msg(id="x", dev="g"))                                      # the 501st
        self.assertTrue(self.hub.app(R.msg(id="mine", dev="a"))["duplicate"])
        self.assertNotIn("duplicate", self.hub.app(R.msg(id="i0", dev="b")))      # a place came from a full chat


class HandoverTests(FileBase):
    """A memory entry is written to the file only when the service has passed the message on to the shim: a stop in between must not
    leave a message that the file calls delivered and nobody got."""

    def test_the_file_waits_until_the_queue_of_the_shim_is_empty(self):
        self.hub.app(R.msg())
        self.assertFalse(os.path.exists(self.path()))             # queued, not yet written to the shim
        self.assertTrue(self.hub.app(R.msg())["duplicate"])       # a repeat in the same run is answered anyway
        self.delivered()                                          # the stream wrote it
        self.hub.handed_over("main", self.q)
        with open(self.path(), encoding="utf-8") as f:
            self.assertEqual([r["c"] for r in json.load(f)["entries"]], ["m1"])

    def test_a_queue_that_is_not_empty_yet_keeps_the_file_back(self):
        self.hub.app(R.msg())
        self.hub.handed_over("main", self.q)
        self.assertFalse(os.path.exists(self.path()))

    def test_an_answer_nothing_is_waiting_for_goes_to_the_file_at_once(self):
        row = ("main", "", "m", "c9", "a" * 64, {"ok": True, "id": "c9", "route": "tmux"})
        self.hub.stream_closed("main", self.q)                    # no shim: nothing queued (a text pasted through tmux)
        self.hub._remember(*row)
        with open(self.path(), encoding="utf-8") as f:
            self.assertEqual([r["c"] for r in json.load(f)["entries"]], ["c9"])

    def test_a_stream_that_has_nothing_left_in_its_queue_lets_the_file_be_written_at_once(self):
        self.hub._remember("main", "", "m", "c8", "b" * 64, {"ok": True, "id": "c8", "route": "channel"})
        self.assertTrue(os.path.exists(self.path()))

    def test_the_real_stream_writes_the_file_after_it_wrote_the_message(self):
        h = R.HttpBase.make(self)
        sec = h.hub.reg["main"]["secret"]
        c = client.UnixConn(h.unix.path)
        c.request("GET", "/v1/agent/stream?session=main&reg=" + sec)
        r = c.getresponse()
        deadline = time.time() + 5
        while h.hub.agents.get("main") is not None and h.hub.agents["main"] is h.q and time.time() < deadline:
            time.sleep(0.02)
        self.assertEqual(h.req("POST", "/v1/send", json.dumps({"v": 1, "type": "message", "session": "main", "text": "hallo", "id": "m9"}).encode())[0], 200)
        got = None
        while got is None and time.time() < deadline:
            ln = r.readline().decode()
            if ln.startswith("data: ") and '"message"' in ln:
                got = ln
        self.assertIsNotNone(got)
        while not os.path.exists(os.path.join(self.tmp, "state", "outbox", "recent.json")) and time.time() < deadline:
            time.sleep(0.02)
        self.assertTrue(os.path.exists(os.path.join(self.tmp, "state", "outbox", "recent.json")))
        c.close()


class ResumableRepeatTests(R.Base):
    def part(self, data=BODY, offset=0, cid="c1", dev="", sha=SHA, name="a.png", text="", read=None, total=None):
        body = data[offset:]
        return self.hub.receive_part("main", name, len(body), read or R.Reader(body), text, UID, offset, total or len(data), sha, cid, dev)

    def test_the_finished_upload_repeated_is_answered_with_duplicate_and_nothing_is_stored_twice(self):
        a = self.part()
        rd = R.Reader(BODY)
        b = self.part(read=rd)
        self.assertEqual((len(self.inbox()), len(events(self.hub, "message")), len(self.delivered())), (1, 1, 1))
        self.assertTrue(b["duplicate"])
        self.assertEqual(b["id"], a["id"])
        self.assertEqual(rd.left(), 0)                              # the body of the repeat is read and dropped

    def test_a_piece_that_fails_frees_the_key_the_next_piece_goes_on_and_only_the_end_is_remembered(self):
        self.assertEqual(R.code(self.part, read=R.Reader(BODY[:1000]), cid="c1"), "bad_field")     # the line breaks after 1000 bytes
        got = self.hub.upload_status("main", UID)
        self.assertEqual(got, 1000)
        r = self.part(offset=got)
        self.assertNotIn("duplicate", r)
        self.assertEqual((len(self.inbox()), len(self.delivered())), (1, 1))
        self.assertTrue(self.part()["duplicate"])

    def test_the_same_cid_with_another_file_is_an_error_and_says_nothing_about_the_first(self):
        a = self.part()
        other = b"\x89PNG\r\n\x1a\n" + b"\x09" * 100
        with self.assertRaises(R.ProtocolError) as cm:
            self.part(data=other, sha=hashlib.sha256(other).hexdigest())
        self.assertEqual(cm.exception.code, "cid_conflict")
        self.assertNotIn(a["id"], cm.exception.detail)
        self.assertEqual(len(self.inbox()), 1)

    def test_another_device_with_the_same_cid_is_a_new_upload_and_the_whole_file_digest_matches_the_plain_upload(self):
        a = self.part(dev="x")
        self.assertNotIn("duplicate", self.part(dev="y"))
        self.assertEqual(len(self.inbox()), 2)
        plain = self.hub.receive_file("main", "a.png", len(BODY), R.Reader(BODY), "", "c1", "x")      # same file, whole: the same content
        self.assertEqual((plain["id"], plain["duplicate"]), (a["id"], True))

    def test_a_repeat_while_the_first_try_still_runs_is_in_progress(self):
        inside, go = threading.Event(), threading.Event()

        def slow(n):
            inside.set()
            go.wait(5)
            return b""
        out = []
        t = threading.Thread(target=lambda: out.append(R.code(self.part, read=slow)))
        t.start()
        self.assertTrue(inside.wait(5))
        self.assertEqual(R.code(self.part, cid="c1"), "in_progress")
        go.set()
        t.join(5)
        self.assertEqual(out, ["bad_field"])

    def test_without_cid_a_resumable_upload_works_as_before(self):
        self.assertNotIn("duplicate", self.part(cid=""))
        self.assertNotIn("duplicate", self.part(cid=""))                    # as before: a second upload is a second file
        self.assertEqual(len(self.inbox()), 2)

    def test_the_repeat_over_http_is_marked(self):
        h = R.HttpBase.make(self)
        q = "/v1/upload?session=main&name=a.png&upload=%s&offset=0&total=%d&sha256=%s&cid=c7&dev=d1" % (UID, len(BODY), SHA)
        a = h.req("POST", q, BODY)
        b = h.req("POST", q, BODY)
        self.assertEqual((a[0], b[0]), (200, 200))
        self.assertTrue(b[1]["duplicate"])
        self.assertNotIn("duplicate", a[1])
        self.assertEqual(len(h.inbox()), 1)


class RealPane(unittest.TestCase):
    """The sure sign against a real tmux (own server, own socket): the pane of a process that ended with remain-on-exit."""

    @classmethod
    def setUpClass(cls):
        cls.name = "test-pane%d" % os.getpid()
        subprocess.run(["tmux", "-L", helpers.SOCK, "new-session", "-d", "-s", "hc-" + cls.name, "sleep", "300"],
                       capture_output=True, env=helpers.clean_env(), check=True)
        subprocess.run(["tmux", "-L", helpers.SOCK, "set-option", "-g", "remain-on-exit", "on"],
                       capture_output=True, env=helpers.clean_env(), check=True)

    @classmethod
    def tearDownClass(cls):
        helpers.tmux("kill-session", "-t", "=hc-" + cls.name)

    def test_a_pane_is_alive_while_its_process_runs_and_gone_when_it_ends(self):
        hub, _ = make_hub(FakeTmux())
        enroll(hub, self.name)
        hub.tmux = lambda args, input=None, timeout=5: helpers.run(args[2:], input, timeout)
        self.assertFalse(hub._process_gone(self.name))
        pid = int(helpers.tmux("display-message", "-p", "-t", "=hc-%s:" % self.name, "#{pane_pid}").stdout.strip())
        os.kill(pid, signal.SIGKILL)
        end = time.time() + 5
        while not hub._process_gone(self.name) and time.time() < end:
            time.sleep(0.05)
        self.assertTrue(hub._process_gone(self.name))


if __name__ == "__main__":
    unittest.main()
