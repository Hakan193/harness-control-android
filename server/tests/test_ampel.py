""" after the first-start dialogs of the tool are gone, Claude waits at its prompt - the light is "waiting", never "working" (green only while a turn runs)."""
import unittest

from tests.helpers import FakeTmux, enroll, screen, tgt
from tests.test_daemon import events, make_hub


class FirstStartLight(unittest.TestCase):
    def setUp(self):
        self.t = FakeTmux({tgt("main"): screen("fs_claude_trust_2346")})
        self.hub, _ = make_hub(self.t)
        enroll(self.hub, "main")
        self.hub.scan_once(); self.hub.scan_once()

    def test_a_first_start_dialog_is_shown_and_the_light_waits(self):
        self.assertEqual(events(self.hub, "choice")[-1]["kind"], "first_start")
        self.assertEqual(self.hub.sessions["main"]["state"], "waiting")

    def test_when_the_dialog_is_gone_the_light_does_not_turn_to_working(self):
        self.t.screens[tgt("main")] = screen("claude_idle_prompt")   # answered at the keyboard, Claude waits for the first prompt
        self.hub.scan_once(); self.hub.scan_once()
        self.assertEqual(events(self.hub, "choice_resolved")[-1]["by"], "terminal")
        self.assertEqual(self.hub.sessions["main"]["state"], "waiting")
        self.assertNotIn("working", [e["state"] for e in events(self.hub, "state")])

    def test_a_turn_still_turns_it_to_working(self):
        self.t.screens[tgt("main")] = screen("claude_idle_prompt")
        self.hub.scan_once(); self.hub.scan_once()
        sec = self.hub.reg["main"]["secret"]
        self.hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "working", "text": None})
        self.assertEqual(self.hub.sessions["main"]["state"], "working")


if __name__ == "__main__":
    unittest.main()
