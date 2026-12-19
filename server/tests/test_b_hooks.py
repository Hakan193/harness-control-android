"""Paket B: hook payloads of Codex (lifecycle hooks), Gemini, Qwen and the subagent events of Claude/Codex.

Sources of the stored payloads (nothing here was recorded from a real run):
  Codex   https://learn.chatgpt.com/docs/hooks (stdin fields per event, PermissionRequest output), read 15.12.2026
  Gemini  https://geminicli.com/docs/hooks/reference/ (SessionStart source, SessionEnd reason, AfterAgent prompt_response)
  Qwen    https://qwenlm.github.io/qwen-code-docs/en/users/features/hooks/ (events, common fields, agent_id)
  Claude  https://code.claude.com/docs/en/hooks (SubagentStart/SubagentStop: session_id, agent_id, agent_type)
"""
import io
import json
import unittest
from unittest import mock

from hcchannel import hook

COMMON = {"session_id": "s1", "transcript_path": None, "cwd": "/w", "model": "gpt-5", "permission_mode": "default"}


def codex(ev, **kw):
    return {**COMMON, "hook_event_name": ev, **kw}


MAPPING = [
    # Codex lifecycle hooks (stdin)
    ("codex", codex("UserPromptSubmit", turn_id="t1", prompt="hi"), ("working", None)),
    ("codex", codex("Stop", turn_id="t1", stop_hook_active=False, last_assistant_message="Fertig ä"), ("done", "Fertig ä")),
    ("codex", codex("Stop", turn_id="t1", stop_hook_active=True, last_assistant_message="x"), None),
    ("codex", codex("Stop", turn_id="t1", stop_hook_active=False, last_assistant_message=None), ("done", None)),
    ("codex", codex("Interrupt", turn_id="t1"), ("ready", None)),
    ("codex", codex("SessionEnd", reason="other"), ("ended", None)),
    ("codex", codex("SessionStart", source="startup"), ("start", None)),
    ("codex", codex("SessionStart", source="resume"), ("start", None)),
    ("codex", codex("SessionStart", source="clear"), ("start", None)),
    ("codex", codex("SessionStart", source="compact"), None),
    ("codex", codex("PostToolUse", turn_id="t1", tool_name="Bash", tool_use_id="u", tool_input={}, tool_response={}), ("working", None)),
    ("codex", codex("PreToolUse", turn_id="t1", tool_name="Bash", tool_use_id="u", tool_input={}), None),
    ("codex", codex("PermissionRequest", turn_id="t1", tool_name="Bash", tool_input={"command": "ls"}), None),   # blocking path, not a state event
    ("codex", codex("SubagentStart", turn_id="t1", agent_id="a1", agent_type="explorer"), ("subagent_start", None)),
    ("codex", codex("SubagentStop", turn_id="t1", agent_id="a1", agent_type="explorer", stop_hook_active=False,
                    last_assistant_message="x"), ("subagent_stop", None)),
    # the old notify path stays
    ("codex", {"type": "agent-turn-complete", "last-assistant-message": "Done!"}, ("done", "Done!")),
    # Claude Code: subagents and session start
    ("claude", {"hook_event_name": "SubagentStart", "session_id": "s", "agent_id": "a1", "agent_type": "Explore"}, ("subagent_start", None)),
    ("claude", {"hook_event_name": "SubagentStop", "session_id": "s", "agent_id": "a1", "agent_type": "Explore"}, ("subagent_stop", None)),
    ("claude", {"hook_event_name": "SessionStart", "source": "startup"}, ("start", None)),
    ("claude", {"hook_event_name": "SessionStart", "source": "resume"}, ("start", None)),
    ("claude", {"hook_event_name": "SessionStart", "source": "clear"}, ("start", None)),
    ("claude", {"hook_event_name": "SessionStart", "source": "compact"}, None),
    # Gemini CLI
    ("gemini", {"hook_event_name": "SessionStart", "source": "startup"}, ("start", None)),
    ("gemini", {"hook_event_name": "SessionEnd", "reason": "exit"}, ("ended", None)),
    ("gemini", {"hook_event_name": "SessionEnd", "reason": "logout"}, ("ended", None)),
    ("gemini", {"hook_event_name": "SessionEnd", "reason": "clear"}, None),
    # Qwen Code (same family as Claude Code hooks)
    ("qwen", {"hook_event_name": "UserPromptSubmit", "prompt": "x"}, ("working", None)),
    ("qwen", {"hook_event_name": "Stop", "last_assistant_message": "R"}, ("done", "R")),
    ("qwen", {"hook_event_name": "Stop"}, ("done", None)),
    ("qwen", {"hook_event_name": "SessionEnd", "reason": "other"}, ("ended", None)),
    ("qwen", {"hook_event_name": "SubagentStart", "agent_id": "q1"}, ("subagent_start", None)),
    ("qwen", {"hook_event_name": "PreToolUse", "tool_name": "x"}, None),
]


class MappingTests(unittest.TestCase):
    def test_mapping(self):
        for tool, payload, want in MAPPING:
            with self.subTest(tool=tool, p=payload.get("hook_event_name") or payload.get("type"), src=payload.get("source")):
                self.assertEqual(hook.map_payload(tool, payload), want)


