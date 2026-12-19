"""Claude Code dialogs that are not plain allow/deny come from a PermissionRequest hook of type http:
AskUserQuestion (answers) and ExitPlanMode (approve / keep planning). Payloads as in the official reference,
https://code.claude.com/docs/en/hooks (PermissionRequest, AskUserQuestion, ExitPlanMode)."""
import json
import threading
import time
import unittest

from hcchannel import claudehook, config, daemon
from hcchannel.notify import Notifier
from tests.helpers import FakeTmux, enroll
from tests.test_hardening import raw

TIN = {"questions": [{"question": "Which framework?", "header": "Framework", "multiSelect": False,
                      "options": [{"label": "React", "description": "Component library"},
                                  {"label": "Vue", "description": "Progressive framework"}]}]}
ASKQ = {"hook_event_name": "PermissionRequest", "tool_name": "AskUserQuestion", "tool_input": TIN, "session_id": "abc123",
        "cwd": "/home/dev/app", "permission_mode": "default"}
PIN = {"plan": "## Refactor auth\n1. Extract...", "planFilePath": "/Users/x/plans/refactor-auth.md"}
PLAN = {"hook_event_name": "PermissionRequest", "tool_name": "ExitPlanMode", "tool_input": PIN, "session_id": "abc123"}
BASH = {"hook_event_name": "PermissionRequest", "tool_name": "Bash", "session_id": "abc123",
        "tool_input": {"command": "rm -rf node_modules", "description": "Remove node_modules directory"},
        "permission_suggestions": [{"type": "addRules", "behavior": "allow", "destination": "localSettings",
                                    "rules": [{"toolName": "Bash", "ruleContent": "rm -rf node_modules"}]}]}


def perm(**decision):
    return {"hookSpecificOutput": {"hookEventName": "PermissionRequest", "decision": decision}}


class SpecTests(unittest.TestCase):
    def test_question_becomes_one_card_per_question(self):
        (sp,) = claudehook.build_ask(ASKQ)
        self.assertEqual((sp["kind"], sp["title"], sp["context"], sp["multi"], sp["allow_custom"]),
                         ("choice", "Which framework?", ["Framework"], False, True))
        self.assertEqual([(o["label"], o.get("hint")) for o in sp["options"]],
                         [("React", "Component library"), ("Vue", "Progressive framework")])
        two = {**ASKQ, "tool_input": {"questions": [TIN["questions"][0], {**TIN["questions"][0], "question": "Which db?"}]}}
        self.assertEqual([s["title"] for s in claudehook.build_ask(two)], ["Which framework?", "Which db?"])

    def test_plan_becomes_a_yes_no_card_with_the_plan_text(self):
        (sp,) = claudehook.build_ask(PLAN)
        self.assertEqual((sp["kind"], sp["title"]), ("plan", "Approve the plan?"))
        self.assertEqual([(o["label"], o["role"]) for o in sp["options"]], [("Yes, proceed", "allow"), ("No, keep planning", "deny")])
        self.assertIn("## Refactor auth", "\n".join(sp["context"]))

    def test_everything_else_is_not_ours(self):
        self.assertIsNone(claudehook.build_ask(BASH))                                   # the channel's permission relay
        self.assertIsNone(claudehook.build_ask({**ASKQ, "hook_event_name": "PreToolUse"}))
        self.assertIsNone(claudehook.build_ask({**ASKQ, "tool_name": "Bash"}))             # another tool carrying "questions"
        self.assertIsNone(claudehook.build_ask({**ASKQ, "tool_input": {"questions": []}}))
        self.assertIsNone(claudehook.build_ask({**ASKQ, "tool_input": {"questions": [{"question": "x", "options": []}]}}))
        self.assertIsNone(claudehook.build_ask({"hook_event_name": "Stop"}))
        self.assertIsNone(claudehook.build_ask("junk"))

    def test_decisions_in_the_documented_shape(self):
        (q,) = claudehook.build_ask(ASKQ)
        self.assertEqual(claudehook.decide(ASKQ, [q], [(["2"], None)]),
                         perm(behavior="allow", updatedInput={**TIN, "answers": {"Which framework?": "Vue"}}))
        self.assertEqual(claudehook.decide(ASKQ, [q], [([], "Svelte")])["hookSpecificOutput"]["decision"]["updatedInput"]["answers"],
                         {"Which framework?": "Svelte"})
        multi = {**ASKQ, "tool_input": {"questions": [{**TIN["questions"][0], "multiSelect": True}]}}
        (m,) = claudehook.build_ask(multi)
        self.assertTrue(m["multi"])
        self.assertEqual(claudehook.decide(multi, [m], [(["1", "2"], None)])["hookSpecificOutput"]["decision"]["updatedInput"]["answers"],
                         {"Which framework?": "React,Vue"})
        (pl,) = claudehook.build_ask(PLAN)
        self.assertEqual(claudehook.decide(PLAN, [pl], [(["1"], None)]), perm(behavior="allow", updatedInput=PIN))
        self.assertEqual(claudehook.decide(PLAN, [pl], [(["2"], None)])["hookSpecificOutput"]["decision"]["behavior"], "deny")
        self.assertEqual(claudehook.decide(PLAN, [pl], [([], "split step 2")]), perm(behavior="deny", message="split step 2"))


