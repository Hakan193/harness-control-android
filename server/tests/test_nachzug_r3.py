"""Nachzug R3 (third look at the 0.9.5 channel package). The claims of a session are kept under the lock of the hub (two hooks at once lost a claim,
and with it the proof that the main Claude lives); a SessionEnd without a name does not end a session whose named process lives; a session without
tmux and without a claim ends after the usual grace when tmux itself says it is gone; an unclear process does not count as alive."""
import os
import queue
import shutil
import tempfile
import threading
import time
import unittest
from unittest import mock

from hcchannel import client, menus, procs
from tests import test_nachzug_r2 as R2
from tests import test_repeat_095 as R
from tests.helpers import enroll
from tests.test_daemon import make_hub
from tests.test_ende_sicher_095 import Base, spawn

start_of = R2.start_of


def meeting(real, wait=0.5):
    """Wraps a /proc check so that two threads meet in it once each: both have then read the claims, and without a lock both write back. With a lock the
    second one cannot arrive; the first one gives up after `wait` seconds and goes on."""
    barrier, seen = threading.Barrier(2, timeout=wait), set()

    def wrapped(*a):
        me = threading.get_ident()
        if me not in seen:
            seen.add(me)
            try:
                barrier.wait()
            except threading.BrokenBarrierError:
                pass
        return real(*a)
    return wrapped


def at_once(*fns):
    ts = [threading.Thread(target=f) for f in fns]
    for t in ts:
        t.start()
    for t in ts:
        t.join(10)


class ClaimsUnderLockTests(Base):
    def setUp(self):
        super().setUp()
        self.a, _ = spawn(self)
        self.b, _ = spawn(self)
        self.sa, self.sb = start_of(self.a), start_of(self.b)

    def named(self, p, s, event="working"):
        return lambda: self.hook(event, cpid=p.pid, cstart=s)

    def test_two_hooks_at_once_keep_both_claims(self):    # P2-1
        with mock.patch("hcchannel.procs.verify", meeting(procs.verify)):
            at_once(self.named(self.a, self.sa), self.named(self.b, self.sb))
        self.assertEqual(sorted(p for p, _ in self.hub.proc["main"]), sorted([self.a.pid, self.b.pid]))

    def test_a_session_end_and_a_new_claim_at_once_lose_nothing(self):
        self.hook("working", cpid=self.a.pid, cstart=self.sa)
        self.hook("working", cpid=self.b.pid, cstart=self.sb)
        c, _ = spawn(self)
        sc = start_of(c)
        with mock.patch("hcchannel.procs.gone", meeting(procs.gone)):
            at_once(self.named(self.b, self.sb, "ended"), self.named(c, sc))
        self.assertEqual(sorted(p for p, _ in self.hub.proc["main"]), sorted([self.a.pid, c.pid]))

    def test_a_scan_that_ends_the_session_does_not_overwrite_a_claim_that_came_meanwhile(self):
        self.close()
        self.hook("working", cpid=self.a.pid, cstart=self.sa)
        self.end(self.a)
        self.clock[0] += 10
        lines = []
        self.hub.logger = lines.append
        with mock.patch("hcchannel.procs.gone", meeting(procs.gone)):
            scan = threading.Thread(target=self.hub.scan_once)      # the scan first: it has read the age of the last sign of life when the hook comes
            scan.start()
            time.sleep(0.1)
            at_once(self.named(self.b, self.sb))
            scan.join(10)
        self.assertEqual([p for p, _ in self.hub.proc["main"]], [self.b.pid])
        self.assertNotIn("process_gone_ended session=main", lines)   # the decision was made on a claim list that was already outdated


class ClaimsOverHttpTests(unittest.TestCase):
    def test_two_hooks_at_once_over_the_unix_socket_keep_both_claims(self):    # P2-1, real HTTP
        self.tmp = os.path.realpath(tempfile.mkdtemp(prefix="hc-test-r3-"))
        self.addCleanup(shutil.rmtree, self.tmp, True)
        h = R.HttpBase.make(self)
        hub = h.hub
        sec = enroll(hub, "x1")
        a, _ = spawn(self)
        b, _ = spawn(self)

        def post(p):
            return lambda: client.post("/v1/hook", {"type": "hook", "tool": "claude", "reg": sec, "event": "working",
                                                    "cpid": p.pid, "cstart": start_of(p)})
        with mock.patch.dict(os.environ, {"HC_SOCKET": hub.cfg["unix"]}), mock.patch("hcchannel.procs.verify", meeting(procs.verify)):
            at_once(post(a), post(b))
        self.assertEqual(sorted(p for p, _ in hub.proc["x1"]), sorted([a.pid, b.pid]))


