import json
import os
import unittest

from hcchannel import menus
from tests.helpers import HERE, FakeTmux, detect, menu_keys, on, screen, select

CASES = json.load(open(os.path.join(HERE, "fixtures", "cases.json"), encoding="utf-8"))


def det(name, profile="claude"):
    return detect(screen(name), on(profile))


class DetectTests(unittest.TestCase):
    def test_saved_screens(self):
        for c in CASES["cases"]:
            with self.subTest(c["file"]):
                m = det(c["file"], c["profile"])
                self.assertIsNotNone(m, "menu not detected")
                self.assertEqual(m.kind, c["kind"])
                self.assertEqual(m.pointer, c["pointer"])
                self.assertEqual(m.multi, c["multi"])
                self.assertEqual(m.mode, c.get("mode", "arrows"))
                labels = [o.label for o in m.options]
                if "labels" in c:
                    self.assertEqual(labels, c["labels"])
                for got, want in zip(labels, c.get("labels_prefix", [])):
                    self.assertTrue(got.startswith(want), (got, want))
                if "title" in c:
                    self.assertEqual(m.title, c["title"])
                if "roles" in c:
                    self.assertEqual([o.role for o in m.options], c["roles"])
                if "checked" in c:
                    self.assertEqual([o.checked for o in m.options], c["checked"])
                if "custom_option" in c:
                    self.assertEqual(m.custom_option, c["custom_option"])
                if "context_has" in c:
                    self.assertTrue(any(c["context_has"] in x for x in m.context), m.context)

    def test_probe_screens_real_menus_have_structure_fake_ones_get_no_card(self):
        """Probe screens of the security review: model output that looks like a menu, above an idle prompt etc."""
        claude, default, aider = (on(x) for x in ("claude", "default", "aider"))
        idle, bare = screen("fake_menu_idle"), screen("fake_menu_bare")
        self.assertIsNone(detect(idle, claude))                              # idle prompt below
        self.assertIsNone(detect(idle, default))
        self.assertIsNone(detect(screen("fake_multi_idle"), claude))         # multi-select fake
        self.assertIsNone(detect(screen("fake_multi_idle"), default))
        # a bare fake menu is indistinguishable from the real bare permission menu: it is not hidden, it is guarded
        # when answering (snapshot, one key at a time) and on Claude the hooks are the main source for permissions
        self.assertIsNotNone(detect(bare, claude))
        self.assertIsNone(detect(screen("fake_yesno_idle"), aider))          # aider-style fake above idle prompt
        self.assertIsNone(detect(screen("fake_yesno_scrolled"), aider))      # not the last line any more
        self.assertIsNone(detect(screen("fake_yesno_letters"), default))     # (X)eliminate (Z)ap: letters from the screen
        # the real ones still work: boxed, footer, aider prompt on the last line
        for name, prof in (("claude_permission_bash", claude), ("claude_limit", claude), ("aider_yesno", aider),
                           ("multi_synthetic", claude)):
            self.assertIsNotNone(detect(screen(name), prof), name)
        # a real menu followed by the idle prompt is no menu any more
        self.assertIsNone(detect(screen("claude_limit") + "\n" + screen("claude_idle_prompt"), claude))

    def test_screen_menus_are_only_the_known_ones_by_their_exact_options(self):
        """The kind comes from the exact option lines (fixed lists from fixtures), never from words in the command, the
        description or the title. Locked in code: no profile data can open it."""
        for name, kind in (("claude_limit", "limit"), ("claude_limit_auto", "limit"), ("claude_model", "model"),
                           ("fx_model_effort", "model"), ("claude_login", "login")):
            m = menus.detect(screen(name), menus.load_profile("claude"))
            self.assertEqual(m.kind if m else None, kind, name)

    def test_spoofed_menus_get_no_card_whatever_the_profile_says(self):
        profiles = [menus.load_profile("claude"), {**menus.load_profile("claude"), "screen_kinds": None, "cards": True},
                    {**menus.load_profile("default"), "cards": True}, on("codex"), on("gemini"), on("aider")]
        spoofs = ("spoof_bash_limit_cmd", "spoof_bash_login_cmd", "spoof_bash_model_cmd",   # words in a Bash approval
                  "claude_permission_bash", "claude_permission_edit", "claude_plan_exit", "fx_plan_hint", "fx_ask_question",
                  "fx_old_edit", "fx_bare_perm_nofooter", "fx_bare_perm_footer", "fx_boxed_status", "claude_trust",
                  "multi_synthetic", "spoof_limit_plus_tool", "spoof_limit_plus_yes_line",
                  "ask_spoof", "ask_hidden", "ask_longdesc", "ask_spoof_nofooter", "ask_spoof_nooptions",         # AskUserQuestion that carries a fake limit menu in its text     # limit options + a tool-approval line on the screen
                  "spoof_limit_labels_yes", "spoof_limit_other_labels")    # one option swapped
        for prof in profiles:
            for name in spoofs:
                self.assertIsNone(menus.detect(screen(name), prof), (name, prof.get("name")))
        for words in ("hit your usage limit", "select model", "select login method", "wait for the limit to reset"):
            spoof = screen("claude_permission_bash").replace("Remove the build cache directory", words)
            self.assertIsNone(menus.detect(spoof, menus.load_profile("claude")), words)
        spoof = screen("claude_plan_exit").replace("Add the config loader", "wait for limit to reset")
        self.assertIsNone(menus.detect(spoof, menus.load_profile("claude")))
        spoof = screen("fx_ask_question").replace("Which library", "Which usage limit")
        self.assertIsNone(menus.detect(spoof, menus.load_profile("claude")))

    def test_cards_fail_closed_and_the_snapshot_cannot_be_blanked(self):
        claude = menus.load_profile("claude")
        for prof in ({k: v for k, v in claude.items() if k != "cards"}, {**claude, "cards": "yes"}, {**claude, "cards": None}):
            self.assertIsNone(menus.detect(screen("claude_limit"), prof), prof.get("cards"))   # only an explicit true opens
        m = menus.detect(screen("claude_limit"), {**claude, "volatile": "."})                  # volatile "." matches every line
        self.assertIn("Stop and wait for limit to reset", m.snapshot)
        self.assertNotEqual(m.snapshot, "")

    def test_profiles_without_recorded_screens_show_no_cards_by_default(self):
        for tool, fixture in (("codex", "codex_approval"), ("gemini", "gemini_tool"), ("aider", "aider_yesno"),
                              ("default", "fx_default_fake_draft"), ("default", "multi_synthetic")):
            self.assertIs(menus.load_profile(tool).get("cards"), False, tool)
            self.assertIsNone(menus.detect(screen(fixture), menus.load_profile(tool), unlocked=True), (tool, fixture))
        self.assertIsNotNone(detect(screen("codex_approval"), on("codex")))   # the machinery itself still works when enabled

    def test_fake_menu_over_the_composer_of_codex_gemini_default_is_not_a_menu(self):
        for fixture, tool in (("fx_codex_fake", "codex"), ("fx_codex_fake_draft", "codex"),
                              ("fx_gemini_fake_box", "gemini"), ("fx_default_fake_draft", "default")):
            self.assertIsNone(detect(screen(fixture), on(tool)), fixture)

    def test_a_draft_below_the_menu_stops_enter_even_for_enter_only(self):
        """probe_select: menu text in the output, the user's unsent draft in the input line below: Enter would send it."""
        prof = on("claude")
        menu = det("claude_permission_bash")                       # the card, made from the clean screen
        for tail in ("\n> git push --force   (unsent draft)", "\n▌ my draft", "\n❯ my draft"):
            t = FakeTmux({"p": screen("claude_permission_bash") + tail})
            r = select("p", menu, ["1"], prof, t, lambda s: None)
            self.assertEqual((r.ok, r.reason, t.sent), (False, "menu_changed", []), tail)

    def test_snapshot_is_checked_after_every_key_too(self):
        prof = on("claude")
        t = FakeTmux({"p": screen("fx_bare_perm_footer")})
        move = menu_keys(t, "p", screen("claude_idle_prompt"))

        def on_keys(tg, keys):          # the pointer moves as it should, but the text below changes
            move(tg, keys)
            t.screens["p"] = t.screens["p"].replace("ctrl+e to explain", "ctrl+e to explain · typed: x")
        t.on_keys = on_keys
        r = select("p", det("fx_bare_perm_footer"), ["2"], prof, t, lambda s: None)
        self.assertEqual((r.ok, r.reason, t.sent), (False, "menu_changed", [("p", ["Down"])]))

    def test_enter_needs_a_screen_byte_equal_to_the_cards_snapshot(self):
        prof = on("claude")
        menu = det("fx_bare_perm_footer")
        changed = screen("fx_bare_perm_footer").replace("ctrl+e to explain", "ctrl+e to explain · typed: rm -rf /")
        t = FakeTmux({"p": changed})
        r = select("p", menu, ["1"], prof, t, lambda s: None)
        self.assertEqual((r.ok, r.reason, t.sent), (False, "menu_changed", []))   # same fingerprint, other text below
        t = FakeTmux({"p": screen("fx_bare_perm_footer")})                          # identical: goes through
        self.assertEqual(select("p", menu, ["1"], prof, t, lambda s: None, timeout=0.05).reason, "menu_still_visible")
        self.assertEqual(t.sent, [("p", ["Enter"])])
        timer = screen("fx_bare_perm_footer") + "\n✻ Working… (12s · esc to interrupt)"  # volatile lines do not count
        t = FakeTmux({"p": timer})
        select("p", menu, ["1"], prof, t, lambda s: None, timeout=0.05)
        self.assertEqual(t.sent, [("p", ["Enter"])])

    def test_idle_is_fail_closed(self):
        """Text may be pasted only at an empty prompt with no dialog, menu or selection anywhere on the screen."""
        claude = menus.load_profile("claude")
        self.assertTrue(menus.is_idle(screen("claude_idle_prompt"), claude))
        self.assertTrue(menus.is_idle(screen("aider_after"), menus.load_profile("aider")))
        for name in ("kpd_dialog_shortcuts", "kpd_dialog_plain", "kpd_no_input_line", "kpd_old_dialog_scrollback",
                     "claude_permission_bash", "claude_limit", "claude_trust", "fx_ask_question", "plain_output"):
            self.assertFalse(menus.is_idle(screen(name), claude), name)
        half = screen("claude_idle_prompt").replace("│ >  ", "│ > x ")
        self.assertFalse(menus.is_idle(half, claude))
        self.assertTrue(menus.is_idle(screen("claude_idle_prompt") + "\n" * 20, claude))        # tall pane, blank rows below
        self.assertFalse(menus.is_idle(half + "\n" * 20, claude))
        for name in ("kpde_two_line_draft", "kpde_bashmode_draft"):
            self.assertFalse(menus.is_idle(screen(name), claude), name)
        # NOT caught by the screen and not meant to be: a dialog without numbers/keywords above an empty box looks idle.
        # That is why for Claude the hook state decides first (see test_daemon), the screen is only the second lock.
        self.assertTrue(menus.is_idle(screen("kpde_unnumbered_dialog"), claude))
        self.assertTrue(menus.is_idle(screen("kpde_idle_ok"), claude))
        # the profile's idle line must be the LAST line: another status line below the box is "not idle" (fail closed)
        # (the mode line "accept edits on" is itself a footer of Claude 2.1.348, so the unknown line goes below it)
        self.assertFalse(menus.is_idle(screen("kpde_idle_not_last") + "  Context left until auto-compact: 9%\n", claude))
        # an empty ">" somewhere in the last lines is not "the input line is empty": only the box line counts
        stray = "> \n" + screen("kpde_bashmode_draft")
        self.assertFalse(menus.is_idle(stray, claude))
        both = screen("claude_idle_prompt") + "\n> typed draft text\n? for shortcuts\n"       # an empty prompt above, a draft below
        self.assertFalse(menus.is_idle(both, claude))
        ask = screen("fx_ask_question") + "\n? for shortcuts\n"                    # a choice list above the closing line
        self.assertFalse(menus.is_idle(ask, claude))

    def test_negative_screens_are_not_menus(self):
        for c in CASES["negative"]:
            with self.subTest(c["file"]):
                self.assertIsNone(det(c["file"], c["profile"]))

    def test_pointer_alone_is_not_enough_without_a_sequence(self):
        self.assertIsNone(detect("❯ 2. only second\n   3. third\n", on("claude")))
        self.assertIsNone(detect("  1. one\n  2. two\n", on("claude")))  # no pointer

    def test_fingerprint_ignores_pointer_but_not_command(self):
        a = det("claude_permission_edit")
        b = detect(screen("claude_permission_edit").replace("❯ 2.", "  2.").replace("  1. Yes", "❯ 1. Yes"),
                         on("claude"))
        self.assertEqual(a.fingerprint, b.fingerprint)
        c = detect(screen("claude_permission_bash").replace("build-cache", "other-dir"), on("claude"))
        self.assertNotEqual(det("claude_permission_bash").fingerprint, c.fingerprint)

    def test_timer_line_does_not_change_fingerprint(self):
        base = screen("claude_limit")
        a = detect("✻ Working… (12s · esc to interrupt)\n" + base, on("claude"))
        b = detect("✻ Working… (13s · esc to interrupt)\n" + base, on("claude"))
        self.assertEqual(a.fingerprint, b.fingerprint)


