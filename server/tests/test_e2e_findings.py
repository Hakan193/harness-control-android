"""Findings of the end-to-end run with the real Claude Code v2.1.333: the settings files, the end of a session,
readable approval cards, the file_refused event for the app, and the journal."""
import json
import os
import queue
import shutil
import tempfile
import unittest

from hcchannel import hook, protocol
from hcchannel.protocol import ProtocolError
from tests.helpers import FakeTmux, enroll, tgt
from tests.test_daemon import events, make_hub
from tests.test_files import Base, code

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def hook_names(path):
    with open(path) as f:
        return json.load(f)["hooks"]


class SettingsTests(unittest.TestCase):
    def test_no_settings_file_names_the_interrupt_event_v2_1_333_does_not_know(self):
        """Claude Code v2.1.333: 'Unknown hook event "Interrupt" was ignored' and a Continue dialog (Interrupt: v2.1.335+)."""
        for p in (os.path.join(HERE, "examples", "claude-settings.json"),
                  "/home/user/hc-bots/first-bot/.claude/settings.json"):
            if os.path.exists(p):
                self.assertNotIn("Interrupt", hook_names(p), p)

    def test_the_example_ends_the_session_with_session_end(self):
        h = hook_names(os.path.join(HERE, "examples", "claude-settings.json"))
        self.assertIn("SessionEnd", h)
        self.assertEqual(h["SessionEnd"][0]["hooks"][0]["command"], "hc-hook claude")
        self.assertLessEqual(h["SessionEnd"][0]["hooks"][0].get("timeout", 1), 2)       # the event has a 1.5 s budget

    def test_the_installed_bot_folder_ends_sessions_too(self):
        p = "/home/user/hc-bots/first-bot/.claude/settings.json"
        if os.path.exists(p):
            self.assertIn("SessionEnd", hook_names(p))

    def test_hooks_still_map_an_interrupt_for_claude_code_335_and_later(self):
        self.assertEqual(hook.map_payload("claude", {"hook_event_name": "Interrupt"}), ("ready", None))


class SessionEndMappingTests(unittest.TestCase):
    def test_session_end_is_ended_except_for_clear_and_resume(self):
        for reason in ("prompt_input_exit", "other", "logout", None):
            p = {"hook_event_name": "SessionEnd"}
            if reason:
                p["reason"] = reason
            self.assertEqual(hook.map_payload("claude", p), ("ended", None), reason)
        for reason in ("clear", "resume"):          # the session goes on in the same process
            self.assertIsNone(hook.map_payload("claude", {"hook_event_name": "SessionEnd", "reason": reason}), reason)

    def test_the_protocol_accepts_the_ended_hook_event(self):
        m = protocol.parse({"type": "hook", "tool": "claude", "event": "ended", "reg": "r" * 20}, "hook")
        self.assertEqual(m["event"], "ended")


class SessionEndTests(unittest.TestCase):
    def setUp(self):
        self.hub, _ = make_hub()
        self.sec = enroll(self.hub, "main")
        self.hub.stream_opened("main", queue.Queue())

    def hk(self, ev, **kw):
        return self.hub.hook({"type": "hook", "tool": "claude", "reg": self.sec, "event": ev, **kw})

    def test_a_session_end_hook_reports_ended_and_closes_open_cards(self):
        self.hub.agent({"type": "permission_request", "session": "main", "reg": self.sec, "request_id": "abcde",
                        "tool_name": "Bash", "description": "d", "input_preview": "{}"})
        card = events(self.hub, "choice")[-1]["card"]
        self.hk("ended")
        self.assertEqual(events(self.hub, "state")[-1]["state"], "ended")
        self.assertEqual(self.hub.snapshot()["sessions"][0]["state"], "ended")
        self.assertEqual(self.hub.cards[card]["status"], "resolved")
        self.assertEqual(events(self.hub, "choice_resolved")[-1]["by"], "timeout")

    def test_texts_to_an_ended_session_are_refused_and_a_new_prompt_revives_it(self):
        self.hk("ended")
        with self.assertRaises(ProtocolError) as e:
            self.hub.app({"type": "message", "session": "main", "text": "hallo"})
        self.assertEqual(e.exception.code, "session_ended")
        self.hk("working")
        self.assertEqual(self.hub.sessions["main"]["state"], "working")

    def test_enrolling_again_starts_from_idle(self):
        self.hk("ended")
        enroll(self.hub, "main")
        self.assertEqual(self.hub.sessions["main"]["state"], "idle")

    def test_the_vanished_tmux_session_is_reported_as_ended(self):
        t = FakeTmux()
        hub, _ = make_hub(t)
        enroll(hub, "gone")
        hub.stream_opened("gone", queue.Queue())
        hub.scan_once()
        self.assertNotEqual(hub.sessions["gone"]["state"], "ended")
        t.missing.add(tgt("gone"))
        t.missing.add("=hc-gone")
        hub.scan_once()
        self.assertEqual(hub.sessions["gone"]["state"], "ended")
        self.assertEqual(events(hub, "state")[-1], {**events(hub, "state")[-1], "session": "gone", "state": "ended"})

    def test_a_failing_capture_alone_is_not_the_end(self):
        class Flaky(FakeTmux):
            def __call__(self, args, input=None, timeout=5):
                if "capture-pane" in args:
                    return 1, ""
                return super().__call__(args, input, timeout)
        hub, _ = make_hub(Flaky())
        enroll(hub, "alive")
        hub.scan_once()
        self.assertNotEqual(hub.sessions["alive"]["state"], "ended")


