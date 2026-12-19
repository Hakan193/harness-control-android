"""A send the app repeats (no answer came: time-out, cut line, restart of the service) must not arrive twice.
Messages are recognised by their `id`, uploads by `cid`; both per chat (session) and device (`dev`). Nothing here talks to a running service:
every hub has its own folder, the HTTP tests their own port."""
import http.client
import io
import json
import os
import queue
import shutil
import stat
import tempfile
import threading
import unittest

from hcchannel import config, daemon, protocol
from hcchannel.notify import Notifier
from hcchannel.protocol import ProtocolError
from tests.helpers import FakeTmux, enroll
from tests.test_daemon import events, make_hub

PNG = b"\x89PNG\r\n\x1a\n" + b"\x00" * 24
PNG2 = b"\x89PNG\r\n\x1a\n" + b"\x01" * 24


class Reader:
    def __init__(self, data):
        self.b = io.BytesIO(data)

    def __call__(self, n):
        return self.b.read(n)

    def left(self):
        return len(self.b.getvalue()) - self.b.tell()


def code(fn, *a, **kw):
    try:
        fn(*a, **kw)
    except ProtocolError as e:
        return e.code
    return None


def msg(text="hallo", id="m1", session="main", **kw):
    return {"v": 1, "type": "message", "session": session, "text": text, "id": id, **kw}


class Base(unittest.TestCase):
    def setUp(self):
        self.tmp = os.path.realpath(tempfile.mkdtemp(prefix="hc-test-rep-"))
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.hub = self.new_hub()
        self.clock = [1_000_000.0]
        self.hub.now = lambda: self.clock[0]
        self.sec = enroll(self.hub, "main")
        self.q = queue.Queue()
        self.hub.stream_opened("main", self.q)

    def new_hub(self):
        hub, _ = make_hub()
        hub.cfg["files"] = {**hub.cfg["files"], "dir": os.path.join(self.tmp, "state")}
        return hub

    def delivered(self):
        out = []
        while not self.q.empty():
            out.append(self.q.get_nowait())
        return out

    def inbox(self):
        d = os.path.join(self.tmp, "state", "inbox", "main")
        return sorted(os.listdir(d)) if os.path.isdir(d) else []

    def settle(self):
        """What the stream of the shim does: it writes what is queued, then the memory goes to its file (Nachzug R1: not before)."""
        self.delivered()
        self.hub.handed_over("main", self.q)


