"""hc 0.9.2 package C (service side): what the agent does right now (W1), the outcome of a turn (W2), the open-card count, the status bug
(an open card must not cover "working"), and the answer of a card with ticks AND own text (nothing may get lost)."""
import json
import os
import queue
import tempfile
import threading
import time
import unittest

from hcchannel import claudehook, config, daemon, hook, protocol
from hcchannel.notify import Notifier
from tests.helpers import FakeTmux, enroll
from tests.test_daemon import events, make_hub
from tests.test_mcp import Shim

PRE = "PreToolUse"


def pre(name, tin):
    return {"hook_event_name": PRE, "tool_name": name, "tool_input": tin}


def hk(hub, sec, event, **kw):
    return hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": event, **kw})


class ToolLineTests(unittest.TestCase):
    """map_payload / tool_target: which words about a tool call may leave the machine (name and a harmless target, never contents)."""

    def test_pre_tool_use_maps_to_the_tool_event(self):
        self.assertEqual(hook.map_payload("claude", pre("Read", {"file_path": "/home/x/proj/src/app.py"})), ("tool", "app.py"))

    def test_targets(self):
        t = hook.tool_target
        self.assertEqual(t("Edit", {"file_path": "/a/b/c.kt"}), "c.kt")
        self.assertEqual(t("Bash", {"command": "npm test", "description": "Run the tests"}), "Run the tests")
        self.assertEqual(t("Bash", {"command": "/usr/bin/curl -H 'Authorization: Bearer abc123' https://x"}), "curl")   # only the program, never the arguments
        self.assertEqual(t("WebFetch", {"url": "https://docs.example.org/a/b?token=zzz"}), "docs.example.org")
        self.assertEqual(t("Glob", {"pattern": "**/*.kt"}), "**/*.kt")
        self.assertEqual(t("mcp__x__y", {"a": 1}), "")
        self.assertEqual(t("Task", {"description": "Review the diff"}), "Review the diff")
        self.assertEqual(t("Read", "not a dict"), "")

    def test_target_is_one_short_line_without_control_characters(self):
        d = hook.tool_target("Bash", {"description": "a\x1b[31m\nb" + "x" * 300})
        self.assertNotRegex(d, r"[\x00-\x1f\x7f]")
        self.assertLessEqual(len(d), hook.TARGET_MAX)

    def test_main_sends_tool_name_and_target_only(self):
        posted = []
        orig = hook.client.post
        hook.client.post = lambda path, msg, timeout=3: posted.append(msg) or {"ok": True}
        origw = hook.client.whoami
        hook.client.whoami = lambda: ("s", "sec-s-0123456789abcdef")
        try:
            import io
            import sys
            old = sys.stdin
            sys.stdin = io.StringIO(json.dumps(pre("Bash", {"command": "rm -rf /secret/dir", "description": "Clean up"})))
            sys.stdin.isatty = lambda: False
            try:
                hook.main(["claude"])
            finally:
                sys.stdin = old
        finally:
            hook.client.post, hook.client.whoami = orig, origw
        m = posted[0]
        self.assertEqual((m["event"], m["tool_name"], m["text"]), ("tool", "Bash", "Clean up"))
        self.assertNotIn("rm -rf", json.dumps(m))

    def test_outcome_of_a_turn(self):
        self.assertEqual(hook.outcome_of("claude", {"hook_event_name": "StopFailure"}), "failed")
        self.assertEqual(hook.outcome_of("claude", {"hook_event_name": "Interrupt"}), "aborted")
        self.assertIsNone(hook.outcome_of("claude", {"hook_event_name": "Stop"}))
        self.assertEqual(hook.map_payload("claude", {"hook_event_name": "StopFailure"}), ("ready", None))   # old daemons still understand it


