"""Paket B, Punkt 10: Erststart-Dialoge als reine Anzeige-Karte.

The screens fx/fs_* are SYNTHETIC re-creations (from memory of the dialogs), not recorded
from a real run: Claude Code 2.1.346 "Loading development channels" and "Autocompact now defaults to 400k tokens" are real dialog titles, the option texts are not. The card never sends a key: it only says what waits in the terminal.
"""
import unittest

from hcchannel import menus
from tests.helpers import FakeTmux, enroll, screen, tgt
from tests.test_daemon import events, make_hub

CLAUDE = menus.load_profile("claude")
CODEX = menus.load_profile("codex")


class FirstStartDetect(unittest.TestCase):
    def test_numbered_dialogs_become_display_cards(self):
        for name, prof, title in (("fs_claude_dev_channels", CLAUDE, "WARNING: Loading development channels"),
                                  ("fs_claude_code_mode", CLAUDE, "Turn on Code Mode?"),
                                  ("fs_codex_trust", CODEX, "Do you trust the contents of this directory?")):
            m = menus.detect_first_start(screen(name), prof)
            with self.subTest(name):
                self.assertIsNotNone(m)
                self.assertEqual(m.kind, "first_start")
                self.assertIn(title.split("?")[0][:20], m.title + " ".join(m.context))
                self.assertGreaterEqual(len(m.options), 1)

    def test_dialog_without_options_shows_its_footer(self):
        m = menus.detect_first_start(screen("fs_claude_autocompact"), CLAUDE)
        self.assertEqual((m.kind, m.title), ("first_start", "Autocompact now defaults to 400k tokens"))
        self.assertEqual([o.label for o in m.options], ["Press Enter to continue"])

    def test_cards_flag_does_not_matter_for_display_only(self):
        self.assertIs(CODEX.get("cards"), False)
        self.assertIsNotNone(menus.detect_first_start(screen("fs_codex_trust"), CODEX))

    def test_codex_hooks_review_notice(self):
        m = menus.detect_first_start(screen("fs_codex_hooks_review"), CODEX)
        self.assertIsNone(m)   # no footer, an idle input line: a notice in the header is not a dialog that waits

    def test_words_in_the_answer_of_the_model_are_no_card(self):
        for name in ("fs_claude_talks_about_it", "fs_claude_old_dialog_scrollback", "claude_idle_prompt", "plain_output",
                     "claude_permission_bash"):
            self.assertIsNone(menus.detect_first_start(screen(name), CLAUDE), name)

    def test_a_heading_without_a_footer_on_the_last_line_is_no_dialog(self):
        """The notice words in the middle of plain output, last line is anything else: not waiting for a key."""
        text = "\n Autocompact now defaults to 400k tokens\n\n Long conversations are compacted automatically.\n You can change this with /config.\n"
        self.assertIsNone(menus.detect_first_start(text, CLAUDE))
        self.assertIsNotNone(menus.detect_first_start(text + "\n Press Enter to continue\n", CLAUDE))

    def test_an_input_box_below_the_words_means_the_prompt_is_idle(self):
        box = "\u256d" + "\u2500" * 40 + "\u256e\n\u2502 >" + " " * 37 + "\u2502\n\u2570" + "\u2500" * 40 + "\u256f\n"
        text = "\n Autocompact now defaults to 400k tokens\n\n" + box + " Press Enter to continue\n"
        self.assertIsNone(menus.detect_first_start(text, CLAUDE))
        self.assertIsNotNone(menus.detect_first_start("\n Autocompact now defaults to 400k tokens\n\n Press Enter to continue\n", CLAUDE))

    def test_other_tools_without_patterns_show_nothing(self):
        self.assertIsNone(menus.detect_first_start(screen("fs_claude_dev_channels"), menus.load_profile("aider")))

    def test_the_card_has_no_keys_for_the_menu_machinery(self):
        m = menus.detect_first_start(screen("fs_claude_dev_channels"), CLAUDE)
        self.assertEqual(m.mode, "arrows")
        self.assertEqual(m.to_card()["options"][0]["role"], "")


class FirstStartDaemon(unittest.TestCase):
    def hub(self, tool, name):
        t = FakeTmux({tgt("main"): screen(name)})
        hub, _ = make_hub(t, notify=False)
        enroll(hub, "main", tool)
        return hub, t

    def scans(self, hub, n=2):
        for _ in range(n):   # a card needs two equal scans
            hub.scan_once()

    def test_claude_dialog_opens_a_card_that_cannot_be_answered(self):
        hub, t = self.hub("claude", "fs_claude_dev_channels")
        self.scans(hub)
        card = events(hub, "choice")[-1]
        self.assertEqual((card["source"], card["kind"], card["actionable"]), ("terminal", "first_start", False))
        from hcchannel.protocol import ProtocolError
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "choose", "card": card["card"], "selected": ["1"]})
        self.assertEqual(e.exception.code, "terminal_only")
        self.assertEqual(t.sent, [])   # not one key

    def test_codex_dialog_too_and_card_closes_when_dialog_goes(self):
        hub, t = self.hub("codex", "fs_codex_trust")
        self.scans(hub)
        self.assertEqual(events(hub, "choice")[-1]["kind"], "first_start")
        t.screens[tgt("main")] = screen("fs_codex_idle")
        self.scans(hub)
        self.assertEqual(events(hub, "choice_resolved")[-1]["by"], "terminal")
        self.assertEqual(t.sent, [])

    def test_text_is_not_pasted_into_a_first_start_dialog(self):
        hub, t = self.hub("claude", "fs_claude_dev_channels")
        sec = hub.reg["main"]["secret"]
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "done"})
        from hcchannel.protocol import ProtocolError
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "text": "hi"})
        self.assertEqual(e.exception.code, "busy")
        self.assertEqual((t.pasted, t.sent), ([], []))


if __name__ == "__main__":
    unittest.main()


class ProfileTests(unittest.TestCase):
    def test_every_profile_file_is_valid_and_named_after_its_file(self):
        import json
        import os
        d = os.path.join(os.path.dirname(menus.__file__), "profiles")
        names = sorted(f[:-5] for f in os.listdir(d))
        self.assertEqual(names, ["aider", "amp", "claude", "codex", "crush", "default", "gemini", "goose", "opencode", "qwen"])
        for n in names:
            prof = json.load(open(os.path.join(d, n + ".json"), encoding="utf-8"))
            self.assertEqual(prof["name"], n)
            self.assertTrue(prof["abort_keys"], n)
            self.assertIs(prof.get("cards", True) if n != "claude" else prof["cards"], n == "claude" or False, n)   # cards only with recorded screens

    def test_hooks_tools_wait_for_the_hook_state(self):
        for n in ("claude", "codex", "gemini", "qwen"):
            prof = menus.load_profile(n)
            self.assertTrue(prof.get("hook_ready") or n == "claude", n)
        for n in ("aider", "opencode", "goose", "amp", "crush", "default"):
            self.assertFalse(menus.load_profile(n).get("hook_ready"), n)

    def test_gemini_text_waits_for_its_hooks_too(self):
        from hcchannel.protocol import ProtocolError
        t = FakeTmux({tgt("g"): screen("fs_codex_idle")})
        hub, _ = make_hub(t, notify=False)
        sec = enroll(hub, "g", "gemini")
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "text": "hi"})
        self.assertEqual(e.exception.code, "no_hook_state")
        self.assertIn("hc-hook install gemini", e.exception.detail)
        hub.hook({"type": "hook", "tool": "gemini", "reg": sec, "event": "done"})
        self.assertEqual(hub.app({"type": "message", "text": "hi"})["route"], "tmux")
