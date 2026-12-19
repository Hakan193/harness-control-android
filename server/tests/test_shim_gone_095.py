import os
import queue
import subprocess
import sys
import unittest

from tests.helpers import FakeTmux, enroll
from tests.test_daemon import make_hub


class ShimGone(unittest.TestCase):
    """No SessionEnd came, the channel of the session is gone. The session is ended only if tmux says its process is over (pane dead,
    or the process id of the pane is gone) AND for 30 s there was no sign of life (shim closed, shim open, hook)."""

    def setUp(self):
        self.t = FakeTmux()
        self.hub, _ = make_hub(self.t)
        self.clock = [1000.0]
        self.hub.now = lambda: self.clock[0]
        self.sec = enroll(self.hub, "main")
        self.q = queue.Queue()
        self.hub.stream_opened("main", self.q)
        self.hook("working")

    def hook(self, event, name="main", sec=None, **kw):
        self.hub.hook({"type": "hook", "tool": "claude", "reg": sec or self.sec, "event": event, **kw})

    def state(self, name="main"):
        return self.hub.sessions[name]["state"]

    def die(self, name="main"):
        self.t.panes["=hc-%s:" % name] = "1 4242"

    def scan_after(self, seconds, name="main"):
        self.clock[0] += seconds
        self.hub.scan_once()
        return self.state(name)

    def test_a_dead_process_is_ended_after_30_seconds_without_a_sign_of_life_not_before(self):
        self.die()
        self.hub.stream_closed("main", self.q)
        self.assertEqual(self.scan_after(0), "working")
        self.assertEqual(self.scan_after(30), "working")           # exactly 30 s: the grace is not over
        self.assertEqual(self.scan_after(0.5), "ended")

    def close(self):
        if self.hub.agents.get("main"):
            self.hub.stream_closed("main", self.hub.agents["main"])

    def test_a_living_process_is_never_ended_whatever_the_state_and_the_time(self):
        self.close()
        for event, want in (("working", "working"), ("done", "done"), ("ready", "waiting")):
            self.hook(event, text="ok")
            self.assertEqual(self.scan_after(3600), want, event)

    def test_a_crash_while_waiting_or_done_is_reported_too(self):
        for event, want in (("done", "done"), ("ready", "waiting")):
            self.hook(event, text="ok")
            self.assertEqual(self.state(), want)
            self.die()
            self.close()
            self.assertEqual(self.scan_after(31), "ended", event)
            self.t.panes.clear()
            self.hook("working")                                    # a later prompt brings the session back
            self.hub.stream_opened("main", self.q)

    def test_the_grace_counts_from_the_later_of_closing_and_the_last_hook(self):
        self.die()
        self.hub.stream_closed("main", self.q)
        self.clock[0] += 20
        self.hook("working")                                        # a hook 20 s after closing: the process was there then
        self.assertEqual(self.scan_after(29), "working")           # 29 s after the hook
        self.assertEqual(self.scan_after(2), "ended")

    def test_a_shim_that_is_open_again_keeps_the_session_even_if_tmux_says_dead(self):
        self.die()
        self.hub.stream_closed("main", self.q)
        self.clock[0] += 20
        self.hub.stream_opened("main", queue.Queue())
        self.assertEqual(self.scan_after(3600), "working")

    def test_unclear_answers_of_tmux_never_end_a_session(self):
        self.hub.stream_closed("main", self.q)
        for answer in ("garbage", "", "1", "x 4242", "2 4242", "0 abc", "1 4242 7"):
            self.t.panes["=hc-main:"] = answer
            self.assertEqual(self.scan_after(3600), "working", answer)
        self.t.missing.add("=hc-main:")                             # tmux itself fails
        self.assertEqual(self.scan_after(3600), "working")

    def test_a_process_id_that_is_gone_ends_the_session_one_that_lives_does_not(self):
        p = subprocess.Popen([sys.executable, "-c", "pass"])
        p.wait()
        self.hub.stream_closed("main", self.q)
        self.t.panes["=hc-main:"] = "0 %d" % os.getpid()
        self.assertEqual(self.scan_after(31), "working")
        self.t.panes["=hc-main:"] = "0 %d" % p.pid
        self.assertEqual(self.scan_after(1), "ended")

    def test_a_restarted_service_ends_a_session_whose_process_is_gone_after_the_grace(self):
        hub, _ = make_hub(self.t)                                   # the new service: no shim, no hook, state idle
        hub.now = lambda: self.clock[0]
        enroll(hub, "main")
        self.assertEqual(hub.sessions["main"]["state"], "idle")
        hub.scan_once()
        self.die()
        self.clock[0] += 29
        hub.scan_once()
        self.assertEqual(hub.sessions["main"]["state"], "idle")
        self.clock[0] += 2
        hub.scan_once()
        self.assertEqual(hub.sessions["main"]["state"], "ended")

    def test_a_session_without_a_shim_and_with_a_living_process_is_left_alone(self):
        sec = enroll(self.hub, "plain")
        self.hook("working", "plain", sec)
        self.assertEqual(self.scan_after(3600, "plain"), "working")

    def test_a_restarted_claude_whose_shim_is_not_there_yet_is_not_ended(self):
        self.die()
        self.hub.stream_closed("main", self.q)
        self.clock[0] += 3600
        self.hook("start")                                          # the old one is gone for an hour, a new one starts in the same pane
        self.hook("working")
        self.assertEqual(self.scan_after(5), "working")

    def test_the_ending_is_published_once_and_a_revived_session_with_a_living_process_stays(self):
        self.die()
        self.hub.stream_closed("main", self.q)
        lines = []
        self.hub.logger = lines.append
        self.scan_after(31)
        stamp = self.hub.ended_at["main"]
        for _ in range(3):
            self.scan_after(31)
        self.assertEqual([e["state"] for e in self.hub.ring if e["type"] == "state"], ["working", "ended"])
        self.assertEqual(self.hub.ended_at["main"], stamp)          # the time `forget_after` counts from is not moved by later scans
        self.assertEqual([l for l in lines if l.startswith("process_gone_ended")], ["process_gone_ended session=main"])
        self.t.panes.clear()
        self.hook("working")
        self.assertEqual(self.scan_after(60), "working")
        self.assertEqual(self.scan_after(60), "working")


if __name__ == "__main__":
    unittest.main()