class ToolEventTests(unittest.TestCase):
    def setUp(self):
        self.hub, _ = make_hub(notify=False)
        self.sec = enroll(self.hub, "s")

    def test_tool_event_goes_to_the_app_but_not_into_the_replay_buffer(self):
        hk(self.hub, self.sec, "working")
        q = self.hub.subscribe()
        q.get_nowait()
        hk(self.hub, self.sec, "tool", tool_name="Bash", text="Run the tests")
        ev = q.get_nowait()
        self.assertEqual((ev["type"], ev["session"], ev["tool"], ev["target"]), ("tool", "s", "Bash", "Run the tests"))
        self.assertEqual(events(self.hub, "tool"), [])   # a long turn would push the cards and messages out of the 500 events a reconnect replays

    def test_tool_event_makes_a_reply_that_came_midway_working_again(self):
        """The bug of 22:56: reply() sets "waiting", the agent goes on working, nothing set it back."""
        hk(self.hub, self.sec, "working")
        self.hub.agent({"type": "reply", "session": "s", "text": "ich fange an", "reg": self.sec})
        self.assertEqual(self.hub.sessions["s"]["state"], "waiting")
        hk(self.hub, self.sec, "tool", tool_name="Edit", text="a.py")
        self.assertEqual(self.hub.sessions["s"]["state"], "working")
        self.assertEqual(events(self.hub, "state")[-1]["state"], "working")

    def test_a_late_tool_event_after_the_turn_ended_changes_nothing(self):
        hk(self.hub, self.sec, "working")
        hk(self.hub, self.sec, "done", text="fertig")
        n = len(self.hub.ring)
        r = hk(self.hub, self.sec, "tool", tool_name="Read", text="a.py")
        self.assertEqual(self.hub.sessions["s"]["state"], "done")
        self.assertEqual(len(self.hub.ring), n)
        self.assertTrue(r["ok"])

    def test_tool_event_does_not_cover_an_open_approval(self):
        hk(self.hub, self.sec, "working")
        self.hub.stream_opened("s", queue.Queue())
        self.hub.agent({"type": "permission_request", "session": "s", "request_id": "abcde", "tool_name": "Bash",
                        "description": "d", "input_preview": "{}", "reg": self.sec})
        self.assertEqual(self.hub.sessions["s"]["state"], "waiting")
        r = hk(self.hub, self.sec, "tool", tool_name="Bash", text="x")   # a parallel call: the card is still open
        self.assertEqual(self.hub.sessions["s"]["state"], "waiting")
        self.assertEqual(r.get("ignored"), "approval open")

    def test_tool_event_after_a_keyboard_approval_means_the_next_call_runs(self):
        """Order in Claude Code: PreToolUse, (6 s) Notification permission_prompt, answer at the keyboard, next PreToolUse."""
        hk(self.hub, self.sec, "working")
        hk(self.hub, self.sec, "approval")
        self.assertEqual(self.hub.sessions["s"]["state"], "waiting")
        hk(self.hub, self.sec, "tool", tool_name="Bash", text="x")
        self.assertEqual(self.hub.sessions["s"]["state"], "working")

    def test_tool_event_of_an_ended_session_is_ignored(self):
        hk(self.hub, self.sec, "ended")
        hk(self.hub, self.sec, "tool", tool_name="Read", text="a")
        self.assertEqual(self.hub.sessions["s"]["state"], "ended")

    def test_tool_event_fields_are_validated(self):
        with self.assertRaises(protocol.ProtocolError):
            hk(self.hub, self.sec, "tool", tool_name="x" * 300, text="a")
        with self.assertRaises(protocol.ProtocolError):
            hk(self.hub, self.sec, "tool", text="a")   # no tool name

    def test_no_notification_for_a_tool_event(self):
        hub, sent = make_hub()
        sec = enroll(hub, "s")
        hk(hub, sec, "working")
        hk(hub, sec, "tool", tool_name="Bash", text="x")
        self.assertEqual(len(sent), 0)


class OutcomeTests(unittest.TestCase):
    def setUp(self):
        self.hub, _ = make_hub(notify=False)
        self.sec = enroll(self.hub, "s")
        hk(self.hub, self.sec, "working")

    def test_failed_and_aborted_turn_carry_their_outcome(self):
        hk(self.hub, self.sec, "ready", outcome="failed")
        ev = events(self.hub, "state")[-1]
        self.assertEqual((ev["state"], ev.get("outcome")), ("waiting", "failed"))
        hk(self.hub, self.sec, "working")
        hk(self.hub, self.sec, "ready", outcome="aborted")
        self.assertEqual(events(self.hub, "state")[-1].get("outcome"), "aborted")

    def test_a_plain_ready_has_no_outcome_and_a_bad_outcome_is_refused(self):
        hk(self.hub, self.sec, "ready")
        self.assertNotIn("outcome", events(self.hub, "state")[-1])
        with self.assertRaises(protocol.ProtocolError):
            hk(self.hub, self.sec, "ready", outcome="exploded")

    def test_stop_from_the_app_is_an_aborted_turn(self):
        self.hub.tmux.envs["=hc-s"] = {"HC_SECRET": self.sec}
        self.hub.sessions["s"]["tmux"] = "hc-s"
        self.hub.app({"type": "stop", "session": "s"})
        ev = events(self.hub, "state")[-1]
        self.assertEqual((ev["state"], ev.get("outcome")), ("waiting", "aborted"))