class StopWithoutInterruptHookTests(unittest.TestCase):
    """Claude Code before v2.1.335 has no Interrupt hook and Stop does not run after Esc: the app's stop must not leave the
    text path on `busy` for good."""

    def test_the_stop_of_the_app_makes_a_working_claude_ready_again_but_the_screen_lock_stays(self):
        from tests.helpers import screen
        t = FakeTmux({tgt("main"): screen("claude_idle_prompt")})
        hub, _ = make_hub(t)
        sec = enroll(hub, "main")
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "working"})
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "session": "main", "text": "a"})
        self.assertEqual(e.exception.code, "busy")
        hub.app({"type": "stop", "session": "main"})
        self.assertEqual(hub.input_state["main"], "ready")
        t.screens[tgt("main")] = screen("claude_limit")        # a dialog is up: the second lock still says busy
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "session": "main", "text": "b"})
        self.assertEqual(e.exception.code, "busy")
        t.screens[tgt("main")] = screen("claude_idle_prompt")
        self.assertEqual(hub.app({"type": "message", "session": "main", "text": "c"})["route"], "tmux")

    def test_the_stop_does_not_touch_an_open_approval(self):
        hub, _ = make_hub()
        sec = enroll(hub, "main")
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "approval"})
        hub.app({"type": "stop", "session": "main"})
        self.assertEqual(hub.input_state["main"], "approval")


class ApprovalCardTests(unittest.TestCase):
    def setUp(self):
        self.hub, _ = make_hub()
        self.sec = enroll(self.hub, "main")
        self.hub.stream_opened("main", queue.Queue())

    def ask(self, tool, preview, desc="", rid="abcde"):
        self.hub.agent({"type": "permission_request", "session": "main", "reg": self.sec, "request_id": rid,
                        "tool_name": tool, "description": desc, "input_preview": preview})
        return events(self.hub, "choice")[-1]

    def test_german_labels_and_unchanged_ids(self):
        ev = self.ask("Bash", json.dumps({"command": "echo hi"}))
        self.assertEqual([(o["id"], o["label"], o["role"]) for o in ev["options"]],
                         [("allow", "Erlauben", "allow"), ("deny", "Ablehnen", "deny")])
        self.assertEqual(ev["title"], "Allow Bash?")

    def test_bash_shows_the_command_and_the_description_not_json(self):
        ev = self.ask("Bash", json.dumps({"command": "echo freigabe-test", "description": "Say it"}), "Say it")
        self.assertEqual(ev["context"], ["Befehl ausführen: echo freigabe-test", "Say it"])
        self.assertNotIn("{", json.dumps(ev["context"]))

    def test_other_tools_show_the_name_and_a_short_content(self):
        cases = ((("Edit", {"file_path": "/work/a.txt", "old_string": "x", "new_string": "y"}), "Edit: /work/a.txt"),
                 (("Read", {"file_path": "/work/b.txt"}), "Read: /work/b.txt"),
                 (("WebFetch", {"url": "https://example.com/x", "prompt": "p"}), "WebFetch: https://example.com/x"),
                 (("Grep", {"pattern": "foo", "path": "/w"}), "Grep: foo"),
                 (("mcp__x__do", {"a": 1}), "mcp__x__do"))
        for i, ((tool, args), want) in enumerate(cases):
            ev = self.ask(tool, json.dumps(args), "", rid="abcd" + "efghj"[i])
            self.assertEqual(ev["context"], [want], tool)

    def test_a_cut_off_or_odd_preview_is_still_readable_and_short(self):
        ev = self.ask("Bash", '{"command": "echo ' + "x" * 300 + '", "descr', "", rid="bcdef")
        self.assertTrue(ev["context"][0].startswith("Befehl ausführen: echo xxx"))
        self.assertLessEqual(len(ev["context"][0]), 260)
        self.assertNotIn("{", ev["context"][0])
        ev = self.ask("Foo", "not json at all", "", rid="cdefg")
        self.assertEqual(ev["context"], ["Foo: not json at all"])
        ev = self.ask("Foo", "", "", rid="defgh")
        self.assertEqual(ev["context"], ["Foo"])
        ev = self.ask("Foo", '{"zzz": "abc", "yy', "", rid="efghj")          # cut off and nothing readable in it: the name only
        self.assertEqual(ev["context"], ["Foo"])

    def test_answering_still_sends_allow_or_deny(self):
        q = self.hub.agents["main"]
        ev = self.ask("Bash", json.dumps({"command": "ls"}))
        self.hub.app({"type": "choose", "card": ev["card"], "selected": ["allow"]})
        self.assertEqual(q.get(timeout=1)["behavior"], "allow")


