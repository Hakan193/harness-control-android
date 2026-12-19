"""Paket B: Subagenten-Zaehler, Codex (Freigabe-Hook, Text ueber tmux), request_secret.

Codex payloads follow https://learn.chatgpt.com/docs/hooks (read 15.12.2026), not a recorded run.
"""
import os
import queue
import tempfile
import threading
import time
import unittest

from hcchannel import protocol
from hcchannel.protocol import ProtocolError
from tests.helpers import FakeTmux, enroll, screen, tgt
from tests.test_daemon import events, make_hub


def hook(hub, sec, event, tool="claude", **kw):
    return hub.hook({"type": "hook", "tool": tool, "reg": sec, "event": event, **kw})


class SubagentTests(unittest.TestCase):
    def setUp(self):
        self.hub, _ = make_hub(notify=False)
        self.sec = enroll(self.hub, "s")

    def count(self):
        return self.hub.sessions["s"]["subagents"]

    def test_counts_running_agents_by_id(self):
        hook(self.hub, self.sec, "subagent_start", agent="a1")
        hook(self.hub, self.sec, "subagent_start", agent="a2")
        self.assertEqual(self.count(), 2)
        hook(self.hub, self.sec, "subagent_start", agent="a1")      # the same event twice: still two
        self.assertEqual(self.count(), 2)
        hook(self.hub, self.sec, "subagent_stop", agent="a1")
        hook(self.hub, self.sec, "subagent_stop", agent="a1")       # twice: not minus one
        self.assertEqual(self.count(), 1)
        hook(self.hub, self.sec, "subagent_stop", agent="never-seen")
        self.assertEqual(self.count(), 1)
        hook(self.hub, self.sec, "subagent_stop", agent="a2")
        self.assertEqual(self.count(), 0)

    def test_the_app_is_told_in_state_events_and_the_snapshot(self):
        hook(self.hub, self.sec, "subagent_start", agent="a1")
        self.assertEqual(events(self.hub, "state")[-1]["subagents"], 1)
        self.assertEqual(self.hub.snapshot()["sessions"][0]["subagents"], 1)
        hook(self.hub, self.sec, "working")
        self.assertEqual(events(self.hub, "state")[-1]["subagents"], 1)   # every state event carries the number
        hook(self.hub, self.sec, "subagent_stop", agent="a1")
        self.assertEqual(events(self.hub, "state")[-1]["subagents"], 0)

    def test_an_event_without_id_is_ignored(self):
        r = hook(self.hub, self.sec, "subagent_start")
        self.assertEqual(self.count(), 0)
        self.assertTrue(r["ok"])

    def test_session_end_start_and_new_enrollment_reset(self):
        for ev in ("ended", "start"):
            hook(self.hub, self.sec, "subagent_start", agent="a1")
            hook(self.hub, self.sec, ev)
            self.assertEqual(self.count(), 0, ev)
        hook(self.hub, self.sec, "subagent_start", agent="a1")
        enroll(self.hub, "s", secret="NEWSECRETNEWSECRETNEWSECRET0123")
        self.assertEqual(self.count(), 0)

    def test_stale_entries_expire(self):
        hook(self.hub, self.sec, "subagent_start", agent="a1")
        t = [time.time()]
        self.hub.now = lambda: t[0] + 7 * 3600
        hook(self.hub, self.sec, "subagent_start", agent="a2")
        self.assertEqual(self.count(), 1)   # a1 was never stopped for 7 hours: gone

    def test_bounded_set(self):
        for i in range(300):
            hook(self.hub, self.sec, "subagent_start", agent="a%d" % i)
        self.assertEqual(self.count(), 200)

    def test_permission_hook_needs_a_payload_object(self):
        base = {"type": "hook_permission", "tool": "codex", "reg": "x" * 20}
        protocol.parse({**base, "payload": {}}, "hook")
        for bad in (None, "x", [], 5):
            with self.assertRaises(ProtocolError):
                protocol.parse({**base, "payload": bad}, "hook")

    def test_protocol_takes_the_new_events_and_a_clean_agent_id(self):
        base = {"type": "hook", "tool": "claude", "reg": "x" * 20}
        for ev in ("start", "subagent_start", "subagent_stop"):
            protocol.parse({**base, "event": ev, "agent": "a-1.b:2"}, "hook")
        for bad in ("a b", "a" * 129, "x\n", 5):
            with self.assertRaises(ProtocolError):
                protocol.parse({**base, "event": "subagent_start", "agent": bad}, "hook")
        self.assertEqual(len(protocol.parse({**base, "event": "done", "text": "ä" * 20000}, "hook")["text"]), 20000)
        with self.assertRaises(ProtocolError):
            protocol.parse({**base, "event": "done", "text": "x" * 20001}, "hook")


