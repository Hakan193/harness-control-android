""" es E2E-Vorlaufs 0.9.0 (Antwort nach --continue, Shim ohne Channel-Schalter)."""
import os
import queue
import unittest
from unittest import mock

from hcchannel import mcp_shim
from hcchannel.protocol import ProtocolError
from tests.helpers import FakeTmux, enroll, screen, tgt
from tests.test_daemon import events, make_hub


def setup(channels=None):
    t = FakeTmux({tgt("s"): screen("claude_idle_prompt")})
    hub, _ = make_hub(t, notify=False)
    sec = enroll(hub, "s")
    msg = {"type": "register", "session": "s", "tool": "claude", "reg": sec, "cwd": "/x"}
    if channels is not None:
        msg["channels"] = channels
    hub.agent(msg)
    q = queue.Queue()
    hub.stream_opened("s", q)
    return hub, sec, q, t


def stop(hub, sec, text):
    hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "done", "text": text})


def assistant(hub):
    return [e["text"] for e in events(hub, "message") if e["role"] == "assistant"]


class AnswerAfterContinue(unittest.TestCase):
    """ Claude answered in the terminal only (no reply tool): the text of the Stop hook is the bubble."""

    def test_a_turn_from_the_app_without_reply_publishes_the_stop_text_once(self):
        hub, sec, q, _ = setup()
        self.assertEqual(hub.app({"type": "message", "text": "Codewort?"})["route"], "channel")
        stop(hub, sec, "Mango-0815")
        self.assertEqual(assistant(hub), ["Mango-0815"])
        hub.last_done.clear()
        stop(hub, sec, "Mango-0815")   # a second Stop of nobody's message: nothing again
        self.assertEqual(assistant(hub), ["Mango-0815"])

    def test_with_a_reply_in_the_turn_there_is_no_second_bubble(self):
        hub, sec, q, _ = setup()
        hub.app({"type": "message", "text": "Hallo"})
        hub.agent({"type": "reply", "session": "s", "text": "Hallo zurueck", "reg": sec})
        stop(hub, sec, "Hallo zurueck")
        self.assertEqual(assistant(hub), ["Hallo zurueck"])

    def test_a_question_card_counts_as_the_answer(self):
        hub, sec, q, _ = setup()
        hub.app({"type": "message", "text": "Hallo"})
        hub.agent({"type": "ask", "session": "s", "question": "A oder B?", "options": ["A", "B"], "reg": sec})
        stop(hub, sec, "Ich habe gefragt")
        self.assertEqual(assistant(hub), [])

    def test_a_turn_typed_at_the_keyboard_is_not_forwarded(self):
        hub, sec, q, _ = setup()
        stop(hub, sec, "Antwort auf Tastatur")
        self.assertEqual(assistant(hub), [])

    def test_the_next_message_starts_a_fresh_turn(self):
        hub, sec, q, _ = setup()
        hub.app({"type": "message", "text": "eins"})
        hub.agent({"type": "reply", "session": "s", "text": "r1", "reg": sec})
        stop(hub, sec, "r1")
        hub.last_done.clear()
        hub.app({"type": "message", "text": "zwei"})
        stop(hub, sec, "nur im Terminal")
        self.assertEqual(assistant(hub), ["r1", "nur im Terminal"])

    def test_the_instructions_ask_for_reply_in_a_continued_conversation(self):
        self.assertIn("continued", mcp_shim.INSTRUCTIONS)

    def test_the_shim_tells_claude_which_looks_the_app_shows(self):
        reply = next(t for t in mcp_shim.TOOLS if t["name"] == "reply")["description"]
        for where in (mcp_shim.INSTRUCTIONS, reply):
            for mark in ("**bold**", "*italic*", "~~strikethrough~~", "++underline++", "{rot}", "{gruen}", "{gelb}", "{blau}", "{gold}",
                         "code", "lists", "tables", "headings", "quotes", "links"):
                self.assertIn(mark, where)