class OpenCardTests(unittest.TestCase):
    """ an open, unanswered card kept the session on "waiting for you" although the agent worked on."""

    def setUp(self):
        self.hub, _ = make_hub(notify=False)
        self.sec = enroll(self.hub, "s")
        self.hub.agent({"type": "register", "session": "s", "tool": "claude", "reg": self.sec})
        self.hub.stream_opened("s", queue.Queue())

    def ask(self):
        self.hub.agent({"type": "ask", "session": "s", "question": "q?", "options": ["A", "B"], "reg": self.sec})
        return events(self.hub, "choice")[-1]["card"]

    def test_ask_during_a_turn_keeps_working_and_counts_the_card(self):
        hk(self.hub, self.sec, "working")
        self.ask()
        self.assertEqual(self.hub.sessions["s"]["state"], "working")
        ev = events(self.hub, "state")[-1]
        self.assertEqual((ev["state"], ev["cards"]), ("working", 1))
        self.assertEqual(self.hub.sessions["s"]["cards"], 1)
        self.assertEqual(self.hub.snapshot()["sessions"][0]["cards"], 1)

    def test_answering_counts_down(self):
        hk(self.hub, self.sec, "working")
        card = self.ask()
        self.hub.app({"type": "choose", "card": card, "selected": ["1"]})
        self.assertEqual(self.hub.sessions["s"]["cards"], 0)
        self.assertEqual(events(self.hub, "state")[-1]["cards"], 0)

    def test_an_unchanged_count_publishes_nothing(self):
        """Mutation probe: without the guard every call sent another state event (noise on the stream, the app redraws for nothing)."""
        hk(self.hub, self.sec, "working")
        self.ask()
        n = len(events(self.hub, "state"))
        self.hub._sync_cards("s")
        self.hub._sync_cards("s")
        self.assertEqual(len(events(self.hub, "state")), n)

    def test_a_card_that_timed_out_or_was_closed_is_not_counted(self):
        hk(self.hub, self.sec, "working")
        self.ask()
        self.hub.stream_closed("s", self.hub.agents["s"])
        self.assertEqual(self.hub.sessions["s"]["cards"], 0)

    def test_a_blocking_approval_still_waits(self):
        """A relay approval stops the agent for real: "waiting" is true there."""
        hk(self.hub, self.sec, "working")
        self.hub.agent({"type": "permission_request", "session": "s", "request_id": "abcde", "tool_name": "Bash",
                        "description": "d", "input_preview": "{}", "reg": self.sec})
        self.assertEqual(self.hub.sessions["s"]["state"], "waiting")
        self.assertEqual(self.hub.sessions["s"]["cards"], 1)

    def test_without_hooks_an_ask_still_means_waiting(self):
        """No hook state at all (a tool without hooks): nothing else would ever say "the turn is over", so the old rule stays."""
        self.hub.input_state.pop("s", None)
        self.ask()
        self.assertEqual(self.hub.sessions["s"]["state"], "waiting")


class CardAnswerTests(unittest.TestCase):
    """ ticks AND own text: only the text arrived. Cause on this side: daemon._choose_channel / claudehook.decide
    used `custom or labels`, so the ticks were dropped whenever there was text."""

    def setUp(self):
        self.hub, _ = make_hub(notify=False)
        self.sec = enroll(self.hub, "s")
        self.q = queue.Queue()
        self.hub.stream_opened("s", self.q)
        self.hub.agent({"type": "ask", "session": "s", "question": "Welche?", "options": ["W1", "W2", "W3"], "multi": True, "reg": self.sec})
        self.card = events(self.hub, "choice")[-1]["card"]

    def answer(self, **kw):
        self.hub.app({"type": "choose", "card": self.card, **kw})
        got = self.q.get_nowait()
        while got.get("type") != "answer":
            got = self.q.get_nowait()
        return got["text"]

    def test_ticks_and_text_arrive_together(self):
        self.assertEqual(self.answer(selected=["1", "3"], custom="Zusatz: ab Werk an"), "W1; W3 \u2014 Zusatz: ab Werk an")

    def test_ticks_only_as_before(self):
        self.assertEqual(self.answer(selected=["1", "2"]), "W1, W2")

    def test_the_combined_text_of_the_app_is_passed_on_unchanged(self):
        """App 0.9.2 sends "<Auswahl1>; <Auswahl2> \u2014 <Freitext>" in the answer field itself (selected empty)."""
        text = "W1; W2 \u2014 " + "Fast alles, aber ein- und ausschaltbar. " * 40 + "\nZweite Zeile; mit Semikolon"
        self.assertEqual(self.answer(custom=text), text)

    def test_the_combined_text_is_not_doubled_when_the_ticks_come_along(self):
        text = "W1; W3 \u2014 Zusatz"
        self.assertEqual(self.answer(selected=["1", "3"], custom=text), text)

    def test_long_text_up_to_the_limit_is_whole(self):
        text = "W1 \u2014 " + "x" * (protocol.MAX_TEXT - 5)
        self.assertEqual(len(self.answer(custom=text)), protocol.MAX_TEXT)

    def test_hook_answer_keeps_ticks_and_text(self):
        specs = [{"kind": "choice", "title": "Q?", "context": [], "options": [{"label": "A"}, {"label": "B"}], "multi": True, "allow_custom": True}]
        p = {"hook_event_name": "PermissionRequest", "tool_name": "AskUserQuestion", "tool_input": {"questions": [{"question": "Q?", "options": [{"label": "A"}, {"label": "B"}]}]}}
        d = claudehook.decide(p, specs, [(["1", "2"], "und mehr")])
        given = d["hookSpecificOutput"]["decision"]["updatedInput"]["answers"]["Q?"]
        self.assertEqual(given, "A,B \u2014 und mehr")
        d = claudehook.decide(p, [{**specs[0], "options": [{"label": "A"}, {"label": "B"}]}], [([], "nur Text")])
        self.assertEqual(d["hookSpecificOutput"]["decision"]["updatedInput"]["answers"]["Q?"], "nur Text")


