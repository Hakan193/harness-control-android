import http.client
import json
import os
import queue
import tempfile
import threading
import time
import unittest
from unittest import mock

from hcchannel import config, daemon, menus
from hcchannel.notify import Notifier, notification_for
from hcchannel.protocol import ProtocolError
from tests.helpers import FakeTmux, enroll, menu_keys, screen, tgt


class Sent(list):
    def __call__(self, url, data, headers):
        self.append((url, data, headers))


def make_hub(tmux=None, notify=True):
    cfg = config.load("/nonexistent")
    cfg["notify"] = {"url": "https://ntfy.example/topic", "lang": "en"}
    sent = Sent()
    n = Notifier(cfg["notify"], post=sent)
    n.maybe = lambda ev, _m=n.maybe: _sync(n, ev)  # run synchronously in tests
    hub = daemon.Hub(cfg, n if notify else None, tmux or FakeTmux(), lambda s: None)
    return hub, sent


def _sync(n, ev):
    x = notification_for(ev, n.cfg)
    if x:
        n.send(x, ev)
    return x


def events(hub, type=None):
    return [e for e in hub.ring if type is None or e["type"] == type]


class NotifyRuleTests(unittest.TestCase):
    def test_only_reply_done_choice_notify(self):
        cfg = {"lang": "en"}
        yes = [{"type": "message", "role": "assistant", "text": "hi"}, {"type": "done"}, {"type": "choice", "title": "x"},
               {"type": "choice", "source": "hook"}, {"type": "choice", "source": "permission"}]
        no = [{"type": "message", "role": "user", "text": "hi"}, {"type": "state"}, {"type": "session"},
              {"type": "choice_resolved"}, {"type": "snapshot"}, {"type": "terminal", "screen": "..."},
              {"type": "screen"}, {"type": "choice", "source": "terminal", "title": "What do you want to do?"}]
        for e in yes:
            self.assertIsNotNone(notification_for(e, cfg), e)
        for e in no:
            self.assertIsNone(notification_for(e, cfg), e)

    def test_choice_body_never_contains_terminal_text(self):
        ev = {"type": "choice", "title": "Allow rm -rf /?", "context": ["rm -rf /"], "options": [{"label": "secret"}]}
        k, title, body = notification_for(ev, {"lang": "de", "include_text": True})
        self.assertEqual((k, title, body), ("choice", "Auswahl wartet", ""))

    def test_reply_text_only_when_enabled(self):
        ev = {"type": "message", "role": "assistant", "text": "geheim"}
        self.assertEqual(notification_for(ev, {})[2], "")
        self.assertEqual(notification_for(ev, {"include_text": True})[2], "geheim")

    def test_unifiedpush_payload_has_no_text(self):
        sent = Sent()
        n = Notifier({"url": "https://up.example/x", "mode": "unifiedpush"}, post=sent)
        ev = {"type": "message", "role": "assistant", "text": "geheim", "session": "s"}
        n.send(notification_for(ev, {"include_text": True}), ev)
        self.assertNotIn(b"geheim", sent[0][1])
        self.assertEqual(json.loads(sent[0][1])["kind"], "message")