class NoChannelSwitch(unittest.TestCase):
    """ the shim runs as an ordinary MCP server (Claude started without --dangerously-load-development-channels)."""

    def test_register_with_channels_false_means_no_channel_in_the_session_event(self):
        hub, sec, q, _ = setup(channels=False)
        self.assertIs(hub.sessions["s"]["channel"], False)
        self.assertIs(events(hub, "session")[-1]["channel"], False)

    def test_register_with_channels_true_or_without_the_field_keeps_the_channel(self):
        for ch in (True, None):
            hub, sec, q, _ = setup(channels=ch)
            self.assertIs(hub.sessions["s"]["channel"], True, ch)

    def test_a_late_register_corrects_an_open_stream(self):
        hub, sec, q, _ = setup()
        hub.agent({"type": "register", "session": "s", "tool": "claude", "reg": sec, "cwd": "/x", "channels": False})
        self.assertIs(hub.sessions["s"]["channel"], False)

    def test_the_text_goes_to_the_terminal_not_into_the_void(self):
        hub, sec, q, t = setup(channels=False)
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "start"})
        r = hub.app({"type": "message", "text": "Hallo Kanal"})
        self.assertEqual(r["route"], "tmux")
        self.assertEqual(t.pasted, [(tgt("s"), "Hallo Kanal")])
        self.assertTrue(q.empty())

    def test_no_terminal_either_is_an_error_and_not_a_silent_loss(self):
        hub, sec, q, t = setup(channels=False)
        hub.sessions["s"]["tmux"] = None
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "text": "Hallo"})
        self.assertEqual(e.exception.code, "no_route")
        self.assertTrue(q.empty())

    def test_a_new_enrollment_is_a_new_process_and_forgets_the_old_switch(self):
        hub, sec, q, t = setup(channels=False)
        enroll(hub, "s", secret=sec)
        hub.stream_opened("s", queue.Queue())
        self.assertIs(hub.sessions["s"]["channel"], True)

    def test_a_file_would_get_lost_too_so_it_is_refused(self):
        hub, sec, q, t = setup(channels=False)
        with self.assertRaises(ProtocolError) as e:
            hub.receive_file("s", "a.txt", 3, lambda n: b"abc", "")
        self.assertEqual(e.exception.code, "no_channel")
        hub, sec, q, t = setup(channels=True)
        self.assertTrue(hub.receive_file("s", "a.txt", 3, lambda n: b"abc", "")["id"])

    def test_the_shim_reports_the_switch_of_its_parent(self):
        for cmd, want in ((b"claude\0--dangerously-load-development-channels\0server:harness-control\0", True),
                          (b"node\0cli.js\0--channels\0plugin:x\0", True),
                          (b"claude\0--continue\0", False)):
            with mock.patch.object(mcp_shim, "_read_cmdline", return_value=cmd):
                self.assertIs(mcp_shim.channels_switch(), want, cmd)

    def test_the_register_of_the_shim_carries_the_answer(self):
        posts = []

        class Stop(Exception):
            pass

        def stop(_):
            raise Stop()
        conn = mock.Mock()
        conn.getresponse.return_value = []
        with mock.patch.dict(os.environ, {"HC_SESSION": "s", "HC_SECRET": "x" * 24}), \
                mock.patch.object(mcp_shim, "channels_switch", return_value=False), \
                mock.patch.object(mcp_shim.client, "UnixConn", return_value=conn), \
                mock.patch.object(mcp_shim.time, "sleep", stop):
            sh = mcp_shim.Shim(out=mock.Mock(), post=lambda path, body: posts.append(body) or {"ok": True})
            sh.ready.set()
            with self.assertRaises(Stop):
                sh.stream()
        self.assertEqual([p["channels"] for p in posts if p["type"] == "register"], [False])

    def test_the_environment_can_say_it_when_a_launcher_hides_the_switch(self):
        with mock.patch.object(mcp_shim, "_read_cmdline", return_value=b"claude\0"):
            for v, want in (("1", True), ("0", False)):
                with mock.patch.dict(os.environ, {"HC_CHANNELS": v}):
                    self.assertIs(mcp_shim.channels_switch(), want)

    def test_an_unreadable_parent_counts_as_with_channel(self):
        with mock.patch.object(mcp_shim, "_read_cmdline", return_value=None):
            self.assertIs(mcp_shim.channels_switch(), True)