class _LiveDaemon(unittest.TestCase):
    """A daemon on a real Unix socket with one enrolled session t1."""

    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.mkdtemp(prefix="hc-test-c092-")
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(cls.tmp, "s", "c.sock")
        cls.hub, cls.tcp, cls.unix, cls.stop, _ = daemon.serve(cfg, notifier=Notifier({}), token="x" * 40)
        cls.hub.tmux = FakeTmux()
        cls.secret = enroll(cls.hub, "t1")

    @classmethod
    def tearDownClass(cls):
        cls.stop.set()
        for s in (cls.tcp, cls.unix):
            s.stopping = True
            s.shutdown()
            s.server_close()


class AnswerThroughTheShim(_LiveDaemon):
    """The same, through the real hc-mcp process: the channel message (kind=answer) carries the text whole."""

    def test_multi_answer_with_own_text_is_one_channel_answer(self):
        s = Shim(self.unix.path, False, self.secret)
        self.addCleanup(s.close)
        s.rpc("initialize", {"protocolVersion": "2025-11-25", "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}})
        s.send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        end = time.time() + 5
        while self.hub.agents.get("t1") is None and time.time() < end:
            time.sleep(0.02)
        s.rpc("tools/call", {"name": "ask", "arguments": {"question": "Welche?", "options": ["W1", "W2", "W3"], "multi": True}})
        card = [e for e in self.hub.ring if e["type"] == "choice"][-1]["card"]
        self.hub.app({"type": "choose", "card": card, "selected": ["1", "2"], "custom": "Fast alles; aber schaltbar"})
        n = s.get()
        self.assertEqual((n["params"]["content"], n["params"]["meta"]["kind"], n["params"]["meta"]["card_id"]),
                         ("W1; W2 \u2014 Fast alles; aber schaltbar", "answer", card))


class RealHookProcess(_LiveDaemon):
    """hc-hook as Claude Code starts it (stdin JSON, env of hc-run) against a daemon on a real Unix socket."""

    def run_hook(self, payload):
        import subprocess
        import sys
        from tests.helpers import clean_env
        env = clean_env(HC_SOCKET=self.unix.path, HC_SESSION="t1", HC_SECRET=self.secret, PYTHONPATH=os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
        return subprocess.run([sys.executable, "-m", "hcchannel.hook", "claude"], input=json.dumps(payload), text=True, env=env, capture_output=True, timeout=10)

    def test_pre_tool_use_reaches_the_app_with_a_tool_line_and_no_arguments(self):
        self.run_hook({"hook_event_name": "UserPromptSubmit", "prompt": "x"})
        q = self.hub.subscribe()
        r = self.run_hook(pre("Bash", {"command": "curl -H 'Authorization: Bearer abc' https://x", "run_in_background": False}))
        self.assertEqual(r.returncode, 0, r.stderr)
        got = []
        while not q.empty():
            got.append(q.get_nowait())
        tool = [e for e in got if e["type"] == "tool"]
        self.assertEqual([(e["session"], e["tool"], e["target"]) for e in tool], [("t1", "Bash", "curl")])
        self.assertNotIn("abc", json.dumps(got))

    def test_stop_failure_reaches_the_app_as_a_failed_turn(self):
        self.run_hook({"hook_event_name": "UserPromptSubmit", "prompt": "x"})
        self.run_hook({"hook_event_name": "StopFailure", "error": "rate_limit"})
        ev = [e for e in self.hub.ring if e["type"] == "state" and e["session"] == "t1"][-1]
        self.assertEqual((ev["state"], ev.get("outcome")), ("waiting", "failed"))


if __name__ == "__main__":
    unittest.main()