class MessageRepeatTests(Base):
    def test_the_same_id_is_delivered_once_and_answered_the_same(self):
        a = self.hub.app(msg())
        b = self.hub.app(msg())
        self.assertEqual(len(self.delivered()), 1)
        self.assertEqual(len(events(self.hub, "message")), 1)
        self.assertEqual((b["ok"], b["id"], b["route"], b["duplicate"]), (True, "m1", a["route"], True))
        self.assertNotIn("duplicate", a)                       # the first answer is the old one, unchanged

    def test_without_an_id_nothing_is_remembered(self):
        self.hub.app({"v": 1, "type": "message", "session": "main", "text": "x"})
        self.hub.app({"v": 1, "type": "message", "session": "main", "text": "x"})
        self.assertEqual(len(self.delivered()), 2)

    def test_the_same_id_in_another_chat_or_from_another_device_is_a_new_message(self):
        enroll(self.hub, "other")
        q2 = queue.Queue()
        self.hub.stream_opened("other", q2)
        self.hub.app(msg())
        self.hub.app(msg(session="other"))
        self.hub.app(msg(dev="phone-2"))
        self.assertEqual(len(self.delivered()), 2)
        self.assertEqual(q2.qsize(), 1)
        self.assertTrue(self.hub.app(msg(dev="phone-2"))["duplicate"])
        self.assertNotIn("duplicate", self.hub.app(msg(dev="phone-3")))

    def test_the_same_id_with_another_text_is_an_error_and_tells_nothing_about_the_first(self):
        self.hub.app(msg("geheimer Text der ersten", id="m-secret-1"))
        with self.assertRaises(ProtocolError) as cm:
            self.hub.app(msg("etwas anderes", id="m-secret-1"))
        e = cm.exception
        self.assertEqual(e.code, "cid_conflict")
        self.assertNotIn("geheimer", e.detail)
        self.assertEqual(len(self.delivered()), 1)
        self.assertTrue(self.hub.app(msg("geheimer Text der ersten", id="m-secret-1"))["duplicate"])   # the conflict did not spoil it

    def test_a_failed_first_try_does_not_block_the_repeat(self):
        sec = enroll(self.hub, "plain")                       # tool claude, no channel, no hook state: "no_hook_state"
        self.assertEqual(code(self.hub.app, msg(session="plain", id="p1")), "no_hook_state")
        self.hub.stream_opened("plain", queue.Queue())        # the channel is there now
        r = self.hub.app(msg(session="plain", id="p1"))
        self.assertEqual((r["ok"], r["route"]), (True, "channel"))
        self.assertNotIn("duplicate", r)
        self.assertEqual(len(events(self.hub, "message")), 1)

    def test_a_repeat_after_the_session_ended_gets_the_old_answer_not_an_error(self):
        self.hub.app(msg())
        self.hub.hook({"type": "hook", "tool": "claude", "reg": self.sec, "event": "ended"})
        self.assertTrue(self.hub.app(msg())["duplicate"])      # it arrived before the end
        self.assertEqual(code(self.hub.app, msg(id="new")), "session_ended")

    def test_two_at_once_do_not_both_go_through(self):
        go, inside = threading.Event(), threading.Event()
        real = self.hub._to_agent

        def slow(name, item):
            inside.set()
            go.wait(5)
            return real(name, item)
        self.hub._to_agent = slow
        first = []
        t = threading.Thread(target=lambda: first.append(self.hub.app(msg())))
        t.start()
        self.assertTrue(inside.wait(5))
        self.assertEqual(code(self.hub.app, msg()), "in_progress")
        go.set()
        t.join(5)
        self.assertEqual(first[0]["ok"], True)
        self.assertTrue(self.hub.app(msg())["duplicate"])
        self.assertEqual(len(self.delivered()), 1)

    def test_a_bad_dev_is_refused(self):
        for bad in ("a b", "x" * 65, "ä", 5):
            self.assertEqual(code(protocol.parse, msg(dev=bad), "app"), "bad_field", repr(bad))
        self.assertEqual(protocol.parse(msg(), "app").get("dev"), None)
        self.assertEqual(protocol.parse(msg(dev="phone_1-a"), "app")["dev"], "phone_1-a")


class UploadRepeatTests(Base):
    def up(self, data=PNG, cid="c1", dev="", name="a.png", text="", read=None):
        return self.hub.receive_file("main", name, len(data), read or Reader(data), text, cid, dev)

    def test_the_same_cid_stores_one_file_announces_one_message_and_answers_the_same(self):
        a = self.up()
        rd = Reader(PNG)
        b = self.up(read=rd)
        self.assertEqual(len(self.inbox()), 1)
        self.assertEqual(len(events(self.hub, "message")), 1)
        self.assertEqual(len(self.delivered()), 1)
        self.assertEqual({k: b[k] for k in ("id", "name", "mime", "size", "image")}, {k: a[k] for k in ("id", "name", "mime", "size", "image")})
        self.assertTrue(b["duplicate"])
        self.assertEqual(rd.left(), 0)                          # the body of the repeat is read to the end (the connection stays usable)

    def test_without_cid_everything_is_new_as_before(self):
        self.up(cid="")
        self.up(cid="")
        self.assertEqual(len(self.inbox()), 2)

    def test_another_chat_or_device_with_the_same_cid_is_a_new_upload(self):
        self.up()
        self.up(dev="phone-2")
        self.assertEqual(len(self.inbox()), 2)
        enroll(self.hub, "other")
        self.hub.stream_opened("other", queue.Queue())
        self.hub.receive_file("other", "a.png", len(PNG), Reader(PNG), "", "c1", "")
        self.assertEqual(len(os.listdir(os.path.join(self.tmp, "state", "inbox", "other"))), 1)

    def test_the_same_cid_with_other_content_is_an_error_and_tells_nothing_about_the_first(self):
        a = self.up(name="rechnung-hans.png")
        for other in (dict(data=PNG2), dict(name="anders.png"), dict(text="Unterschrift")):
            with self.assertRaises(ProtocolError) as cm:
                self.up(**other)
            e = cm.exception
            self.assertEqual(e.code, "cid_conflict")
            self.assertNotIn(a["id"], e.detail)
            self.assertNotIn("rechnung", e.detail)
        self.assertEqual(len(self.inbox()), 1)
        self.assertTrue(self.up(name="rechnung-hans.png")["duplicate"])

    def test_a_failed_first_upload_does_not_block_the_repeat(self):
        short = Reader(PNG[:10])
        self.assertEqual(code(self.hub.receive_file, "main", "a.png", len(PNG), short, "", "c1", ""), "bad_field")
        self.assertEqual(self.inbox(), [])
        r = self.up()
        self.assertNotIn("duplicate", r)
        self.assertEqual(len(self.inbox()), 1)
        self.hub.stream_closed("main", self.q)                  # refused for another reason: no channel
        self.assertEqual(code(self.up, cid="c2"), "no_channel")
        self.hub.stream_opened("main", self.q)
        self.assertNotIn("duplicate", self.up(cid="c2"))

    def test_a_repeat_after_the_channel_dropped_still_gets_the_old_answer(self):
        a = self.up()
        self.hub.stream_closed("main", self.q)
        self.assertEqual(self.up()["id"], a["id"])

    def test_two_at_once_do_not_both_go_through(self):
        go, inside = threading.Event(), threading.Event()

        def slow(n):
            inside.set()
            go.wait(5)
            return b""
        first = []
        t = threading.Thread(target=lambda: first.append(code(self.hub.receive_file, "main", "a.png", len(PNG), slow, "", "c1", "")))
        t.start()
        self.assertTrue(inside.wait(5))
        self.assertEqual(code(self.up), "in_progress")
        go.set()
        t.join(5)
        self.assertEqual(first, ["bad_field"])                  # the first had no body: it failed and gave the key back
        self.assertNotIn("duplicate", self.up())                # ... so the repeat is not locked out

    def test_a_bad_cid_is_refused_over_http(self):
        h = HttpBase.make(self)
        for bad in ("a%20b", "x" * 65, "%C3%A4", "a%2Fb"):
            self.assertEqual(h.req("POST", "/v1/upload?session=main&name=a&cid=" + bad, PNG)[0], 400, bad)
        self.assertEqual(h.inbox(), [])