class DoneDedupeTests(unittest.TestCase):
    def test_a_quick_second_turn_is_not_taken_for_the_duplicate_of_the_first(self):
        """Found by the end-to-end test with the fake Codex: the 5 s window dropped the answer of a second turn that ended within 5 s."""
        hub, _ = make_hub(notify=False)
        sec = enroll(hub, "cx", "codex")
        hook(hub, sec, "done", tool="codex", text="one")
        hook(hub, sec, "done", tool="codex", text="one")                     # Stop + notify of the same turn: one
        self.assertEqual([e["summary"] for e in events(hub, "done")], ["one"])
        hook(hub, sec, "working", tool="codex")                              # next prompt: a new turn
        hook(hub, sec, "done", tool="codex", text="two")
        self.assertEqual([e["summary"] for e in events(hub, "done")], ["one", "two"])

    def test_a_text_from_the_app_also_starts_a_new_turn(self):
        t = FakeTmux({tgt("cx"): screen("fs_codex_idle")})
        hub, _ = make_hub(t, notify=False)
        sec = enroll(hub, "cx", "codex")
        hook(hub, sec, "done", tool="codex", text="one")
        hub.app({"type": "message", "text": "next"})
        hook(hub, sec, "done", tool="codex", text="two")
        self.assertEqual([e["summary"] for e in events(hub, "done")], ["one", "two"])


class StartEndTests(unittest.TestCase):
    def test_session_start_after_end_brings_the_session_back(self):
        """Code Mode restarts Claude Code in the same pane: SessionEnd, then SessionStart. The session must not stay `ended`."""
        t = FakeTmux()
        hub, _ = make_hub(t, notify=False)
        sec = enroll(hub, "s")
        hook(hub, sec, "ended")
        self.assertEqual(hub.sessions["s"]["state"], "ended")
        hook(hub, sec, "start")
        self.assertEqual(hub.sessions["s"]["state"], "waiting")
        self.assertEqual(hub.input_state["s"], "ready")


CX_PERM = {"session_id": "c", "transcript_path": None, "cwd": "/w", "hook_event_name": "PermissionRequest", "model": "m",
           "permission_mode": "default", "turn_id": "t1", "tool_name": "Bash",
           "tool_input": {"command": "rm -rf build", "description": "Remove the build folder"}}


