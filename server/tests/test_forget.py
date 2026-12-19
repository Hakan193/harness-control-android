"""forget: the app removes a finished session from the service's tables; a running one is never touched.
The service also forgets a session that ended long ago by itself (`forget_after`)."""
import unittest

from hcchannel.protocol import ProtocolError
from tests.helpers import FakeTmux, enroll
from tests.test_daemon import events, make_hub


def forget(hub, session="w"):
    try:
        return hub.app({"v": 1, "type": "forget", "session": session})
    except ProtocolError as e:
        return e.code


def end(hub, name, secret):
    hub.hook({"type": "hook", "tool": "claude", "event": "ended", "reg": secret})   # SessionEnd


class ForgetTests(unittest.TestCase):
    def setUp(self):
        self.t = FakeTmux()
        self.hub, _ = make_hub(self.t)
        self.sec = enroll(self.hub, "w")

    def test_a_running_session_is_refused_and_untouched(self):
        before = (dict(self.hub.sessions["w"]), dict(self.hub.reg))
        n = len(self.hub.ring)
        self.assertEqual(forget(self.hub), "still_running")
        self.assertEqual((self.hub.sessions["w"], self.hub.reg), before)
        self.assertEqual(len(self.hub.ring), n)                      # no event either
        self.assertEqual(self.t.sent, [])                            # nothing sent to tmux

    def test_an_ended_session_goes_with_its_tables_and_an_event(self):
        card = self.hub._open_card("w", "terminal", "choice", "t", [], [{"id": "1", "label": "a"}], False, False)
        self.hub.input_state["w"] = "working"
        end(self.hub, "w", self.sec)
        self.assertEqual(self.hub.sessions["w"]["state"], "ended")
        self.assertEqual(forget(self.hub), {"ok": True})
        h = self.hub
        self.assertNotIn("w", h.sessions)
        self.assertNotIn("w", h.reg)
        self.assertNotIn("w", h.input_state)
        self.assertNotIn("w", h.subagents)
        self.assertFalse([c for c in h.cards.values() if c["event"]["session"] == "w"])
        self.assertEqual(events(h, "session_removed")[-1]["session"], "w")
        self.assertEqual([s["session"] for s in h.snapshot()["sessions"]], [])

    def test_a_session_whose_tmux_is_gone_goes_even_if_not_marked_ended(self):
        del self.t.envs["=hc-w"]                                     # the tmux session no longer exists
        self.assertEqual(forget(self.hub), {"ok": True})
        self.assertNotIn("w", self.hub.sessions)

    def test_unknown_name_and_bad_name(self):
        self.assertEqual(forget(self.hub, "nope"), "unknown_session")
        self.assertEqual(forget(self.hub, "../x"), "bad_field")

    def test_the_hook_secret_of_a_forgotten_session_is_dead(self):
        end(self.hub, "w", self.sec)
        forget(self.hub)
        with self.assertRaises(ProtocolError) as c:
            self.hub.who(self.sec)
        self.assertEqual(c.exception.code, "not_registered")

    def test_the_same_name_can_start_again(self):
        end(self.hub, "w", self.sec)
        forget(self.hub)
        enroll(self.hub, "w", secret="n" * 24)
        self.assertEqual(self.hub.sessions["w"]["state"], "idle")


class AutoForgetTests(unittest.TestCase):
    def setUp(self):
        self.t = FakeTmux()
        self.hub, _ = make_hub(self.t)
        self.clock = [1000.0]
        self.hub.now = lambda: self.clock[0]
        self.hub.cfg["forget_after"] = 60
        self.sec = enroll(self.hub, "w")
        end(self.hub, "w", self.sec)
        del self.t.envs["=hc-w"]

    def test_default_is_24_hours(self):
        from hcchannel import config
        self.assertEqual(config.load("/nonexistent")["forget_after"], 86400)

    def test_not_before_the_period_is_over(self):
        self.clock[0] += 59
        self.hub.scan_once()
        self.assertIn("w", self.hub.sessions)

    def test_after_the_period_the_session_is_forgotten(self):
        self.clock[0] += 61
        self.hub.scan_once()
        self.assertNotIn("w", self.hub.sessions)
        self.assertEqual(events(self.hub, "session_removed")[-1]["session"], "w")

    def test_an_ended_session_whose_tmux_still_exists_stays(self):
        self.t.envs["=hc-w"] = {"HC_SECRET": self.sec}
        self.clock[0] += 61
        self.hub.scan_once()
        self.assertIn("w", self.hub.sessions)

    def test_a_running_session_is_never_swept(self):
        enroll(self.hub, "r")
        self.clock[0] += 10 ** 6
        self.hub.scan_once()
        self.assertIn("r", self.hub.sessions)


if __name__ == "__main__":
    unittest.main()