class HubTests(unittest.TestCase):
    def test_hook_done_notifies_once_and_state_does_not(self):
        hub, sent = make_hub()
        sec = enroll(hub, "c1", "codex")
        hub.hook({"type": "hook", "tool": "codex", "reg": sec, "event": "working"})
        self.assertEqual(len(sent), 0)
        hub.hook({"type": "hook", "tool": "codex", "reg": sec, "event": "done", "text": "ok"})
        hub.hook({"type": "hook", "tool": "codex", "reg": sec, "event": "done", "text": "ok"})  # duplicate within 5 s
        self.assertEqual(len(sent), 1)
        self.assertEqual(sent[0][2]["Title"], "Done")
        self.assertEqual([e["state"] for e in events(hub, "state")], ["working", "done"])

    def test_reply_and_ask_flow_through_agent_api(self):
        hub, sent = make_hub()
        sec = enroll(hub, "s")
        hub.agent({"type": "register", "session": "s", "tool": "claude", "reg": sec})
        hub.agent({"type": "reply", "session": "s", "text": "Antwort ä", "reg": sec})
        self.assertEqual(events(hub, "message")[-1]["text"], "Antwort ä")
        self.assertEqual(len(sent), 1)
        q = queue.Queue()
        hub.stream_opened("s", q)
        hub.agent({"type": "ask", "session": "s", "question": "weiter?", "options": ["A", "B"], "reg": sec})
        card = events(hub, "choice")[-1]
        self.assertTrue(card["allow_custom"])
        self.assertEqual(len(sent), 2)
        hub.app({"type": "choose", "card": card["card"], "selected": ["2"]})
        self.assertEqual(q.get_nowait(), {"type": "answer", "card": card["card"], "text": "B"})
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "choose", "card": card["card"], "selected": ["1"]})
        self.assertEqual(e.exception.code, "already_resolved")

    def test_custom_answer_and_bad_option(self):
        hub, _ = make_hub()
        sec = enroll(hub, "s")
        q = queue.Queue()
        hub.stream_opened("s", q)
        hub.agent({"type": "ask", "session": "s", "question": "x?", "options": ["A"], "reg": sec})
        cid = events(hub, "choice")[-1]["card"]
        with self.assertRaises(ProtocolError):
            hub.app({"type": "choose", "card": cid, "selected": ["7"]})
        hub.app({"type": "choose", "card": cid, "custom": "lieber C"})  # still open after the bad try
        self.assertEqual(q.get_nowait()["text"], "lieber C")

    def test_terminal_menu_debounce_card_choose_and_generic_notification(self):
        t = FakeTmux({tgt("main"): screen("claude_limit")})   # the 5-hour limit menu: not a tool, no hook can carry it
        hub, sent = make_hub(t)
        enroll(hub, "main")
        hub.scan_once()
        self.assertEqual(events(hub, "choice"), [])          # seen once: not yet
        hub.scan_once()
        card = events(hub, "choice")[-1]
        self.assertEqual((card["source"], card["kind"], card["session"]), ("terminal", "limit", "main"))
        hub.scan_once(); hub.scan_once()
        self.assertEqual(len(events(hub, "choice")), 1)      # same menu: no duplicate card
        self.assertEqual(sent, []) # a card read from the screen is shown, never pushed
        # Claude: the card is display only. Waiting in the terminal; a tap opens the terminal, the service sends no key
        self.assertEqual((card["actionable"], card["allow_custom"]), (False, False))
        for sel in (["1"], ["2"]):
            with self.assertRaises(ProtocolError) as e:
                hub.app({"type": "choose", "card": card["card"], "selected": sel})
            self.assertEqual(e.exception.code, "terminal_only")
        self.assertEqual(t.sent, [])
        self.assertEqual(hub.cards[card["card"]]["status"], "open")
        t.screens[tgt("main")] = screen("claude_idle_prompt")       # the user chose in the terminal
        hub.scan_once(); hub.scan_once()
        self.assertEqual(events(hub, "choice_resolved")[-1]["by"], "terminal")
        self.assertEqual(events(hub, "state")[-1]["state"], "working")
        self.assertEqual((t.sent, set(t.socks)), ([], {"hc"}))      # only reading, on the own server

    def test_fake_menu_in_model_output_never_becomes_a_card(self):
        t = FakeTmux({tgt("main"): screen("fake_menu_idle")})
        hub, sent = make_hub(t)
        enroll(hub, "main")
        for _ in range(4):
            hub.scan_once()
        self.assertEqual((events(hub, "choice"), sent, t.sent), ([], [], []))

    def ask_in_thread(self, hub, sec, wait=5, payload=None):
        from tests.test_claudehook import ASKQ
        out = []
        hub.cfg["hook_wait"] = wait
        th = threading.Thread(target=lambda: out.append(hub.hook_claude(payload or ASKQ, sec)))
        th.start()
        end = time.time() + 5
        while time.time() < end and not [e for e in events(hub, "choice") if e["source"] == "hook"]:   # OUR card, not any card
            time.sleep(0.01)
        return th, out

    def test_hook_blocks_until_the_app_answers(self):
        hub, sent = make_hub()
        sec = enroll(hub, "main")
        th, out = self.ask_in_thread(hub, sec)
        card = events(hub, "choice")[-1]
        self.assertEqual((card["source"], card["kind"], card["title"], card["session"]), ("hook", "choice", "Which framework?", "main"))
        self.assertEqual([o["label"] for o in card["options"]], ["React", "Vue"])
        self.assertTrue(card["allow_custom"])
        self.assertEqual(out, [])                                      # still waiting
        self.assertEqual(len(sent), 1)                                 # "choice waiting" push, no text
        hub.app({"type": "choose", "card": card["card"], "selected": ["2"]})
        th.join(5)
        self.assertEqual(out[0]["hookSpecificOutput"]["decision"]["updatedInput"]["answers"], {"Which framework?": "Vue"})
        self.assertEqual(events(hub, "choice_resolved")[-1]["by"], "app")

    def test_hook_timeout_gives_no_decision(self):
        hub2, _ = make_hub()
        sec2 = enroll(hub2, "main")
        th, out = self.ask_in_thread(hub2, sec2, wait=1.2)
        th.join(5)
        self.assertEqual(out, [{}])
        self.assertEqual(events(hub2, "choice_resolved")[-1]["by"], "timeout")
        with self.assertRaises(ProtocolError) as e:                    # a late tap is told: the hook already gave up
            hub2.app({"type": "choose", "card": events(hub2, "choice")[-1]["card"], "selected": ["1"]})
        self.assertEqual(e.exception.code, "timeout")

    def test_hook_needs_the_secret(self):
        from tests.test_claudehook import ASKQ
        hub, _ = make_hub()
        enroll(hub, "main")
        with self.assertRaises(ProtocolError) as e:
            hub.hook_claude(ASKQ, "z" * 24)
        self.assertEqual(e.exception.code, "not_registered")
        self.assertEqual(events(hub, "choice"), [])

    def test_claude_events_close_cards_answered_at_the_keyboard(self):
        """Relay and hook cards cannot see a keyboard answer on screen: the next Stop / prompt of the session closes them."""
        hub, _ = make_hub()
        sec = enroll(hub, "main")
        hub.stream_opened("main", queue.Queue())
        hub.agent({"type": "permission_request", "session": "main", "reg": sec, "request_id": "abcde",
                   "tool_name": "Bash", "description": "d", "input_preview": "{}"})
        card = events(hub, "choice")[-1]["card"]
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "waiting"})     # a notification does not close it
        self.assertEqual(hub.cards[card]["status"], "open")
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "working"})     # the turn went on: answered at the keyboard
        self.assertEqual(hub.cards[card]["status"], "resolved")
        self.assertEqual(events(hub, "choice_resolved")[-1]["by"], "terminal")
        th, out = self.ask_in_thread(hub, sec, wait=5)
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "done", "text": "x"})
        th.join(5)
        self.assertEqual(out, [{}])                                     # the waiting hook is released: no decision

    def test_claude_tool_dialogs_never_become_screen_cards(self):
        """No simulated Enter for tool approvals, questions or plans: relay and hook answer those, the screen path never."""
        for fixture in ("claude_permission_bash", "claude_permission_edit", "claude_plan_exit", "fx_ask_question", "fx_plan_hint"):
            t = FakeTmux({tgt("main"): screen(fixture)})
            hub, _ = make_hub(t)
            enroll(hub, "main")
            for _ in range(4):
                hub.scan_once()
            self.assertEqual((events(hub, "choice"), t.sent), ([], []), fixture)

    def test_screen_cards_are_marked_not_actionable_and_hook_cards_are_actionable(self):
        t = FakeTmux({tgt("main"): screen("claude_model")})
        hub, _ = make_hub(t)
        sec = enroll(hub, "main")
        hub.stream_opened("main", queue.Queue())
        hub.scan_once(); hub.scan_once()
        hub.agent({"type": "permission_request", "session": "main", "reg": sec, "request_id": "abcde", "tool_name": "Bash",
                   "description": "d", "input_preview": "{}"})
        self.assertEqual([(e["source"], e["actionable"]) for e in events(hub, "choice")], [("terminal", False), ("permission", True)])
        self.assertEqual(hub.snapshot()["cards"][0]["actionable"], False)

    def test_menu_answered_in_terminal_closes_card(self):
        t = FakeTmux({tgt("main"): screen("claude_limit")})
        hub, _ = make_hub(t)
        enroll(hub, "main")
        hub.scan_once(); hub.scan_once()
        t.screens[tgt("main")] = screen("claude_idle_prompt")
        hub.scan_once()
        self.assertEqual(events(hub, "choice_resolved"), [])
        hub.scan_once()
        self.assertEqual(events(hub, "choice_resolved")[-1]["by"], "terminal")
        self.assertEqual(events(hub, "state")[-1]["state"], "working")

    def test_message_routes(self):
        t = FakeTmux({tgt("a"): screen("aider_after")})      # aider at its empty prompt
        hub, _ = make_hub(t)
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "text": "x"})
        self.assertEqual(e.exception.code, "session_required")
        enroll(hub, "a", "aider")
        self.assertEqual(hub.app({"type": "message", "text": "hallo"})["route"], "tmux")
        self.assertEqual(t.pasted, [(tgt("a"), "hallo")])
        sec = enroll(hub, "b")
        hub.agent({"type": "register", "session": "b", "tool": "claude", "reg": sec})
        hub.sessions["b"]["tmux"] = None  # no terminal known for b
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "session": "b", "text": "x"})
        self.assertEqual(e.exception.code, "no_route")
        hub.stream_opened("b", queue.Queue())
        self.assertEqual(hub.app({"type": "message", "session": "b", "text": "x"})["route"], "channel")

    def test_text_goes_to_the_terminal_only_at_an_empty_prompt(self):
        """probe e2e_msg: without a channel, paste + Enter into an open approval dialog would answer it."""
        half = screen("claude_idle_prompt").replace("│ >                                                                        │",
                                                     "│ > half typed rm -rf ~                                                    │")
        self.assertNotEqual(half, screen("claude_idle_prompt"))
        for name, text, ok in (("claude_idle_prompt", None, True), ("claude_permission_bash", None, False),
                               ("claude_permission_edit", None, False), ("claude_limit", None, False),
                               ("claude_plan_exit", None, False), ("claude_trust", None, False), ("plain_output", None, False),
                               ("spoof_bash_limit_cmd", None, False), ("x", half, False), ("empty", "", False),
                               ("kpd_dialog_shortcuts", None, False), ("kpd_dialog_plain", None, False),
                               ("kpd_no_input_line", None, False), ("kpd_old_dialog_scrollback", None, False)):
            t = FakeTmux({tgt("main"): text if text is not None else (screen(name) if name not in ("empty",) else "")})
            if name == "x":
                t.screens[tgt("main")] = half
            hub, _ = make_hub(t)
            sec = enroll(hub, "main")
            hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "done"})   # hooks say ready: the screen is the 2nd lock
            if ok:
                self.assertEqual(hub.app({"type": "message", "text": "hi"})["route"], "tmux", name)
                self.assertEqual(t.pasted, [(tgt("main"), "hi")])
            else:
                with self.assertRaises(ProtocolError, msg=name) as e:
                    hub.app({"type": "message", "text": "hi"})
                self.assertEqual(e.exception.code, "busy", name)
                self.assertEqual((t.pasted, t.sent), ([], []), name)
                self.assertEqual(events(hub, "message"), [], name)

    PROBES = ("kpde_unnumbered_dialog", "kpde_yn_text", "kpde_numbered_noptr", "kpde_dialog_yes_no", "kpde_select_model",
              "kpde_yes_no_slash", "claude_permission_bash", "claude_limit", "claude_plan_exit", "claude_trust")

    def claude_hub(self, name, state):
        t = FakeTmux({tgt("main"): screen(name)})
        hub, _ = make_hub(t)
        sec = enroll(hub, "main")
        if state:   # the hook events the service receives: Stop, idle_prompt, UserPromptSubmit, permission_prompt
            hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": state})
        return hub, t, sec

    def test_claude_text_needs_the_hook_state_ready(self):
        """Primary signal for "ready" are the Claude Code hooks, not the screen: whatever the screen looks like, text goes into
        the terminal only after Stop / idle_prompt and with no approval open since."""
        for name in ("kpde_idle_ok",) + self.PROBES:                   # even a perfect idle screen is not enough
            for state, code in ((None, "no_hook_state"), ("working", "busy"), ("approval", "busy")):
                hub, t, _ = self.claude_hub(name, state)
                with self.assertRaises(ProtocolError, msg=(name, state)) as e:
                    hub.app({"type": "message", "text": "SECRETTEXT"})
                self.assertEqual(e.exception.code, code, (name, state))
                self.assertEqual((t.pasted, t.sent, events(hub, "message")), ([], [], []), (name, state))
        for ready in ("done", "ready"):
            hub, t, _ = self.claude_hub("kpde_idle_ok", ready)
            self.assertEqual(hub.app({"type": "message", "text": "hi"})["route"], "tmux")
            self.assertEqual(t.pasted, [(tgt("main"), "hi")])

    def test_one_text_per_ready_state_and_a_restart_forgets_the_state(self):
        """probe_f: two messages in a row were both pasted; a re-enrolled session kept the old "ready"."""
        hub, t, sec = self.claude_hub("kpde_idle_ok", "done")
        hub.app({"type": "message", "text": "one"})
        self.assertEqual(hub.input_state["main"], "working")
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "text": "two"})
        self.assertEqual(e.exception.code, "busy")
        self.assertEqual(t.pasted, [(tgt("main"), "one")])
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "done"})   # the next Stop makes it ready again
        hub.app({"type": "message", "text": "three"})
        self.assertEqual([x[1] for x in t.pasted], ["one", "three"])
        # claude restarted under the same name with a new secret: nothing is known about the new process
        hub.input_state["main"] = "ready"
        sec2 = enroll(hub, "main", secret="NEWSECRETNEWSECRETNEWSECRET0123")
        self.assertNotIn("main", hub.input_state)
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "text": "to the new claude"})
        self.assertEqual(e.exception.code, "no_hook_state")
        with self.assertRaises(ProtocolError):                          # the old secret is dead
            hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "done"})
        self.assertEqual(len(t.pasted), 2)

    def test_a_sent_text_that_never_shows_up_as_a_prompt_does_not_hang_the_session(self):
        """After a text the state is "working". No UserPromptSubmit within N seconds (profile sent_timeout, default 20): the
        state is unclear, and only the next Stop / idle_prompt may make it ready. Time alone never does."""
        hub, t, sec = self.claude_hub("kpde_idle_ok", "done")
        clock = [1000.0]
        hub.now = lambda: clock[0]
        send = lambda ev: hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": ev})
        hub.app({"type": "message", "text": "one"})
        clock[0] += 5
        self.assertEqual(send("idle").get("ignored") is not None, True)          # inside the window: still a turn in progress
        self.assertEqual(hub.input_state["main"], "working")
        clock[0] += 30                                                           # past 20 s, no UserPromptSubmit came
        for _ in range(2):
            with self.assertRaises(ProtocolError) as e:                          # time alone makes nothing ready
                hub.app({"type": "message", "text": "two"})
            self.assertEqual(e.exception.code, "busy")
        self.assertEqual(hub.input_state["main"], "working")
        send("idle")                                                             # now the next ready event counts
        self.assertEqual(hub.input_state["main"], "ready")
        hub.app({"type": "message", "text": "two"})
        clock[0] += 30
        send("done")                                                             # Stop also works after the window
        self.assertEqual(hub.input_state["main"], "ready")
        # a UserPromptSubmit inside the window confirms the turn: a late idle_prompt stays ignored however old it is
        hub.app({"type": "message", "text": "three"})
        clock[0] += 3
        send("working")
        clock[0] += 500
        self.assertIsNotNone(send("idle").get("ignored"))
        self.assertEqual(hub.input_state["main"], "working")

    def test_the_window_comes_from_the_profile(self):
        hub, t, sec = self.claude_hub("kpde_idle_ok", "done")
        clock = [0.0]
        hub.now = lambda: clock[0]
        with mock.patch.dict(menus.load_profile("claude"), {"sent_timeout": 5}):
            hub.app({"type": "message", "text": "one"})
            clock[0] += 4
            self.assertIsNotNone(hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "idle"}).get("ignored"))
            clock[0] += 2
            hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "idle"})
        self.assertEqual(hub.input_state["main"], "ready")
        self.assertEqual(menus.load_profile("claude").get("sent_timeout"), 20)

    def test_a_late_idle_prompt_does_not_overwrite_working(self):
        hub, t, sec = self.claude_hub("kpde_idle_ok", None)
        send = lambda ev: hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": ev})
        send("idle")                                                     # idle_prompt with nothing known yet: ready
        self.assertEqual(hub.input_state["main"], "ready")
        send("working")
        send("idle")                                                     # belongs to an older turn: ignored
        self.assertEqual(hub.input_state["main"], "working")
        send("approval")
        send("idle")                                                     # nothing is asked any more: ready
        self.assertEqual(hub.input_state["main"], "ready")
        send("working")
        send("ready")                                                    # Interrupt / StopFailure are not "soft"
        self.assertEqual(hub.input_state["main"], "ready")

    def test_no_hook_state_tells_the_user_what_to_do(self):
        hub, t, sec = self.claude_hub("kpde_idle_ok", None)
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "text": "x"})
        self.assertEqual(e.exception.code, "no_hook_state")
        self.assertIn("Hooks einrichten", e.exception.detail)
        self.assertIn("examples/claude-settings.json", e.exception.detail)
        note = events(hub, "notice")[-1]
        self.assertEqual((note["session"], note["code"]), ("main", "no_hook_state"))
        self.assertIn("Claude meldet noch keinen Status", note["text"])

    def test_claude_screen_check_is_the_second_lock_after_the_hook_state(self):
        for name in ("kpde_dialog_yes_no", "claude_permission_bash", "claude_limit", "kpde_two_line_draft", "kpde_bashmode_draft"):
            hub, t, _ = self.claude_hub(name, "done")                  # hooks say ready, the screen disagrees
            with self.assertRaises(ProtocolError, msg=name) as e:
                hub.app({"type": "message", "text": "x"})
            self.assertEqual((e.exception.code, t.pasted, t.sent), ("busy", [], []), name)

    def test_hook_events_drive_the_input_state(self):
        hub, t, sec = self.claude_hub("kpde_idle_ok", None)
        send = lambda ev: hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": ev})
        states = []
        for ev in ("working", "done", "approval", "ready", "working", "done"):
            send(ev)
            states.append(hub.input_state["main"])
        self.assertEqual(states, ["working", "ready", "approval", "ready", "working", "ready"])
        # an approval opened later (relay request, http hook) closes the text path again
        hub.stream_opened("main", queue.Queue())
        hub.agent({"type": "permission_request", "session": "main", "reg": sec, "request_id": "abcde", "tool_name": "Bash",
                   "description": "d", "input_preview": "{}"})
        self.assertEqual(hub.input_state["main"], "approval")
        hub.stream_closed("main", hub.agents["main"])                   # no channel: the text would go to the terminal
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "message", "text": "x"})
        self.assertEqual(e.exception.code, "busy")
        send("done")
        hub.cfg["hook_wait"] = 0.3
        from tests.test_claudehook import ASKQ
        hub.hook_claude(ASKQ, sec)                                      # AskUserQuestion via the http hook: approval open
        self.assertEqual(hub.input_state["main"], "approval")

    def test_agent_register_cannot_rewrite_the_tool_either(self):
        hub, _ = make_hub()
        sec = enroll(hub, "r", "claude")
        with self.assertRaises(ProtocolError) as e:
            hub.agent({"type": "register", "session": "r", "tool": "default", "reg": sec})
        self.assertEqual(e.exception.code, "tool_mismatch")
        self.assertEqual(hub.sessions["r"]["tool"], "claude")
        hub.agent({"type": "register", "session": "r", "tool": "claude", "reg": sec})

    def test_relay_is_proven_only_by_the_open_shim_stream(self):
        """probe kpd: anyone with HC_SECRET (Claude's Bash children inherit it) could fake "approvals from the phone"."""
        hub, _ = make_hub()
        sec, sec2 = enroll(hub, "w"), enroll(hub, "v")
        req = {"type": "permission_request", "session": "w", "reg": sec, "request_id": "abcde", "tool_name": "Bash",
               "description": "x", "input_preview": "y"}
        with self.assertRaises(ProtocolError) as e:                  # secret is valid, but no shim stream is open
            hub.agent(req)
        self.assertEqual(e.exception.code, "no_stream")
        self.assertEqual((hub.sessions["w"]["approvals"], events(hub, "choice")), ("terminal", []))
        with self.assertRaises(ProtocolError) as e:                  # another session's secret
            hub.agent({**req, "reg": sec2, "request_id": "abcdf"})
        self.assertEqual(e.exception.code, "not_registered")
        hub.stream_opened("v", queue.Queue())                        # the OTHER session has a stream: no help for "w"
        with self.assertRaises(ProtocolError):
            hub.agent(req)
        q = queue.Queue()
        hub.stream_opened("w", q)
        hub.agent(req)                                               # through the open stream of its own session
        self.assertEqual(hub.sessions["w"]["approvals"], "relay")
        hub.stream_closed("w", q)
        self.assertEqual(hub.sessions["w"]["approvals"], "terminal")
        with self.assertRaises(ProtocolError):                       # stream gone again
            hub.agent({**req, "request_id": "abcdg"})

    def test_a_hook_cannot_rewrite_the_tool_of_a_session(self):
        hub, _ = make_hub()
        sec = enroll(hub, "c", "codex")
        with self.assertRaises(ProtocolError) as e:
            hub.hook({"type": "hook", "tool": "claude", "event": "working", "session": "c", "reg": sec})
        self.assertEqual(e.exception.code, "tool_mismatch")
        self.assertEqual((hub.sessions["c"]["tool"], hub.sessions["c"]["state"]), ("codex", "idle"))
        hub.hook({"type": "hook", "tool": "codex", "event": "working", "reg": sec})
        self.assertEqual(hub.sessions["c"]["state"], "working")

    def test_keys_exist_only_for_the_terminal_view(self):
        """The chat never sends keys: without terminal_view nothing is sent, whatever is on screen."""
        for name in ("claude_permission_bash", "claude_limit", "claude_plan_exit", "fx_ask_question", "claude_trust",
                     "claude_idle_prompt"):
            t = FakeTmux({tgt("main"): screen(name)})
            hub, _ = make_hub(t)
            enroll(hub, "main")
            for keys in (["Enter"], ["1"], ["Down", "Enter"], ["y"], ["Escape"], ["C-c"]):
                for flag in ({}, {"terminal_view": False}, {"terminal_view": "true"}):
                    with self.assertRaises(ProtocolError, msg=(name, keys, flag)) as e:
                        hub.app({"type": "key", "session": "main", "keys": keys, **flag})
                    self.assertEqual(e.exception.code, "terminal_view_required")
            self.assertEqual(t.sent, [], name)
            hub.app({"type": "key", "session": "main", "keys": ["Down", "Enter"], "terminal_view": True})  # the user typing
            self.assertEqual(t.sent, [(tgt("main"), ["Down", "Enter"])], name)

    def test_tap_and_timeout_race_only_one_wins(self):
        """The tap is being applied when the hook's wait ends: the tap wins; later taps are told "timeout"."""
        hub, _ = make_hub()
        sec = enroll(hub, "main")
        orig = hub._choose_hook

        def slow(card, sel, custom):
            time.sleep(0.5)                      # the answer lands after the hook's wait is over
            orig(card, sel, custom)
        hub._choose_hook = slow
        th, out = self.ask_in_thread(hub, sec, wait=1.2)
        card = [e for e in events(hub, "choice") if e["source"] == "hook"][-1]
        res = []
        tap = threading.Thread(target=lambda: res.append(hub.app({"type": "choose", "card": card["card"], "selected": ["1"]})))
        time.sleep(0.9)
        tap.start()                              # status "busy" from here on, wait (1.2 s) ends during the tap
        th.join(5)
        tap.join(5)
        self.assertEqual(res, [{"ok": True}])
        self.assertEqual(out[0]["hookSpecificOutput"]["decision"]["updatedInput"]["answers"], {"Which framework?": "React"})
        self.assertEqual([e["by"] for e in events(hub, "choice_resolved")], ["app"])

    def test_duplicate_selection_ids_are_refused(self):
        hub, _ = make_hub()
        sec = enroll(hub, "main")
        from tests.test_claudehook import ASKQ
        q = ASKQ["tool_input"]["questions"][0]
        multi = {**ASKQ, "tool_input": {"questions": [{**q, "multiSelect": True}]}}
        th, out = self.ask_in_thread(hub, sec, wait=3, payload=multi)
        card = [e for e in events(hub, "choice") if e["source"] == "hook"][-1]
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "choose", "card": card["card"], "selected": ["2", "1", "1"]})
        self.assertEqual((e.exception.code, e.exception.detail), ("bad_choice", "duplicate"))
        hub.app({"type": "choose", "card": card["card"], "selected": ["2", "1"]})
        th.join(5)
        self.assertEqual(out[0]["hookSpecificOutput"]["decision"]["updatedInput"]["answers"], {"Which framework?": "Vue,React"})

    def test_a_repeated_permission_request_id_is_an_error_and_closes_the_first_card(self):
        hub, _ = make_hub()
        sec = enroll(hub, "main")
        hub.stream_opened("main", queue.Queue())
        req = {"type": "permission_request", "session": "main", "reg": sec, "request_id": "zzzzz", "tool_name": "Bash",
               "description": "d", "input_preview": "{}"}
        hub.agent(req)
        card = events(hub, "choice")[-1]["card"]
        with self.assertRaises(ProtocolError) as e:
            hub.agent(req)
        self.assertEqual(e.exception.code, "duplicate_request")
        self.assertEqual(events(hub, "choice_resolved")[-1]["by"], "timeout")
        with self.assertRaises(ProtocolError) as e:
            hub.app({"type": "choose", "card": card, "selected": ["allow"]})
        self.assertEqual(e.exception.code, "timeout")
        self.assertEqual(len(events(hub, "choice")), 1)

    def test_stop_uses_profile_abort_key(self):
        t = FakeTmux()
        hub, _ = make_hub(t)
        enroll(hub, "a", "aider")
        enroll(hub, "c", "claude")
        hub.app({"type": "stop", "session": "a"})
        hub.app({"type": "stop", "session": "c"})
        self.assertEqual(t.sent, [(tgt("a"), ["C-c"]), (tgt("c"), ["Escape"])])

    def test_replay_after_reconnect(self):
        hub, _ = make_hub()
        sec = enroll(hub, "c1", "codex")
        hub.hook({"type": "hook", "tool": "codex", "reg": sec, "event": "working"})
        mark = hub.seq
        hub.hook({"type": "hook", "tool": "codex", "reg": sec, "event": "done"})
        q = hub.subscribe(since=mark)
        got = []
        while not q.empty():
            got.append(q.get_nowait()["type"])
        self.assertEqual(got, ["snapshot", "state", "done"])

    def test_agent_stream_closing_resolves_open_questions(self):
        hub, _ = make_hub()
        sec = enroll(hub, "s")
        q = queue.Queue()
        hub.stream_opened("s", q)
        hub.agent({"type": "ask", "session": "s", "question": "q", "options": ["A"], "reg": sec})
        hub.stream_closed("s", q)
        self.assertEqual(events(hub, "choice_resolved")[-1]["by"], "timeout")


class HttpTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.mkdtemp(prefix="hc-test-cfg-")
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(cls.tmp, "s", "c.sock")
        cls.token = "t" * 40
        cls.hub, cls.tcp, cls.unix, cls.stop, _ = daemon.serve(cfg, notifier=Notifier({}), token=cls.token)
        cls.port = cls.tcp.server_address[1]

    @classmethod
    def tearDownClass(cls):
        cls.stop.set()
        for s in (cls.tcp, cls.unix):
            s.stopping = True
            s.shutdown()
            s.server_close()

    def req(self, method, path, body=None, headers=None, token=True, host=None):
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        h = dict(headers or {})
        if token:
            h["Authorization"] = "Bearer " + self.token
        if host:
            h["Host"] = host
        c.request(method, path, json.dumps(body) if body is not None else None, h)
        r = c.getresponse()
        try:
            return r.status, json.loads(r.read() or b"{}")
        finally:
            c.close()

    def test_tcp_auth_and_browser_guards(self):
        self.assertEqual(self.req("GET", "/v1/hello", token=False)[0], 401)
        self.assertEqual(self.req("GET", "/v1/hello", headers={"Authorization": "Bearer wrong"}, token=False)[0], 401)
        self.assertEqual(self.req("GET", "/v1/hello", headers={"Origin": "http://evil.example"})[0], 403)
        self.assertEqual(self.req("GET", "/v1/hello", host="evil.example")[0], 403)
        s, b = self.req("GET", "/v1/hello")
        self.assertEqual((s, b["protocol"]), (200, 1))

    def test_tcp_exposes_only_the_app_api(self):
        self.assertEqual(self.req("POST", "/v1/send", {"type": "ping"})[0], 200)
        self.assertEqual(self.req("POST", "/v1/agent/out", {"type": "register"})[0], 403)
        self.assertEqual(self.req("POST", "/v1/hook", {"type": "hook"})[0], 403)
        self.assertEqual(self.req("POST", "/v1/enroll", {"type": "enroll"})[0], 403)  # enrolling is local-only
        self.assertEqual(self.req("POST", "/v1/send", {"type": "attach", "session": "x", "tool": "claude",
                                                        "tmux": "%3"})[1]["error"], "unknown_type")

    def test_errors_are_json_400(self):
        s, b = self.req("POST", "/v1/send", {"type": "message", "text": "x", "session": "nope"})
        self.assertEqual((s, b["error"]), (400, "unknown_session"))
        self.assertEqual(self.req("POST", "/v1/send", {"v": 9, "type": "ping"})[1]["error"], "unsupported_version")

    def test_unix_socket_needs_no_token_and_carries_hooks(self):
        from hcchannel import client
        from tests.helpers import FakeTmux
        self.hub.tmux = FakeTmux()
        sec = enroll(self.hub, "ux", "codex")
        os.environ["HC_SOCKET"] = self.unix.path
        try:
            r = client.post("/v1/hook", {"type": "hook", "tool": "codex", "session": "ux", "reg": sec, "event": "waiting"})
            bad = client.post("/v1/hook", {"type": "hook", "tool": "codex", "session": "ux", "reg": "x" * 24,
                                           "event": "waiting"})
        finally:
            del os.environ["HC_SOCKET"]
        self.assertTrue(r["ok"])
        self.assertEqual((bad["ok"], bad["error"]), (False, "not_registered"))
        self.assertEqual(oct(os.stat(self.unix.path).st_mode & 0o777), "0o600")

    def test_agent_stream_needs_the_secret_of_that_session(self):
        from hcchannel import client
        from tests.helpers import FakeTmux
        self.hub.tmux = FakeTmux()
        sec = enroll(self.hub, "st")
        before = dict(self.hub.agents)
        for q in ("session=st&reg=" + "z" * 24, "session=other&reg=" + sec, "session=st", "session=st&reg=short"):
            c = client.UnixConn(self.unix.path)
            c.request("GET", "/v1/agent/stream?" + q)
            r = c.getresponse()
            self.assertIn(r.status, (400, 403), q)
            c.close()
        self.assertEqual(self.hub.agents, before)

    def test_sse_starts_with_snapshot_and_streams_events(self):
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        c.request("GET", "/v1/events", headers={"Authorization": "Bearer " + self.token})
        r = c.getresponse()
        self.assertEqual(r.getheader("Content-Type"), "text/event-stream")
        lines = []
        while not lines:
            ln = r.readline().decode()
            if ln.startswith("data: "):
                lines.append(json.loads(ln[6:]))
        self.assertEqual(lines[0]["type"], "snapshot")
        self.hub.publish("state", session="ux", state="working")
        while True:
            ln = r.readline().decode()
            if ln.startswith("data: "):
                ev = json.loads(ln[6:])
                break
        self.assertEqual((ev["type"], ev["state"]), ("state", "working"))
        c.close()

    def test_screen_endpoint_limits_lines_and_needs_tmux(self):
        from tests.helpers import FakeTmux
        self.hub.tmux = FakeTmux({tgt("scr"): "\n".join("row%d" % i for i in range(100))})
        enroll(self.hub, "scr")
        s, b = self.req("GET", "/v1/screen?session=scr&lines=3")
        self.assertEqual((s, b["screen"]), (200, "row97\nrow98\nrow99"))
        self.assertEqual(self.req("GET", "/v1/screen?session=nope")[1]["error"], "unknown_session")

    def test_refuses_non_loopback(self):
        cfg = config.load("/nonexistent")
        cfg["listen"]["host"] = "0.0.0.0"
        with self.assertRaises(SystemExit):
            daemon.serve(cfg, notifier=Notifier({}), token="x")


if __name__ == "__main__":
    unittest.main()