class KeysTests(unittest.TestCase):
    def test_arrows(self):
        m = det("claude_permission_bash")
        self.assertEqual(menus.keys_for(m, ["3"]), ["Down", "Down", "Enter"])
        self.assertEqual(menus.keys_for(m, ["1"]), ["Enter"])
        m = det("claude_permission_edit")  # pointer on 2
        self.assertEqual(menus.keys_for(m, ["1"]), ["Up", "Enter"])
        self.assertEqual(menus.keys_for(m, ["3"]), ["Down", "Enter"])

    def test_multi(self):
        m = det("multi_synthetic")
        self.assertEqual(menus.keys_for(m, ["2", "3"]), ["Down", "Down", "Space", "Enter"])
        self.assertEqual(menus.keys_for(m, ["1"]), ["Space", "Down", "Space", "Enter"])

    def test_yesno(self):
        m = det("aider_yesno", "aider")
        self.assertEqual(menus.keys_for(m, ["n"]), ["n", "Enter"])
        self.assertEqual(menus.keys_for(m, ["a"]), ["a", "Enter"])


class SelectTests(unittest.TestCase):
    def setUp(self):
        self.prof = on("claude")
        self.sleep = lambda s: None

    def test_sends_keys_and_confirms_menu_gone(self):
        t = FakeTmux({"p": screen("claude_permission_bash")})
        t.on_keys = menu_keys(t, "p", screen("claude_idle_prompt"))
        menu = det("claude_permission_bash")
        r = select("p", menu, ["3"], self.prof, t, self.sleep)
        self.assertTrue(r.ok, r.reason)
        # one key at a time, the menu is looked at after each of them
        self.assertEqual(t.sent, [("p", ["Down"]), ("p", ["Down"]), ("p", ["Enter"])])

    def test_menu_still_visible_is_a_failure(self):
        t = FakeTmux({"p": screen("claude_permission_bash")})
        r = select("p", det("claude_permission_bash"), ["1"], self.prof, t, self.sleep, timeout=0.05)
        self.assertFalse(r.ok)
        self.assertEqual(r.reason, "menu_still_visible")

    def test_other_menu_afterwards_counts_as_gone(self):
        t = FakeTmux({"p": screen("claude_permission_bash")})
        t.on_keys = menu_keys(t, "p", screen("claude_limit"))
        self.assertTrue(select("p", det("claude_permission_bash"), ["1"], self.prof, t, self.sleep).ok)

    def test_changed_menu_sends_nothing(self):
        t = FakeTmux({"p": screen("claude_permission_bash")})
        stale = det("claude_limit")  # card was made for the limit menu
        r = select("p", stale, ["2"], self.prof, t, self.sleep)
        self.assertEqual((r.ok, r.reason), (False, "menu_changed"))
        self.assertEqual(t.sent, [])

    def test_menu_vanished_before_answer_sends_nothing(self):
        t = FakeTmux({"p": screen("claude_idle_prompt")})
        r = select("p", det("claude_limit"), ["1"], self.prof, t, self.sleep)
        self.assertEqual((r.ok, r.reason), (False, "menu_changed"))
        self.assertEqual(t.sent, [])

    def test_bad_choice_and_tmux_error(self):
        t = FakeTmux({"p": screen("claude_permission_bash")})
        self.assertEqual(select("p", det("claude_permission_bash"), ["9"], self.prof, t, self.sleep).reason, "bad_choice")
        self.assertEqual(select("p", det("claude_permission_bash"), ["1", "2"], self.prof, t, self.sleep).reason, "bad_choice")
        t.missing.add("p")
        self.assertTrue(select("p", det("claude_permission_bash"), ["1"], self.prof, t, self.sleep).reason.startswith("tmux_error"))
        self.assertEqual(t.sent, [])

    def test_menu_that_vanishes_after_the_first_key_gets_no_enter(self):
        """Fake menu over an idle prompt (probe_tmux): after Down the menu is gone -> never Enter into the input line."""
        t = FakeTmux({"p": screen("claude_permission_bash")})
        t.on_keys = lambda tg, keys: t.screens.update({"p": screen("claude_idle_prompt")})
        r = select("p", det("claude_permission_bash"), ["3"], self.prof, t, self.sleep)
        self.assertEqual((r.ok, r.reason), (False, "menu_changed"))
        self.assertEqual(t.sent, [("p", ["Down"])])

    def test_menu_that_does_not_react_to_the_first_key_gets_no_enter(self):
        t = FakeTmux({"p": screen("claude_permission_bash")})   # deaf: pointer never moves
        r = select("p", det("claude_permission_bash"), ["3"], self.prof, t, self.sleep)
        self.assertEqual((r.ok, r.reason), (False, "menu_changed"))
        self.assertNotIn(["Enter"], [k for _, k in t.sent])
        self.assertEqual(len(t.sent), 1)

    def test_multi_select_is_verified_step_by_step(self):
        t = FakeTmux({"p": screen("multi_synthetic")})
        seen = []

        def on_keys(tg, keys):
            seen.append(keys[0])
            lines = t.screens["p"].split("\n")
            if keys[0] == "Down":      # pointer 0 -> 1
                lines[2], lines[3] = lines[2].replace("❯", " "), lines[3].replace("  2.", "❯ 2.", 1)
            elif keys[0] == "Enter":
                lines = screen("claude_idle_prompt").split("\n")
            t.screens["p"] = "\n".join(lines)
        t.on_keys = on_keys
        r = select("p", det("multi_synthetic"), ["2", "3"], self.prof, t, self.sleep, timeout=0.05)
        # first Down arrives, then Down again is not reflected on screen: stop before Space/Enter
        self.assertFalse(r.ok)
        self.assertNotIn("Enter", seen)
        self.assertEqual(len(t.sent), 2)   # two single Down keys, the second one was not reflected -> stop

    def test_yesno_prompt_must_still_be_there_before_enter(self):
        prof = on("aider")
        t = FakeTmux({"p": screen("aider_yesno")})
        t.on_keys = lambda tg, keys: t.screens.update({"p": screen("claude_idle_prompt")})
        r = select("p", det("aider_yesno", "aider"), ["y"], prof, t, self.sleep)
        self.assertEqual((r.ok, r.reason), (False, "menu_changed"))
        self.assertEqual(t.sent, [("p", ["y"])])

    def test_send_text_pastes_unchanged_then_enter(self):
        t = FakeTmux()
        text = "Grüße ä ö ü ß\nzweite Zeile " + "x" * 120
        menus.send_text("p", text, "Enter", t, self.sleep)
        self.assertEqual(t.pasted, [("p", text)])
        self.assertEqual(t.sent, [("p", ["Enter"])])


if __name__ == "__main__":
    unittest.main()