# fs_*_2346: aufgenommen (Claude Code 2.1.346); fs_claude_bypass_warning und
# fs_claude_model_switch: NACHGEBAUT (nur Ueberschrift und Optionstexte sind belegt, der Rest ist geraten).
from hcchannel import menus  # noqa: E402

CLAUDE = menus.load_profile("claude")


class FirstStartCards(unittest.TestCase):
    CASES = (("fs_claude_trust_2346", "Quick safety check: Is this a project you created or one you trust?"),
             ("fs_claude_mcp_2346", "New MCP server found in this project: harness-control"),
             ("fs_claude_code_mode_2346", "Turn on Code Mode?"),
             ("fs_claude_bypass_warning", "WARNING: Claude Code running in Bypass Permissions mode"),
             ("fs_claude_model_switch", "Switch model?"))

    def test_each_dialog_is_a_card_with_the_question_as_title(self):
        for name, title in self.CASES:
            m = menus.detect_first_start(screen(name), CLAUDE)
            with self.subTest(name):
                self.assertIsNotNone(m)
                self.assertEqual((m.kind, m.title), ("first_start", title))

    def test_the_options_of_the_dialog_are_in_the_card(self):
        want = {"fs_claude_trust_2346": ("No, exit", "Yes, I trust this folder"),
                "fs_claude_mcp_2346": ("Use this MCP server", "Continue without using this MCP server"),
                "fs_claude_code_mode_2346": ("No, start without it", "Yes, turn on Code Mode"),
                "fs_claude_bypass_warning": ("No, exit", "Yes, I accept"),
                "fs_claude_model_switch": ("Yes, switch to Sonnet 5.5", "No, go back")}
        for name, opts in want.items():
            m = menus.detect_first_start(screen(name), CLAUDE)
            with self.subTest(name):
                for o in opts:
                    self.assertTrue(any(o in c for c in m.context), o)

    def test_moving_the_pointer_does_not_make_a_new_card(self):
        """The first card after a Down key got a new fingerprint: the old one closed, a new one opened at once (finding 2, P3)."""
        for name, _ in self.CASES:
            lines = screen(name).split("\n")
            p = next(n for n, l in enumerate(lines) if "❯" in l)
            q = p + 1 if lines[p + 1].strip() else p - 1
            lines[p] = lines[p].replace("❯", " ", 1)
            lines[q] = lines[q].replace(lines[q].lstrip(), "❯ " + lines[q].lstrip(), 1)
            moved = "\n".join(lines)
            with self.subTest(name):
                self.assertIn("❯", moved)
                self.assertEqual(menus.detect_first_start(screen(name), CLAUDE).fingerprint, menus.detect_first_start(moved, CLAUDE).fingerprint)

    def test_the_daemon_opens_one_card_and_it_stays_one_after_a_key(self):
        t = FakeTmux({tgt("s"): screen("fs_claude_code_mode_2346")})
        hub, _ = make_hub(t, notify=False)
        enroll(hub, "s")
        for _ in range(2):
            hub.scan_once()
        t.screens[tgt("s")] = screen("fs_claude_code_mode_2346").replace("❯ No, start", "  No, start").replace("  Yes, turn on", "❯ Yes, turn on")
        for _ in range(3):
            hub.scan_once()
        self.assertEqual(len(events(hub, "choice")), 1)
        self.assertEqual(events(hub, "choice_resolved"), [])
        self.assertEqual(t.sent, [])

    def test_no_text_is_pasted_into_these_dialogs(self):
        for name, _ in self.CASES:
            self.assertFalse(menus.screen_ready(screen(name), CLAUDE), name)

    def test_the_words_alone_are_no_dialog(self):
        for name, _ in self.CASES:
            body = "\n".join(screen(name).rstrip().split("\n")[:-1]) + "\n"
            self.assertIsNone(menus.detect_first_start(body, CLAUDE), name)


if __name__ == "__main__":
    unittest.main()