MALFORMED = [
    {"hook_event_name": "PermissionRequest", "tool_name": "AskUserQuestion", "tool_input": [1]},
    {"hook_event_name": "PermissionRequest", "tool_name": "ExitPlanMode", "tool_input": "x"},
    {"hook_event_name": "PermissionRequest", "tool_name": "AskUserQuestion", "tool_input": {"questions": ["a"]}},
    {"hook_event_name": "PermissionRequest", "tool_name": "AskUserQuestion", "tool_input": {"questions": [{"question": "q", "options": ["a"]}]}},
    {"hook_event_name": "PermissionRequest", "tool_name": "AskUserQuestion", "tool_input": {"questions": [{"question": "q", "options": [{"label": 5}]}]}},
    {"hook_event_name": "PermissionRequest", "tool_name": "AskUserQuestion", "tool_input": {"questions": [{"question": ["q"], "options": [{"label": "a"}]}]}},
    {"hook_event_name": "PermissionRequest", "tool_name": "AskUserQuestion", "tool_input": {"questions": {"question": "q"}}},
    {"hook_event_name": "PermissionRequest", "tool_name": ["AskUserQuestion"], "tool_input": {}},
    {"hook_event_name": "PermissionRequest", "tool_name": "AskUserQuestion"},
    {"hook_event_name": None}, [1, 2], "x", 5,
]


class RobustnessTests(unittest.TestCase):
    def test_strange_payload_forms_give_no_spec_and_no_exception(self):
        for p in MALFORMED:
            self.assertIsNone(claudehook.build_ask(p), p)

    def test_ambiguous_questions_are_left_to_the_terminal(self):
        q = TIN["questions"][0]
        same = {**ASKQ, "tool_input": {"questions": [q, q]}}                                   # equal question text
        self.assertIsNone(claudehook.build_ask(same))
        dupl = {**ASKQ, "tool_input": {"questions": [{**q, "options": [{"label": "A"}, {"label": "A"}]}]}}
        self.assertIsNone(claudehook.build_ask(dupl))                                           # equal labels
        comma = {**ASKQ, "tool_input": {"questions": [{**q, "multiSelect": True, "options": [{"label": "a, b"}, {"label": "c"}]}]}}
        self.assertIsNone(claudehook.build_ask(comma))                                          # answers are comma joined
        single = {**ASKQ, "tool_input": {"questions": [{**q, "options": [{"label": "a, b"}, {"label": "c"}]}]}}
        self.assertIsNotNone(claudehook.build_ask(single))                                      # fine without multiSelect

    def test_the_plan_is_sent_whole_or_marked_as_shortened(self):
        plan = "".join("line %d of the plan\n" % i for i in range(300))                         # 6 KB: several pieces
        (sp,) = claudehook.build_ask({**PLAN, "tool_input": {"plan": plan, "planFilePath": "/p/plan.md"}})
        self.assertEqual("".join(sp["context"][:-1]), plan)
        self.assertEqual(sp["context"][-1], "Plan file: /p/plan.md")
        self.assertTrue(all(len(c) <= 2000 for c in sp["context"]) and len(sp["context"]) <= 20)
        huge = "x" * 100000
        (sp,) = claudehook.build_ask({**PLAN, "tool_input": {"plan": huge, "planFilePath": "/p/plan.md"}})
        self.assertLessEqual(len(sp["context"]), 20)
        self.assertTrue(all(len(c) <= 2000 for c in sp["context"]))
        self.assertIn("shortened", sp["context"][-2])
        self.assertIn("of 100000", sp["context"][-2])