class CodexPermissionTests(unittest.TestCase):
    def setUp(self):
        self.hub, self.sent = make_hub(notify=True)
        self.sec = enroll(self.hub, "cx", "codex")
        self.out = {}

    def ask(self, payload=CX_PERM, **kw):
        def go():
            try:
                self.out["r"] = self.hub.hook_permission({"type": "hook_permission", "tool": "codex", "reg": self.sec,
                                                          "payload": payload, **kw})
            except ProtocolError as e:
                self.out["r"] = e
        n = len(events(self.hub, "choice"))
        th = threading.Thread(target=go)
        th.start()
        end = time.time() + 3
        while len(events(self.hub, "choice")) == n and time.time() < end:
            time.sleep(0.01)
        return th

    def decision(self, th):
        th.join(5)
        self.assertFalse(th.is_alive())
        return self.out["r"]

    def test_card_in_plain_words_and_allow(self):
        th = self.ask()
        card = events(self.hub, "choice")[-1]
        self.assertEqual((card["source"], card["kind"], card["actionable"], card["session"]), ("hook", "permission", True, "cx"))
        self.assertEqual(card["title"], "Allow Bash?")
        self.assertEqual(card["context"][0], "Befehl ausführen: rm -rf build")
        self.assertEqual([o["role"] for o in card["options"]], ["allow", "deny"])
        self.assertEqual(self.hub.input_state["cx"], "approval")
        self.assertEqual(self.hub.sessions["cx"]["state"], "waiting")
        self.hub.app({"type": "choose", "card": card["card"], "selected": ["1"]})
        self.assertEqual(self.decision(th), {"ok": True, "decision": {"hookSpecificOutput": {
            "hookEventName": "PermissionRequest", "decision": {"behavior": "allow"}}}})
        self.assertEqual(self.hub.sessions["cx"]["state"], "working")
        self.assertEqual(self.hub.sessions["cx"]["approvals"], "relay")   # the app really answers approvals of this session now
        self.assertTrue(self.sent)   # a push: the choice is waiting

    def test_deny_with_and_without_a_reason(self):
        for sel, custom, msg in ((["2"], None, "The request was denied in the Harness Control app"), ([], "nicht jetzt", "nicht jetzt")):
            self.out.clear()
            th = self.ask()
            card = events(self.hub, "choice")[-1]
            self.hub.app({"type": "choose", "card": card["card"], "selected": sel, **({"custom": custom} if custom else {})})
            d = self.decision(th)["decision"]["hookSpecificOutput"]["decision"]
            self.assertEqual(d, {"behavior": "deny", "message": msg})

    def test_no_answer_in_time_means_no_decision(self):
        self.hub.cfg["hook_wait"] = 0.2
        th = self.ask()
        self.assertEqual(self.decision(th), {"ok": True, "decision": None})
        self.assertEqual(events(self.hub, "choice_resolved")[-1]["by"], "timeout")

    def test_answered_at_the_keyboard_closes_the_card(self):
        th = self.ask()
        hook(self.hub, self.sec, "working", tool="codex")   # PostToolUse arrives: someone allowed it in the terminal
        self.assertEqual(events(self.hub, "choice_resolved")[-1]["by"], "terminal")
        self.assertEqual(self.decision(th), {"ok": True, "decision": None})

    def test_strange_payloads_give_no_decision_and_no_card(self):
        for p in ({}, {"hook_event_name": "PermissionRequest"}, {**CX_PERM, "tool_name": 5}, {**CX_PERM, "tool_input": "x"},
                  {**CX_PERM, "hook_event_name": "PreToolUse"}):
            r = self.hub.hook_permission({"type": "hook_permission", "tool": "codex", "reg": self.sec, "payload": p})
            self.assertEqual(r, {"ok": True, "decision": None}, p)
        self.assertEqual(events(self.hub, "choice"), [])

    def test_wrong_secret_and_wrong_tool_are_refused(self):
        with self.assertRaises(ProtocolError):
            self.hub.hook_permission({"type": "hook_permission", "tool": "codex", "reg": "z" * 30, "payload": CX_PERM})
        with self.assertRaises(ProtocolError) as e:
            self.hub.hook_permission({"type": "hook_permission", "tool": "claude", "reg": self.sec, "payload": CX_PERM})
        self.assertEqual(e.exception.code, "tool_mismatch")

    def test_tool_name_and_command_are_cut_and_plain(self):
        p = {**CX_PERM, "tool_name": "apply_patch", "tool_input": {"command": ["apply_patch", "*** Begin Patch\n" + "x" * 9000]}}
        self.hub.cfg["hook_wait"] = 0.1
        th = self.ask(p)
        card = events(self.hub, "choice")[-1]
        self.assertEqual(card["title"], "Allow apply_patch?")
        self.assertTrue(all(len(c) <= 260 for c in card["context"]))
        self.decision(th)

    def test_command_in_argv_form_is_one_readable_line(self):
        p = {**CX_PERM, "tool_input": {"command": ["bash", "-lc", "ls -la 'a b'"], "description": None}}
        th = self.ask(p)
        card = events(self.hub, "choice")[-1]
        self.assertEqual(card["context"][0], "Befehl ausführen: bash -lc 'ls -la '\"'\"'a b'\"'\"''")
        self.hub.app({"type": "choose", "card": card["card"], "selected": ["2"]})
        self.decision(th)

    def test_http_path_is_unix_socket_only(self):
        from hcchannel import daemon
        self.assertIn("/v1/hook/permission", daemon.LOCAL_PATHS)