class FileRefusedEventTests(Base):
    def reply(self, p):
        return self.hub.agent({"type": "reply", "session": "main", "reg": self.sec, "text": "x", "files": [p]})

    def test_a_refused_file_reaches_the_app_as_a_reason_code_without_paths(self):
        cases = ((self.put(".env", b"X=1"), "file_refused", "secret_name"),
                 (self.put("k.txt", b"ghp_" + b"a1B2" * 9), "file_refused", "secret_content"),
                 ("/etc/passwd", "file_refused", "outside_workdir"),
                 (os.path.join(self.work, "nope.txt"), "file_refused", "not_found"),
                 (self.put("empty.txt", b""), "file_refused", "empty"))
        for p, c, reason in cases:
            n = len(events(self.hub, "file_refused"))
            self.assertEqual(code(self.reply, p), c)
            ev = events(self.hub, "file_refused")[-1]
            self.assertEqual(len(events(self.hub, "file_refused")), n + 1)
            self.assertEqual((ev["session"], ev["code"], ev["reason"]), ("main", c, reason), p)
            self.assertEqual(set(ev) - {"v", "seq", "ts", "type", "session", "code", "reason"}, set())
            self.assertNotIn(os.path.basename(p), json.dumps(ev))

    def test_a_refused_working_folder_and_a_full_outbox_are_reported_too(self):
        wd = os.path.join(self.tmp, "home", ".aws")
        os.makedirs(wd)
        self.hub.workdir["main"] = wd
        self.assertEqual(code(self.reply, self.put("config", b"x", base=wd)), "workdir_refused")
        self.assertEqual(events(self.hub, "file_refused")[-1]["code"], "workdir_refused")
        self.assertEqual(events(self.hub, "file_refused")[-1]["reason"], "workdir_secret_folder")
        self.hub.workdir["main"] = self.work
        self.hub.cfg["files"]["quota_bytes"] = 100
        self.assertEqual(code(self.reply, self.put("big.txt", b"x" * 200)), "quota")
        self.assertEqual(events(self.hub, "file_refused")[-1]["code"], "quota")

    def test_no_event_for_a_file_that_goes(self):
        self.reply(self.put("ok.txt", b"fine"))
        self.assertEqual(events(self.hub, "file_refused"), [])


class JournalTests(Base):
    def setUp(self):
        super().setUp()
        self.lines = []
        self.hub.logger = self.lines.append

    def text(self):
        return "\n".join(self.lines)

    def test_enroll_and_the_shim_connection_are_logged(self):
        enroll(self.hub, "second")
        q = queue.Queue()
        self.hub.stream_opened("second", q)
        self.hub.stream_closed("second", q)
        t = self.text()
        for want in ("enroll session=second tool=claude", "shim_connected session=second", "shim_closed session=second"):
            self.assertIn(want, t)

    def test_approvals_are_logged_without_content(self):
        self.hub.agent({"type": "permission_request", "session": "main", "reg": self.sec, "request_id": "abcde",
                        "tool_name": "Bash", "description": "sekret-beschreibung",
                        "input_preview": json.dumps({"command": "curl -H 'Authorization: hunter2'"})})
        card = events(self.hub, "choice")[-1]["card"]
        self.hub.app({"type": "choose", "card": card, "selected": ["allow"]})
        t = self.text()
        self.assertIn("card_opened session=main source=permission", t)
        self.assertIn("card_resolved session=main by=app selected=allow", t)
        for secret in ("hunter2", "sekret", "curl", "Authorization"):
            self.assertNotIn(secret, t)

    def test_refusals_are_logged_as_codes_without_paths_or_content(self):
        p = self.put("geheim-name.txt", b"TOPSECRET-INHALT ghp_" + b"a1B2" * 9)
        self.assertEqual(code(self.hub.agent, {"type": "reply", "session": "main", "reg": self.sec, "text": "x", "files": [p]}),
                         "file_refused")
        t = self.text()
        self.assertIn("file_refused session=main code=file_refused reason=secret_content", t)
        for secret in ("geheim-name", "TOPSECRET", "ghp_", self.tmp):
            self.assertNotIn(secret, t)

    def test_the_session_end_is_logged(self):
        self.hub.hook({"type": "hook", "tool": "claude", "reg": self.sec, "event": "ended"})
        self.assertIn("session_ended session=main", self.text())

    def test_log_values_cannot_forge_lines(self):
        self.hub.log("x", session="a\nfake_event=1 \x1b[31m")
        self.assertEqual(len(self.lines), 1)
        self.assertNotIn("\n", self.lines[0])
        self.assertNotIn("\x1b", self.lines[0])
        self.hub.log("y", session="a" * 500)
        self.assertLess(len(self.lines[1]), 100)


if __name__ == "__main__":
    unittest.main()
