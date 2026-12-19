import io
import json
import os
import unittest
from unittest import mock

from hcchannel import hook

PAYLOADS = [  # stored native payloads: tool, payload, expected (event, text)
    ("claude", {"hook_event_name": "Stop", "session_id": "a", "last_assistant_message": "Fertig."}, ("done", "Fertig.")),
    ("claude", {"hook_event_name": "UserPromptSubmit", "prompt": "x"}, ("working", None)),
    ("claude", {"hook_event_name": "Notification", "notification_type": "idle_prompt", "message": "m"}, ("idle", None)),
    ("claude", {"hook_event_name": "Stop", "stop_hook_active": True, "last_assistant_message": "x"}, None),   # soft: state stays
    ("claude", {"hook_event_name": "Stop", "stop_hook_active": False, "last_assistant_message": "x"}, ("done", "x")),
    ("claude", {"hook_event_name": "Interrupt", "source": "user", "reason": "stop", "via": "terminal"}, ("ready", None)),
    ("claude", {"hook_event_name": "StopFailure", "error": "rate_limit", "last_assistant_message": "x"}, ("ready", None)),
    ("claude", {"hook_event_name": "Notification", "notification_type": "permission_prompt", "message": "m"}, ("approval", None)),
    ("claude", {"hook_event_name": "Notification", "notification_type": "agent_needs_input"}, ("approval", None)),
    ("claude", {"hook_event_name": "Interrupt"}, ("ready", None)),
    ("claude", {"hook_event_name": "StopFailure"}, ("ready", None)),
    ("claude", {"hook_event_name": "Notification", "notification_type": "auth_success"}, None),
    ("claude", {"hook_event_name": "PostToolUse"}, None),   # PreToolUse is the tool line since 0.9.2 (tests/test_c092.py)
    ("codex", {"type": "agent-turn-complete", "thread-id": "t", "turn-id": "1", "cwd": "/w",
               "input-messages": ["hi"], "last-assistant-message": "Done!"}, ("done", "Done!")),
    ("codex", {"type": "something-else"}, None),
    ("gemini", {"hook_event_name": "AfterAgent", "prompt": "p", "prompt_response": "R", "stop_hook_active": False}, ("done", "R")),
    ("gemini", {"hook_event_name": "BeforeAgent"}, ("working", None)),
    ("gemini", {"hook_event_name": "Notification", "notification_type": "ToolPermission"}, ("waiting", None)),
    ("gemini", {"hook_event_name": "BeforeTool"}, None),
    ("aider", {}, ("done", None)),
]


class HookTests(unittest.TestCase):
    def test_mapping(self):
        for tool, payload, want in PAYLOADS:
            with self.subTest(tool=tool, p=payload):
                self.assertEqual(hook.map_payload(tool, payload), want)

    def run_main(self, argv, stdin=""):
        sent = []
        with mock.patch.object(hook.client, "post", lambda path, obj, timeout=5: sent.append((path, obj)) or {"ok": True}), \
                mock.patch.object(hook.client, "whoami", lambda: ("sess", "secret-0123456789ab")), \
                mock.patch("sys.stdin", io.StringIO(stdin)), mock.patch("sys.stdout", io.StringIO()) as out:
            rc = hook.main(argv)
        return rc, sent, out.getvalue()

    def test_codex_argv_json(self):
        rc, sent, _ = self.run_main(["codex", json.dumps({"type": "agent-turn-complete", "last-assistant-message": "ok"})])
        self.assertEqual(rc, 0)
        self.assertEqual(sent, [("/v1/hook", {"type": "hook", "tool": "codex", "event": "done", "session": "sess",
                                              "reg": "secret-0123456789ab", "text": "ok"})])

    def test_gemini_stdin_prints_json_object(self):
        rc, sent, out = self.run_main(["gemini"], json.dumps({"hook_event_name": "AfterAgent", "prompt_response": "x"}))
        self.assertEqual(out.strip(), "{}")
        self.assertEqual(sent[0][1]["event"], "done")

    def test_aider_without_payload(self):
        rc, sent, _ = self.run_main(["aider"])
        self.assertEqual(sent[0][1]["event"], "done")

    def test_daemon_down_never_fails_the_tool(self):
        with mock.patch.object(hook.client, "post", side_effect=ConnectionRefusedError("down")), \
                mock.patch.object(hook.client, "whoami", lambda: ("s", "secret-0123456789ab")), \
                mock.patch("sys.stdin", io.StringIO(json.dumps({"hook_event_name": "Stop"}))), \
                mock.patch("sys.stderr", io.StringIO()):
            self.assertEqual(hook.main(["claude"]), 0)

    def test_without_registration_secret_nothing_is_sent_even_inside_tmux(self):
        env = {k: v for k, v in os.environ.items() if k not in ("HC_SESSION", "HC_SECRET")}
        env.update(TMUX_PANE="%7", TMUX="/tmp/tmux-1000/default,1,0")  # what a foreign tmux session hands down
        calls = []
        with mock.patch.dict("os.environ", env, clear=True), \
                mock.patch.object(hook.client, "post", lambda *a, **k: calls.append(a)), \
                mock.patch("sys.stdin", io.StringIO(json.dumps({"hook_event_name": "Stop"}))), \
                mock.patch("sys.stderr", io.StringIO()) as err:
            rc = hook.main(["claude"])
        self.assertEqual((rc, calls), (0, []))
        self.assertIn("hc-run", err.getvalue())

    def test_garbage_stdin(self):
        rc, sent, _ = self.run_main(["claude"], "not json")
        self.assertEqual((rc, sent), (0, []))


if __name__ == "__main__":
    unittest.main()