class CodexTextTests(unittest.TestCase):
    def hub_with(self, name):
        t = FakeTmux({tgt("cx"): screen(name)})
        hub, _ = make_hub(t, notify=False)
        sec = enroll(hub, "cx", "codex")
        return hub, t, sec

    def test_text_goes_to_codex_when_hooks_say_ready_and_no_dialog_is_open(self):
        hub, t, sec = self.hub_with("fs_codex_idle")
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "text": "hi"})
        self.assertEqual(e.exception.code, "no_hook_state")
        self.assertIn("Codex", e.exception.detail)
        self.assertNotIn("Claude", e.exception.detail)
        hook(hub, sec, "done", tool="codex", text="ok")
        self.assertEqual(hub.app({"type": "message", "text": "Zeile 1\nZeile 2 äöü"})["route"], "tmux")
        self.assertEqual(t.pasted, [(tgt("cx"), "Zeile 1\nZeile 2 äöü")])
        self.assertEqual(t.sent[-1], (tgt("cx"), ["Enter"]))
        with self.assertRaises(ProtocolError) as e:   # one text per ready state
            hub.app({"type": "message", "text": "again"})
        self.assertEqual(e.exception.code, "busy")

    def test_working_or_approval_state_blocks(self):
        for ev in ("working", "approval"):
            hub, t, sec = self.hub_with("fs_codex_idle")
            hook(hub, sec, ev, tool="codex")
            with self.assertRaises(ProtocolError) as e:
                hub.app({"type": "message", "text": "x"})
            self.assertEqual(e.exception.code, "busy")
            self.assertEqual(t.pasted, [])

    def test_a_dialog_on_the_screen_blocks_even_when_hooks_say_ready(self):
        for name in ("fx_codex_fake", "fs_codex_trust"):
            hub, t, sec = self.hub_with(name)
            hook(hub, sec, "done", tool="codex")
            with self.assertRaises(ProtocolError) as e:
                hub.app({"type": "message", "text": "x"})
            self.assertEqual(e.exception.code, "busy", name)
            self.assertEqual((t.pasted, t.sent), ([], []), name)

    def test_enter_waits_for_the_paste_to_settle(self):
        delays = []
        t = FakeTmux({tgt("cx"): screen("fs_codex_idle")})
        hub, _ = make_hub(t, notify=False)
        hub.sleep = delays.append
        sec = enroll(hub, "cx", "codex")
        hook(hub, sec, "done", tool="codex")
        hub.app({"type": "message", "text": "x"})
        self.assertEqual(delays, [0.5])

    def test_stop_sends_escape(self):
        hub, t, sec = self.hub_with("fs_codex_idle")
        hub.app({"type": "stop", "session": "cx"})
        self.assertEqual(t.sent, [(tgt("cx"), ["Escape"])])