class HttpBase:
    """A real listener on its own port with its own folder (never the running service)."""

    @classmethod
    def make(cls, t, run="run"):
        self = cls()
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(t.tmp, run, "c.sock")
        cfg["files"] = {**cfg["files"], "dir": os.path.join(t.tmp, "state")}
        self.token = "t" * 40
        self.hub, self.tcp, self.unix, self.stop, _ = daemon.serve(cfg, notifier=Notifier({}), token=self.token)
        self.hub.tmux = FakeTmux()
        self.hub.home = os.path.join(t.tmp, "home")
        enroll(self.hub, "main")
        self.q = queue.Queue()
        self.hub.stream_opened("main", self.q)
        self.port = self.tcp.server_address[1]
        self.tmp = t.tmp

        def shutdown():
            self.stop.set()
            for s in (self.tcp, self.unix):
                s.stopping = True
                s.shutdown()
                s.server_close()
        t.addCleanup(shutdown)
        return self

    def req(self, method, path, body=None):
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        c.request(method, path, body, {"Authorization": "Bearer " + self.token})
        r = c.getresponse()
        data = r.read()
        c.close()
        return r.status, json.loads(data or b"{}")

    def inbox(self):
        d = os.path.join(self.tmp, "state", "inbox", "main")
        return os.listdir(d) if os.path.isdir(d) else []