class HttpHookTests(unittest.TestCase):
    """The hook is `type: http` to the daemon's loopback port; the session is named by the secret in a header
    (X-HC-Secret: $HC_SECRET, allowedEnvVars), not by the app token."""

    @classmethod
    def setUpClass(cls):
        import os
        import shutil
        import tempfile
        cls.tmp = tempfile.mkdtemp(prefix="hc-test-chook-")
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(cls.tmp, "s", "c.sock")
        cfg["hook_wait"] = 3
        cls.hub, cls.tcp, cls.unix, cls.stop, _ = daemon.serve(cfg, notifier=Notifier({}), token="t" * 40)
        cls.hub.tmux = FakeTmux()
        cls.secret = enroll(cls.hub, "main")
        cls.port = cls.tcp.server_address[1]
        cls.rm = lambda: shutil.rmtree(cls.tmp, True)

    @classmethod
    def tearDownClass(cls):
        cls.stop.set()
        for s in (cls.tcp, cls.unix):
            s.stopping = True
            s.shutdown()
            s.server_close()
        cls.rm()

    def post(self, payload, secret=None, wait=8):
        body = json.dumps(payload).encode()
        head = "POST /v1/hook/claude HTTP/1.1\r\nHost: 127.0.0.1:%d\r\nContent-Type: application/json\r\n" % self.port
        if secret:
            head += "X-HC-Secret: %s\r\n" % secret
        r = raw(self.port, (head + "Content-Length: %d\r\nConnection: close\r\n\r\n" % len(body)).encode() + body, wait=wait)
        status = int(r.split(b" ", 2)[1])
        return status, json.loads(r.split(b"\r\n\r\n", 1)[1] or b"null")

    def answer_when_card_appears(self, **choose):
        n0 = len([e for e in self.hub.ring if e["type"] == "choice"])

        def go():
            end = time.time() + 5
            while time.time() < end and len([e for e in self.hub.ring if e["type"] == "choice"]) <= n0:
                time.sleep(0.01)
            card = [e for e in self.hub.ring if e["type"] == "choice"][-1]
            self.cards.append(card)
            self.hub.app({"type": "choose", "card": card["card"], **choose})
        self.cards = []
        th = threading.Thread(target=go)
        th.start()
        return th

    def test_question_is_answered_from_the_app(self):
        th = self.answer_when_card_appears(selected=["2"])
        status, out = self.post(ASKQ, self.secret)
        th.join(5)
        self.assertEqual((status, out), (200, perm(behavior="allow", updatedInput={**TIN, "answers": {"Which framework?": "Vue"}})))
        card = self.cards[0]
        self.assertEqual((card["source"], card["kind"], card["session"], card["title"]), ("hook", "choice", "main", "Which framework?"))

    def test_plan_denied_with_a_text_from_the_app(self):
        th = self.answer_when_card_appears(custom="first split step 2")
        status, out = self.post(PLAN, self.secret)
        th.join(5)
        self.assertEqual((status, out), (200, perm(behavior="deny", message="first split step 2")))

    def test_no_answer_in_time_is_no_decision_and_the_terminal_dialog_stays(self):
        status, out = self.post(ASKQ, self.secret)   # hook_wait is 3 s in this test
        self.assertEqual((status, out), (200, {}))
        self.assertEqual([e["by"] for e in self.hub.ring if e["type"] == "choice_resolved"][-1], "timeout")

    def test_strange_payloads_get_an_empty_answer_not_a_dropped_connection(self):
        n0 = len([e for e in self.hub.ring if e["type"] == "choice"])
        for p in MALFORMED[:-3]:
            self.assertEqual(self.post(p, self.secret), (200, {}), p)
        self.assertEqual(len([e for e in self.hub.ring if e["type"] == "choice"]), n0)

    def test_other_tools_are_left_alone_and_nothing_opens(self):
        n0 = len([e for e in self.hub.ring if e["type"] == "choice"])
        self.assertEqual(self.post(BASH, self.secret), (200, {}))
        self.assertEqual(len([e for e in self.hub.ring if e["type"] == "choice"]), n0)

    def test_wrong_or_missing_secret_is_refused_and_opens_nothing(self):
        n0 = len(self.hub.ring)
        for sec in (None, "z" * 24, "short"):
            status, out = self.post(ASKQ, sec)
            self.assertEqual((status, out["error"]), (400, "not_registered"), sec)
        self.assertEqual(len(self.hub.ring), n0)

    def test_app_token_alone_does_not_make_a_session(self):
        body = json.dumps(ASKQ).encode()
        r = raw(self.port, ("POST /v1/hook/claude HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: Bearer %s\r\n"
                            "Content-Length: %d\r\nConnection: close\r\n\r\n" % ("t" * 40, len(body))).encode() + body)
        self.assertTrue(r.startswith(b"HTTP/1.1 400"), r[:80])

    def test_browser_pages_cannot_post_here(self):
        body = json.dumps(ASKQ).encode()
        r = raw(self.port, ("POST /v1/hook/claude HTTP/1.1\r\nHost: 127.0.0.1\r\nOrigin: http://evil.example\r\nX-HC-Secret: %s\r\n"
                            "Content-Length: %d\r\nConnection: close\r\n\r\n" % (self.secret, len(body))).encode() + body)
        self.assertTrue(r.startswith(b"HTTP/1.1 403"), r[:80])


if __name__ == "__main__":
    unittest.main()