class UnnamedSessionEndTests(R2.SecondClaude):
    def test_a_session_end_without_a_name_does_not_end_a_session_whose_named_process_lives(self):    # P3-1
        self.hook("ended")
        self.assertEqual(self.state(), "working")
        self.assertEqual(len(self.hub.proc["main"]), 2)             # nothing is taken away either

    def test_the_session_still_ends_when_the_named_processes_are_gone_afterwards(self):
        self.hook("ended")
        self.end(self.main)
        self.end(self.second)
        self.assertEqual(self.scan_after(0), "working")
        self.assertEqual(self.scan_after(3.5), "ended")

    def test_one_unclear_one_gone_is_no_living_process_for_the_session_end(self):    # P3-4
        real = procs.gone
        self.end(self.second)
        with mock.patch("hcchannel.procs.gone", side_effect=lambda pid, start: None if pid == self.main.pid else real(pid, start)):
            self.by_second("ended")                                 # the second one named itself, the main one is unclear: nobody is known to live
        self.assertEqual(self.state(), "ended")

    def test_an_unclear_process_does_not_count_as_alive_for_an_unnamed_session_end(self):
        with mock.patch("hcchannel.procs.gone", return_value=None):
            self.hook("ended")
        self.assertEqual(self.state(), "ended")


class NoClaimNoName(Base):
    def test_a_session_end_without_a_name_and_without_a_claim_ends_as_before(self):
        self.hook("ended")
        self.assertEqual(self.state(), "ended")


class Mute(R2.Flaky):
    """has-session fails with an error (a tmux that does not answer) while `mute` is set."""
    mute = False

    def __call__(self, args, input=None, timeout=5):
        if self.mute and "has-session" in args:
            raise menus.TmuxError("timeout")
        return super().__call__(args, input, timeout)


class LostTmuxTests(unittest.TestCase):
    """The session has neither tmux (one capture failed) nor a claim; later tmux itself is gone."""

    def setUp(self):
        self.t = Mute()
        self.hub, _ = make_hub(self.t)
        self.clock = [1000.0]
        self.hub.now = lambda: self.clock[0]
        self.sec = enroll(self.hub, "main")
        self.hub.hook({"type": "hook", "tool": "claude", "reg": self.sec, "event": "working"})
        self.t.fail = True
        self.hub.scan_once()                                         # capture fails once: tmux = None
        self.t.fail = False
        self.hub.agents.pop("main", None)
        self.assertIsNone(self.hub.sessions["main"]["tmux"])
        self.assertNotIn("main", self.hub.proc)

    def scan(self, seconds):
        self.clock[0] += seconds
        self.hub.scan_once()
        return self.hub.sessions["main"]["state"]

    def test_it_ends_after_the_usual_grace_once_tmux_says_the_session_is_gone(self):    # P3-2
        self.t.envs.pop("=hc-main")
        self.assertEqual(self.scan(5), "working")                    # not before the grace
        self.assertEqual(self.scan(self.hub.SHIM_GONE_SECONDS), "ended")

    def test_a_tmux_that_does_not_answer_ends_nothing_however_long(self):
        self.t.envs.pop("=hc-main")
        self.t.mute = True
        for _ in range(3):
            self.assertEqual(self.scan(3600), "working")
        self.t.mute = False
        self.assertEqual(self.scan(1), "ended")                      # the same session, once tmux answers "gone"

    def test_a_living_tmux_session_is_never_ended_by_this(self):
        for _ in range(3):
            self.scan(3600)
        self.assertEqual(self.hub.sessions["main"]["state"], "working")
        self.assertEqual(self.hub.sessions["main"]["tmux"], "hc-main")   # and it got its tmux back as before


if __name__ == "__main__":
    unittest.main()