class HttpTests(Base):
    def setUp(self):
        super().setUp()
        self.h = HttpBase.make(self)

    def test_hello_says_what_the_service_can(self):
        s, b = self.h.req("GET", "/v1/hello")
        self.assertEqual((s, b["protocol"]), (200, 1))
        self.assertIn("cid", b["caps"])

    def test_upload_twice_over_http_one_file_the_second_marked(self):
        s1, a = self.h.req("POST", "/v1/upload?session=main&name=a.png&cid=run1-chat1-p0&dev=phone-1", PNG)
        s2, b = self.h.req("POST", "/v1/upload?session=main&name=a.png&cid=run1-chat1-p0&dev=phone-1", PNG)
        self.assertEqual((s1, s2), (200, 200))
        self.assertEqual((a["id"], b["id"], b.get("duplicate")), (a["id"], a["id"], True))
        self.assertNotIn("duplicate", a)
        self.assertEqual(len(self.h.inbox()), 1)
        s3, c = self.h.req("POST", "/v1/upload?session=main&name=a.png&cid=run1-chat1-p0&dev=phone-1", PNG2)
        self.assertEqual((s3, c["error"]), (409, "cid_conflict"))

    def test_an_old_app_without_cid_and_dev_works_as_before(self):
        s, a = self.h.req("POST", "/v1/upload?session=main&name=a.png", PNG)
        s2, b = self.h.req("POST", "/v1/upload?session=main&name=a.png", PNG)
        self.assertEqual((s, s2, a["id"] != b["id"], len(self.h.inbox())), (200, 200, True, 2))
        s, m = self.h.req("POST", "/v1/send", json.dumps(msg(id="old1")).encode())
        self.assertEqual((s, m["ok"], m["route"]), (200, True, "channel"))

    def settle_http(self):
        while not self.h.q.empty():
            self.h.q.get_nowait()
        self.h.hub.handed_over("main", self.h.q)

    def test_the_service_loads_the_memory_of_its_folder_when_it_starts(self):
        self.h.req("POST", "/v1/send", json.dumps(msg(id="r1")).encode())
        self.settle_http()
        h2 = HttpBase.make(self, run="run2")                 # a second service on the same folder: what a restart does
        s, b = h2.req("POST", "/v1/send", json.dumps(msg(id="r1")).encode())
        self.assertEqual((s, b.get("duplicate")), (200, True))

    def test_a_message_twice_over_http(self):
        self.h.req("POST", "/v1/send", json.dumps(msg(id="w1", dev="phone-1")).encode())
        s, b = self.h.req("POST", "/v1/send", json.dumps(msg(id="w1", dev="phone-1")).encode())
        self.assertEqual((s, b["duplicate"]), (200, True))
        s, b = self.h.req("POST", "/v1/send", json.dumps(msg("anderer", id="w1", dev="phone-1")).encode())
        self.assertEqual((s, b["error"]), (409, "cid_conflict"))
        self.assertEqual(len(events(self.h.hub, "message")), 1)


class LimitTests(Base):
    def test_a_repeat_is_recognised_for_an_hour_and_not_after(self):
        self.hub.app(msg())
        self.clock[0] += 3599
        self.assertTrue(self.hub.app(msg())["duplicate"])
        self.hub.app(msg(id="m2"))
        self.clock[0] += 3601
        self.assertNotIn("duplicate", self.hub.app(msg(id="m2")))     # an hour is over (the check above did not renew it)
        self.assertEqual(len(self.delivered()), 3)

    def test_a_repeat_does_not_renew_the_time(self):
        self.hub.app(msg())
        self.clock[0] += 3000
        self.assertTrue(self.hub.app(msg())["duplicate"])
        self.clock[0] += 700
        self.assertNotIn("duplicate", self.hub.app(msg()))

    def fill(self, n, dev="", start=0):
        for i in range(start, start + n):
            self.hub.app(msg(id="i%d" % i, **({"dev": dev} if dev else {})))

    def test_one_chat_and_device_keeps_100_the_oldest_goes_first(self):
        self.fill(100)
        self.hub.app(msg(id="i100"))
        self.assertNotIn("duplicate", self.hub.app(msg(id="i0")))     # the oldest was forgotten (and now is the newest again)
        self.assertTrue(self.hub.app(msg(id="i100"))["duplicate"])
        self.assertTrue(self.hub.app(msg(id="i50"))["duplicate"])

    def test_a_chat_that_floods_does_not_push_out_the_others(self):
        self.hub.app(msg(id="mine", dev="a"))
        self.fill(300, dev="b")
        self.assertTrue(self.hub.app(msg(id="mine", dev="a"))["duplicate"])

    def test_all_together_keep_500_the_oldest_goes_first(self):
        for d in "abcde":
            self.fill(100, dev=d)
        self.assertTrue(self.hub.app(msg(id="i99", dev="a"))["duplicate"])      # 500 are kept
        self.hub.app(msg(id="x", dev="f"))                                      # the 501st
        self.assertNotIn("duplicate", self.hub.app(msg(id="i0", dev="a")))      # the oldest of all went
        self.assertTrue(self.hub.app(msg(id="i0", dev="e"))["duplicate"])       # a chat that is not the fullest keeps its oldest (Nachzug R1: the place of
        # the entry above came from the fullest chat and device, the first of five equals: b)