class MainTests(unittest.TestCase):
    def run_main(self, argv, stdin="", reply=None, tty=False):
        sent = []

        def post(path, obj, timeout=5):
            sent.append((path, obj, timeout))
            return reply if reply is not None else {"ok": True}
        fake_in = io.StringIO(stdin)
        fake_in.isatty = lambda: tty
        with mock.patch.object(hook.client, "post", post), \
                mock.patch.object(hook.client, "whoami", lambda: ("sess", "secret-0123456789ab")), \
                mock.patch("sys.stdin", fake_in), mock.patch("sys.stdout", io.StringIO()) as out:
            rc = hook.main(argv)
        return rc, sent, out.getvalue()

    def test_codex_lifecycle_hook_comes_on_stdin(self):
        rc, sent, out = self.run_main(["codex"], json.dumps(codex("UserPromptSubmit", turn_id="t", prompt="p")))
        self.assertEqual((rc, out), (0, ""))
        self.assertEqual(sent[0][0], "/v1/hook")
        self.assertEqual((sent[0][1]["tool"], sent[0][1]["event"]), ("codex", "working"))

    def test_subagent_event_carries_the_agent_id(self):
        _, sent, _ = self.run_main(["codex"], json.dumps(codex("SubagentStart", agent_id="ag-7", agent_type="x")))
        self.assertEqual((sent[0][1]["event"], sent[0][1]["agent"]), ("subagent_start", "ag-7"))
        _, sent, _ = self.run_main(["claude"], json.dumps({"hook_event_name": "SubagentStop", "agent_id": "ag-7"}))
        self.assertEqual((sent[0][1]["event"], sent[0][1]["agent"]), ("subagent_stop", "ag-7"))

    def test_long_answer_is_not_cut_at_2000(self):
        text = "ä" * 9000
        _, sent, _ = self.run_main(["codex"], json.dumps(codex("Stop", stop_hook_active=False, last_assistant_message=text)))
        self.assertEqual(sent[0][1]["text"], text)
        _, sent, _ = self.run_main(["codex"], json.dumps(codex("Stop", stop_hook_active=False, last_assistant_message="x" * 30000)))
        self.assertEqual(len(sent[0][1]["text"]), 20000)

    def test_permission_request_waits_for_the_app_and_prints_the_decision(self):
        decision = {"hookSpecificOutput": {"hookEventName": "PermissionRequest", "decision": {"behavior": "allow"}}}
        p = codex("PermissionRequest", turn_id="t", tool_name="Bash", tool_input={"command": "ls", "description": None})
        rc, sent, out = self.run_main(["codex"], json.dumps(p), reply={"ok": True, "decision": decision})
        self.assertEqual(rc, 0)
        self.assertEqual(json.loads(out), decision)
        path, obj, timeout = sent[0]
        self.assertEqual(path, "/v1/hook/permission")
        self.assertEqual((obj["tool"], obj["reg"], obj["payload"]["tool_name"]), ("codex", "secret-0123456789ab", "Bash"))
        self.assertGreater(timeout, 100)   # it blocks for the user's answer

    def test_permission_request_without_decision_prints_nothing(self):
        p = codex("PermissionRequest", turn_id="t", tool_name="Bash", tool_input={"command": "ls"})
        allow = {"hookSpecificOutput": {"hookEventName": "PermissionRequest", "decision": {"behavior": "allow"}}}
        for reply in ({"ok": True, "decision": None}, {"ok": False, "error": "unknown_session"},
                      {"ok": False, "error": "tool_mismatch", "decision": allow}, {"ok": True, "decision": "allow"}, {"ok": True, "decision": {}}):
            rc, _, out = self.run_main(["codex"], json.dumps(p), reply=reply)
            self.assertEqual((rc, out), (0, ""), reply)   # Codex then asks in the terminal as usual

    def test_permission_request_outside_hc_run_prints_nothing(self):
        p = codex("PermissionRequest", tool_name="Bash", tool_input={})
        with mock.patch.object(hook.client, "whoami", lambda: (None, None)), mock.patch.object(hook.client, "post") as post, \
                mock.patch("sys.stdin", io.StringIO(json.dumps(p))), mock.patch("sys.stdout", io.StringIO()) as out, \
                mock.patch("sys.stderr", io.StringIO()):
            self.assertEqual(hook.main(["codex"]), 0)
        self.assertEqual(out.getvalue(), "")
        post.assert_not_called()

    def test_permission_request_with_dead_daemon_never_fails_codex(self):
        p = codex("PermissionRequest", tool_name="Bash", tool_input={})
        with mock.patch.object(hook.client, "post", side_effect=OSError("down")), \
                mock.patch.object(hook.client, "whoami", lambda: ("s", "secret-0123456789ab")), \
                mock.patch("sys.stdin", io.StringIO(json.dumps(p))), mock.patch("sys.stdout", io.StringIO()) as out, \
                mock.patch("sys.stderr", io.StringIO()):
            self.assertEqual(hook.main(["codex"]), 0)
        self.assertEqual(out.getvalue(), "")

    def test_gemini_still_prints_an_empty_object(self):
        _, _, out = self.run_main(["gemini"], json.dumps({"hook_event_name": "SessionEnd", "reason": "exit"}))
        self.assertEqual(out.strip(), "{}")


if __name__ == "__main__":
    unittest.main()
