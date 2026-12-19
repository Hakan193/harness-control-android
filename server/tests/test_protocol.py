import unittest

from hcchannel.protocol import ProtocolError, parse


def bad(kind, msg):
    try:
        parse(msg, kind)
    except ProtocolError as e:
        return e.code
    return None


class ProtocolTests(unittest.TestCase):
    def test_message_ok_and_unknown_fields_dropped(self):
        m = parse({"v": 1, "type": "message", "session": "main", "text": "Grüße ä\nzeile 2", "x": 1}, "app")
        self.assertEqual(m, {"type": "message", "session": "main", "text": "Grüße ä\nzeile 2", "id": None, "dev": None})

    def test_version_and_type(self):
        self.assertEqual(bad("app", {"v": 2, "type": "ping"}), "unsupported_version")
        self.assertEqual(bad("app", {"type": "nope"}), "unknown_type")
        self.assertEqual(bad("app", []), "bad_message")
        self.assertEqual(bad("app", {"type": "reply", "session": "a", "text": "x"}), "unknown_type")  # agent type on app channel

    def test_text_limits_and_session_name(self):
        self.assertEqual(bad("app", {"type": "message", "text": ""}), "bad_field")
        self.assertEqual(bad("app", {"type": "message", "text": "x" * 20001}), "bad_field")
        self.assertEqual(bad("app", {"type": "message", "text": "x", "session": "a b;rm"}), "bad_field")

    def test_choose_needs_selection_or_custom(self):
        self.assertEqual(bad("app", {"type": "choose", "card": "c1"}), "missing_field")
        self.assertEqual(parse({"type": "choose", "card": "c1", "custom": "own"}, "app")["custom"], "own")
        self.assertEqual(bad("app", {"type": "choose", "card": "c1", "selected": [1]}), "bad_field")

    def test_key_whitelist(self):
        self.assertEqual(parse({"type": "key", "session": "s", "keys": ["Down", "Enter", "y"]}, "app")["keys"],
                         ["Down", "Enter", "y"])
        self.assertEqual(bad("app", {"type": "key", "session": "s", "keys": ["C-d"]}), "bad_field")
        self.assertEqual(bad("app", {"type": "key", "session": "s", "keys": ["Enter; rm -rf /"]}), "bad_field")
        self.assertEqual(bad("app", {"type": "key", "session": "s", "keys": []}), "bad_field")

    def test_attach_is_gone_and_enroll_is_restricted(self):
        # a tmux target can no longer be named by a client: only hc-run enrolls, with name, own socket and secret
        self.assertEqual(bad("app", {"type": "attach", "session": "s", "tool": "claude", "tmux": "%3"}), "unknown_type")
        ok = {"type": "enroll", "session": "work", "tool": "claude", "sock": "hc", "secret": "s" * 32}
        self.assertEqual(parse(ok, "enroll")["sock"], "hc")
        parse({**ok, "sock": "hc-test-12"}, "enroll")
        for k, v in (("sock", "default"), ("sock", "hc;x"), ("sock", "/tmp/x"), ("session", "a:b"), ("session", "a.b"),
                     ("session", "x" * 57), ("secret", "short"), ("secret", "a b" * 8), ("tool", "Claude X")):
            self.assertEqual(bad("enroll", {**ok, k: v}), "bad_field", (k, v))
        self.assertEqual(bad("app", ok), "unknown_type")  # not reachable as an app command

    def test_agent_and_hook_need_the_registration_secret(self):
        self.assertEqual(bad("agent", {"type": "reply", "session": "s", "text": "x"}), "missing_field")
        self.assertEqual(bad("hook", {"type": "hook", "tool": "codex", "event": "done"}), "missing_field")
        self.assertEqual(bad("hook", {"type": "hook", "tool": "codex", "event": "done", "reg": "x y" * 8}), "bad_field")
        self.assertEqual(parse({"type": "hook", "tool": "codex", "event": "done", "tmux": "%3", "reg": "r" * 20},
                               "hook")["reg"], "r" * 20)
        self.assertNotIn("tmux", parse({"type": "hook", "tool": "codex", "event": "done", "tmux": "%3", "reg": "r" * 20},
                                       "hook"))  # a client-supplied tmux target is dropped

    def test_trailing_newline_does_not_slip_past_the_patterns(self):
        ok = {"type": "enroll", "session": "work", "tool": "claude", "sock": "hc", "secret": "s" * 24}
        for k, v in (("session", "work\n"), ("sock", "hc\n"), ("secret", "s" * 24 + "\n"), ("tool", "claude\n")):
            self.assertEqual(bad("enroll", {**ok, k: v}), "bad_field", k)
        self.assertEqual(bad("app", {"type": "message", "text": "x", "session": "work\n"}), "bad_field")
        self.assertEqual(bad("app", {"type": "message", "text": "x", "id": "m1\n"}), "bad_field")
        self.assertEqual(bad("app", {"type": "choose", "card": "c1\n", "selected": ["1"]}), "bad_field")
        self.assertEqual(bad("agent", {"type": "permission_request", "session": "s", "request_id": "abcde\n",
                                       "tool_name": "Bash", "reg": "r" * 20}), "bad_field")
        self.assertEqual(bad("hook", {"type": "hook", "tool": "codex", "event": "done", "reg": "r" * 20 + "\n"}), "bad_field")

    def test_key_is_marked_as_coming_from_the_terminal_view_or_not(self):
        base = {"type": "key", "session": "s", "keys": ["Enter"]}
        self.assertFalse(parse(base, "app")["terminal_view"])
        self.assertTrue(parse({**base, "terminal_view": True}, "app")["terminal_view"])
        for v in ("true", 1, "yes", None):
            self.assertFalse(parse({**base, "terminal_view": v}, "app")["terminal_view"], v)

    def test_ask_options_get_ids(self):
        m = parse({"type": "ask", "session": "s", "question": "q?", "reg": "r" * 20,
                   "options": ["A", {"label": "B", "hint": "h"}]}, "agent")
        self.assertEqual([o["id"] for o in m["options"]], ["1", "2"])
        self.assertEqual(bad("agent", {"type": "ask", "session": "s", "question": "q", "options": []}), "bad_field")

    def test_permission_request_id_alphabet(self):
        ok = {"type": "permission_request", "session": "s", "request_id": "abcde", "tool_name": "Bash", "reg": "r" * 20}
        parse(ok, "agent")
        self.assertEqual(bad("agent", {**ok, "request_id": "abcle"}), "bad_field")  # no 'l'
        self.assertEqual(bad("agent", {**ok, "request_id": "abcd"}), "bad_field")

    def test_hook_events_incl_ready_and_approval(self):
        for ev in ("working", "waiting", "done", "ready", "approval", "idle"):
            parse({"type": "hook", "tool": "claude", "event": ev, "reg": "r" * 20}, "hook")
        self.assertEqual(bad("hook", {"type": "hook", "tool": "claude", "event": "sleeping", "reg": "r" * 20}), "bad_field")

    def test_hook_events(self):
        parse({"type": "hook", "tool": "codex", "event": "done", "reg": "r" * 20}, "hook")
        self.assertEqual(bad("hook", {"type": "hook", "tool": "codex", "event": "boom"}), "bad_field")
        self.assertEqual(bad("hook", {"type": "hook", "tool": "Codex X", "event": "done"}), "bad_field")


if __name__ == "__main__":
    unittest.main()