class RestartTests(Base):
    def reborn(self):
        """What a restart of the service does: a new hub on the same folder (the old one is dropped), the sessions come back."""
        self.settle()
        hub = self.new_hub()
        hub.now = lambda: self.clock[0]
        enroll(hub, "main")
        self.q = queue.Queue()
        hub.stream_opened("main", self.q)
        hub.recent.load()
        return hub

    def test_a_repeat_after_a_restart_is_still_recognised(self):
        a = self.hub.app(msg("vertraulich"))
        f = self.hub.receive_file("main", "a.png", len(PNG), Reader(PNG), "", "c1", "")
        self.hub = self.reborn()
        b = self.hub.app(msg("vertraulich"))
        self.assertEqual((b["id"], b["duplicate"]), (a["id"], True))
        g = self.hub.receive_file("main", "a.png", len(PNG), Reader(PNG), "", "c1", "")
        self.assertEqual((g["id"], g["duplicate"]), (f["id"], True))
        self.assertEqual((len(self.delivered()), len(self.inbox())), (0, 1))
        self.assertEqual(code(self.hub.app, msg("anders")), "cid_conflict")

    def test_the_hour_counts_across_the_restart_and_the_limits_hold_after_loading(self):
        self.hub.app(msg())
        self.hub.app(msg(id="m2"))
        self.clock[0] += 3601
        self.hub.app(msg(id="m3"))
        hub = self.reborn()
        self.assertNotIn("duplicate", hub.app(msg()))
        self.assertTrue(hub.app(msg(id="m3"))["duplicate"])

    def test_the_file_is_private_and_holds_no_text_and_no_path(self):
        self.hub.app(msg("Passwort ist hunter2"))
        self.hub.receive_file("main", "a.png", len(PNG), Reader(PNG), "Unterschrift", "c1", "")
        self.settle()
        p = os.path.join(self.tmp, "state", "outbox", "recent.json")
        self.assertEqual(stat.S_IMODE(os.stat(p).st_mode), 0o600)
        raw = open(p, encoding="utf-8").read()
        self.assertNotIn("hunter2", raw)
        self.assertNotIn("Unterschrift", raw)
        self.assertNotIn(self.tmp + "/state/inbox", raw)
        names = os.listdir(os.path.join(self.tmp, "state", "outbox"))
        self.assertEqual((names.count("recent.json"), [n for n in names if n.endswith(".tmp")]), (1, []))

    def test_a_damaged_or_foreign_file_starts_empty_and_does_not_stop_the_service(self):
        p = os.path.join(self.tmp, "state", "outbox", "recent.json")
        os.makedirs(os.path.dirname(p), exist_ok=True)
        for junk in ("{not json", "[]", '{"v": 1, "entries": [["x"]]}', '{"v": 1, "entries": "no"}', "\x00" * 10):
            with open(p, "w") as f:
                f.write(junk)
            os.chmod(p, 0o600)
            hub = self.reborn()
            self.assertEqual(hub.recent.entries, {}, junk)
        self.hub.app(msg())
        self.settle()
        os.chmod(p, 0o666)                                           # others could have written it: not trusted
        self.assertEqual(self.reborn().recent.entries, {})

    def test_a_file_that_cannot_be_written_does_not_fail_the_send(self):
        os.makedirs(os.path.join(self.tmp, "state", "outbox"))
        os.mkdir(os.path.join(self.tmp, "state", "outbox", "recent.json"))      # a directory in the way
        lines = []
        self.hub.logger = lines.append
        self.assertTrue(self.hub.app(msg())["ok"])
        self.assertTrue(self.hub.app(msg())["duplicate"])             # still remembered in memory
        self.settle()
        self.assertTrue(any(l.startswith("recent_not_saved") for l in lines), lines)

    def test_the_place_is_one_the_systemd_unit_lets_the_service_write(self):
        """ProtectHome=read-only: only the ReadWritePaths of the unit are writable. A memory beside them would never survive a restart."""
        unit = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "systemd", "hc-channeld.service")
        with open(unit, encoding="utf-8") as f:
            rw = [p.lstrip("-").replace("%h", "/H") for line in f if line.startswith("ReadWritePaths=") for p in line.split("=", 1)[1].split()]
        hub = self.new_hub()
        hub.cfg["files"]["dir"] = "/H/.local/share/harness-control"
        path = hub.recent.path()
        self.assertTrue(any(path.startswith(p.rstrip("/") + "/") for p in rw), (path, rw))


if __name__ == "__main__":
    unittest.main()