class SecretTests(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="hc-test-secret-")
        self.dir = os.path.realpath(self.dir)
        self.t = FakeTmux()
        self.hub, _ = make_hub(self.t, notify=False)
        self.logs = []
        self.hub.logger = self.logs.append
        self.sec = enroll(self.hub, "s", path=self.dir)
        self.q = queue.Queue()
        self.hub.stream_opened("s", self.q)
        self.q.get_nowait() if not self.q.empty() else None

    def req(self, **kw):
        m = {"type": "secret_request", "session": "s", "reg": self.sec, "name": "STRIPE_KEY", "reason": "payments", "target": ".env"}
        m.update(kw)
        return self.hub.agent(m)

    def card(self):
        return events(self.hub, "choice")[-1]

    def result(self):
        return self.q.get(timeout=2)

    def test_request_opens_a_card_with_name_target_and_reason(self):
        r = self.req()
        self.assertTrue(r["ok"] and r["request"])
        c = self.card()
        self.assertEqual((c["source"], c["kind"], c["actionable"]), ("secret", "secret", True))
        self.assertEqual(c["secret"], {"request": r["request"], "name": "STRIPE_KEY", "target": os.path.join(self.dir, ".env")})
        self.assertIn("STRIPE_KEY", c["title"])
        self.assertIn("payments", c["context"])
        self.assertEqual([o["id"] for o in c["options"]], ["allow", "deny"])
        self.assertFalse(c["allow_custom"])

    def test_deny_tells_claude_at_once(self):
        r = self.req()
        self.hub.app({"type": "choose", "card": self.card()["card"], "selected": ["deny"]})
        self.assertEqual(self.result(), {"type": "secret_result", "request": r["request"], "name": "STRIPE_KEY", "status": "denied"})

    def test_allow_waits_for_the_app_to_write_then_tells_claude(self):
        r = self.req()
        cid = self.card()["card"]
        with self.assertRaises(ProtocolError) as e:   # nothing was approved yet
            self.hub.app({"type": "secret_result", "card": cid, "status": "ok"})
        self.assertEqual(e.exception.code, "not_approved")
        self.hub.app({"type": "choose", "card": cid, "selected": ["allow"]})
        self.assertTrue(self.q.empty())               # Claude hears nothing until the app has written
        self.hub.app({"type": "secret_result", "card": cid, "status": "ok"})
        self.assertEqual(self.result(), {"type": "secret_result", "request": r["request"], "name": "STRIPE_KEY", "status": "ok"})
        with self.assertRaises(ProtocolError) as e:   # once only
            self.hub.app({"type": "secret_result", "card": cid, "status": "failed"})
        self.assertEqual(e.exception.code, "not_approved")

    def test_every_status_the_app_may_report(self):
        for status in ("failed", "missing", "cancelled"):
            r = self.req()
            cid = self.card()["card"]
            self.hub.app({"type": "choose", "card": cid, "selected": ["allow"]})
            self.hub.app({"type": "secret_result", "card": cid, "status": status})
            self.assertEqual(self.result()["status"], status)
        r = self.req()
        cid = self.card()["card"]
        self.hub.app({"type": "choose", "card": cid, "selected": ["allow"]})
        with self.assertRaises(ProtocolError):
            self.hub.app({"type": "secret_result", "card": cid, "status": "denied"})   # only the service says denied

    def test_a_value_never_passes_the_service(self):
        self.req(value="sk_live_SUPERSECRET")
        cid = self.card()["card"]
        self.hub.app({"type": "choose", "card": cid, "selected": ["allow"]})
        self.hub.app({"type": "secret_result", "card": cid, "status": "ok", "value": "sk_live_SUPERSECRET"})
        blob = repr(list(self.hub.ring)) + repr(self.logs) + repr(self.q.queue)
        self.assertNotIn("SUPERSECRET", blob)

    def test_the_journal_has_no_name_and_no_reason(self):
        self.req(reason="geheimer Grund")
        cid = self.card()["card"]
        self.hub.app({"type": "choose", "card": cid, "selected": ["allow"]})
        self.hub.app({"type": "secret_result", "card": cid, "status": "ok"})
        text = "\n".join(self.logs)
        self.assertIn("secret_request", text)
        self.assertIn("secret_result", text)
        self.assertNotIn("STRIPE", text)
        self.assertNotIn("Grund", text)

    def test_no_answer_of_the_app_in_time_is_a_timeout(self):
        r = self.req()
        cid = self.card()["card"]
        self.hub.app({"type": "choose", "card": cid, "selected": ["allow"]})
        t0 = time.time()
        self.hub.now = lambda: t0 + 10_000
        self.hub.scan_once()
        self.assertEqual(self.result(), {"type": "secret_result", "request": r["request"], "name": "STRIPE_KEY", "status": "timeout"})
        with self.assertRaises(ProtocolError):
            self.hub.app({"type": "secret_result", "card": cid, "status": "ok"})

    def test_unanswered_card_times_out_too(self):
        r = self.req()
        t0 = time.time()
        self.hub.now = lambda: t0 + 10_000
        self.hub.scan_once()
        self.assertEqual(self.result()["status"], "timeout")
        self.assertEqual(events(self.hub, "choice_resolved")[-1]["by"], "timeout")

    def test_bad_names_and_targets_are_refused_without_a_card(self):
        os.symlink("/etc/passwd", os.path.join(self.dir, "linked.env"))
        os.makedirs(os.path.join(self.dir, ".ssh"))
        bad = [dict(name="a b"), dict(name="1X"), dict(name="X=1"), dict(name=""), dict(name="X" * 65), dict(name="A\nB"),
               dict(target="../x/.env"), dict(target="/etc/.env"), dict(target="config.py"), dict(target=".bashrc"),
               dict(target="linked.env"), dict(target=".ssh/.env"), dict(target="sub/../../.env"), dict(target=""),
               dict(target="a\x00.env"), dict(target=".env/"), dict(target=self.dir + "/../.env")]
        for kw in bad:
            with self.assertRaises(ProtocolError, msg=kw) as e:
                self.req(**kw)
            self.assertIn(e.exception.code, ("bad_field", "secret_target", "missing_field"), kw)
        self.assertEqual(events(self.hub, "choice"), [])

    def test_good_targets(self):
        os.makedirs(os.path.join(self.dir, "app"))
        for target, want in ((".env", ".env"), (".env.local", ".env.local"), ("app/.env", "app/.env"), ("prod.env", "prod.env"),
                             (os.path.join(self.dir, "app", ".env"), "app/.env")):
            self.req(target=target)
            self.assertEqual(self.card()["secret"]["target"], os.path.join(self.dir, want), target)

    def test_target_defaults_to_dot_env(self):
        m = {"type": "secret_request", "session": "s", "reg": self.sec, "name": "A", "reason": ""}
        self.hub.agent(m)
        self.assertEqual(self.card()["secret"]["target"], os.path.join(self.dir, ".env"))

    def test_no_working_folder_known_means_no_request(self):
        hub, _ = make_hub(FakeTmux(), notify=False)
        sec = enroll(hub, "n")
        hub.stream_opened("n", queue.Queue())
        with self.assertRaises(ProtocolError) as e:
            hub.agent({"type": "secret_request", "session": "n", "reg": sec, "name": "A", "reason": "", "target": ".env"})
        self.assertEqual(e.exception.code, "secret_target")

    def test_no_channel_stream_no_request(self):
        hub, _ = make_hub(FakeTmux(), notify=False)
        sec = enroll(hub, "n", path=self.dir)
        with self.assertRaises(ProtocolError) as e:
            hub.agent({"type": "secret_request", "session": "n", "reg": sec, "name": "A", "reason": "", "target": ".env"})
        self.assertEqual(e.exception.code, "no_stream")

    def test_at_most_five_open_requests(self):
        for _ in range(5):
            self.req()
        with self.assertRaises(ProtocolError) as e:
            self.req()
        self.assertEqual(e.exception.code, "too_many")

    def test_card_is_in_the_snapshot_with_the_secret_field(self):
        r = self.req()
        c = self.hub.snapshot()["cards"][0]
        self.assertEqual(c["secret"]["request"], r["request"])

    def test_a_card_of_another_kind_cannot_take_a_secret_result(self):
        self.hub.agent({"type": "ask", "session": "s", "question": "q?", "options": ["A"], "reg": self.sec})
        with self.assertRaises(ProtocolError) as e:
            self.hub.app({"type": "secret_result", "card": self.card()["card"], "status": "ok"})
        self.assertEqual(e.exception.code, "not_approved")


if __name__ == "__main__":
    unittest.main()
