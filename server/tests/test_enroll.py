"""Registration: a tmux session is a target only after hc-run enrolled it; nothing comes from the caller's environment."""
import io
import os
import unittest
from unittest import mock

from hcchannel import client, menus
from hcchannel.protocol import ProtocolError
from tests.helpers import FakeTmux, enroll, screen, tgt
from tests.test_daemon import make_hub


def code(fn, *a, **kw):
    try:
        fn(*a, **kw)
    except ProtocolError as e:
        return e.code
    return None


class EnrollTests(unittest.TestCase):
    def test_enroll_checks_own_server_name_and_secret_in_the_tmux_environment(self):
        t = FakeTmux()
        hub, _ = make_hub(t)
        msg = {"type": "enroll", "session": "w", "tool": "claude", "sock": "hc", "secret": "s" * 24}
        self.assertEqual(code(hub.enroll, {**msg, "sock": "default"}), "bad_field")        # default server: never
        self.assertEqual(code(hub.enroll, {**msg, "session": "../x"}), "bad_field")
        self.assertEqual(code(hub.enroll, msg), "not_a_harness_session")                  # no such session
        t.envs["=hc-w"] = {}                                                               # session without our secret
        self.assertEqual(code(hub.enroll, msg), "not_a_harness_session")
        t.envs["=hc-w"] = {"HC_SECRET": "x" * 24}                                          # a different secret
        self.assertEqual(code(hub.enroll, msg), "not_a_harness_session")
        self.assertEqual((hub.reg, hub.sessions), ({}, {}))
        t.envs["=hc-w"] = {"HC_SECRET": "s" * 24}
        self.assertTrue(hub.enroll(msg)["ok"])
        self.assertEqual(hub.sessions["w"]["tmux"], "hc-w")
        self.assertEqual(set(t.socks), {"hc"})

    def test_new_hc_run_with_same_name_replaces_the_old_secret(self):
        t = FakeTmux()
        hub, _ = make_hub(t)
        old = enroll(hub, "w")
        new = enroll(hub, "w", secret="n" * 24)       # old session died, hc-run created a new one with a new secret
        self.assertEqual(hub.who(new), "w")
        self.assertEqual(code(hub.who, old), "not_registered")

    def test_same_name_on_another_tmux_server_does_not_replace_a_living_target(self):
        t = FakeTmux()
        hub, _ = make_hub(t)
        old = enroll(hub, "work", sock="hc-a")
        msg = {"type": "enroll", "session": "work", "tool": "claude", "sock": "hc-b", "secret": old}
        self.assertEqual(code(hub.enroll, msg), "already_enrolled")      # old session on hc-a still lives
        self.assertEqual(hub.reg["work"]["sock"], "hc-a")
        t.dead_socks.add("hc-a")                                          # old one is gone: the name is free again
        self.assertEqual(code(hub.enroll, msg), None)
        self.assertEqual(hub.reg["work"]["sock"], "hc-b")

    def test_wrong_or_foreign_secret_is_not_registered(self):
        hub, _ = make_hub()
        a, b = enroll(hub, "a"), enroll(hub, "b")
        for fn, m in ((hub.hook, {"type": "hook", "tool": "claude", "event": "done"}),
                      (hub.agent, {"type": "reply", "session": "a", "text": "x"})):
            self.assertEqual(code(fn, {**m, "reg": "z" * 24}), "not_registered")
        self.assertEqual(code(hub.agent, {"type": "reply", "session": "a", "text": "x", "reg": b}), "not_registered")
        self.assertIsNone(code(hub.agent, {"type": "reply", "session": "a", "text": "x", "reg": a}))
        # the secret names the session; a hook cannot talk about another one
        hub.hook({"type": "hook", "tool": "claude", "event": "working", "session": "b", "reg": a})
        self.assertEqual(hub.sessions["a"]["state"], "working")
        self.assertEqual(hub.sessions["b"]["state"], "idle")

    def test_recover_reenrolls_only_hc_sessions_with_a_secret(self):
        t = FakeTmux()
        hub, _ = make_hub(t)
        t.envs.update({"=hc-r1": {"HC_SECRET": "r" * 24, "HC_TOOL": "codex"}, "=hc-nosecret": {},
                       "=other": {"HC_SECRET": "o" * 24}})
        hub.recover("hc")
        self.assertEqual(sorted(hub.reg), ["r1"])
        self.assertEqual(hub.sessions["r1"]["tool"], "codex")


class IncidentUnitTests(unittest.TestCase):
    """Incident 13.12.2026 at the Hub level: a foreign pane id in a caller's report must not become a target."""

    def test_foreign_pane_reported_by_a_hook_is_ignored_and_nothing_is_typed(self):
        t = FakeTmux({"%5": "foreign session screen"})
        hub, _ = make_hub(t)
        self.assertEqual(code(hub.hook, {"type": "hook", "tool": "claude", "event": "done", "session": "myproject",
                                         "tmux": "%5"}), "missing_field")   # no secret: refused
        self.assertEqual(code(hub.hook, {"type": "hook", "tool": "claude", "event": "done", "session": "myproject",
                                         "tmux": "%5", "reg": "g" * 24}), "not_registered")
        self.assertEqual(code(hub.app, {"type": "attach", "session": "myproject", "tool": "claude", "tmux": "%5"}),
                         "unknown_type")
        self.assertEqual(code(hub.app, {"type": "message", "text": "INJECT"}), "session_required")
        self.assertEqual(code(hub.app, {"type": "key", "session": "myproject", "keys": ["Enter"], "terminal_view": True}),
                         "unknown_session")
        self.assertEqual((t.sent, t.pasted, hub.sessions), ([], [], {}))

    def test_enrolled_session_is_always_addressed_by_its_own_name_not_by_a_pane(self):
        t = FakeTmux({tgt("work"): screen("claude_idle_prompt")})
        hub, _ = make_hub(t)
        sec = enroll(hub, "work")
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "done"})
        hub.app({"type": "message", "text": "hi"})
        hub.app({"type": "key", "session": "work", "keys": ["y"], "terminal_view": True})
        self.assertEqual(([x[0] for x in t.sent], [x[0] for x in t.pasted]), ([tgt("work")] * 2, [tgt("work")]))

    def test_whoami_ignores_tmux_environment_and_cwd(self):
        env = {k: v for k, v in os.environ.items() if k not in ("HC_SESSION", "HC_SECRET")}
        env.update(TMUX_PANE="%5", TMUX="/tmp/tmux-1000/default,1,0", PWD="/tmp/myproject")
        with mock.patch.dict("os.environ", env, clear=True), \
                mock.patch("subprocess.run", side_effect=AssertionError("tmux must not be asked")):
            self.assertEqual(client.whoami(), (None, None))
            os.environ["HC_SESSION"] = "w"
            self.assertEqual(client.whoami(), (None, None))       # name alone is not enough, the secret is
            os.environ["HC_SECRET"] = "s" * 24
            self.assertEqual(client.whoami(), ("w", "s" * 24))


class GuardTests(unittest.TestCase):
    """menus.tmux_run is the only function that starts tmux; it refuses before anything is spawned."""

    def refused(self, *args):
        with mock.patch("subprocess.run", side_effect=AssertionError("tmux was started")):
            with self.assertRaises(menus.TmuxError):
                menus.tmux_run(list(args))

    def test_refuses_default_server_foreign_targets_and_other_commands(self):
        self.refused("capture-pane", "-p", "-t", "hc-x:")                            # no -L: default server
        self.refused("-L", "default", "capture-pane", "-p", "-t", "=hc-x:")        # not an hc* socket
        self.refused("-L", "hc", "send-keys", "-t", "%5", "y")                       # pane id of anything
        self.refused("-L", "hc", "send-keys", "-t", "myproject", "y")              # foreign session name
        self.refused("-L", "hc", "send-keys", "-t", "=myproject:", "y")
        self.refused("-L", "hc", "capture-pane", "-t", "=hc-x:0.0;id")
        self.refused("-L", "hc", "kill-server")                                      # not on the whitelist
        self.refused("-L", "hc", "run-shell", "id")

    def test_every_target_is_checked_and_exactly_one_is_needed(self):
        self.refused("-L", "hc", "send-keys", "-t", "=hc-a:", "-t", "=hc-b:", "Z")             # 2nd -t was not checked
        self.refused("-L", "hc", "send-keys", "-t", "=hc-a:", "-t", "myproject", "Z")
        self.refused("-L", "hc", "send-keys", "-t", "=hc-a:", "x", "-t", "%5")
        self.refused("-L", "hc", "send-keys", "y")                                              # no target: tmux picks one
        self.refused("-L", "hc", "capture-pane", "-p")
        self.refused("-L", "hc", "paste-buffer", "-b", "x")
        self.refused("-L", "hc", "capture-pane", "-t", "=hc-x:\n")                              # trailing newline slips past $

    def test_send_text_strips_control_characters_incl_bracketed_paste_end(self):
        t = FakeTmux()
        evil = "hi\x1b[201~\x1b[A\rEVIL\r\x00\x07\x08\x7f\x85\x9b ü\tTab\nzeile2"
        menus.send_text("p", evil, "Enter", t, lambda s: None)
        (target, pasted), = t.pasted
        self.assertEqual(pasted, "hi[201~[AEVIL ü\tTab\nzeile2")
        self.assertFalse([c for c in pasted if ord(c) < 32 and c not in "\n\t" or 0x7f <= ord(c) <= 0x9f])

    def test_hc_menu_debug_tool_cannot_read_foreign_sessions(self):
        for argv in (["detect", "--session", "myproject"], ["detect", "--session", "hc-x", "--socket", "default"]):
            with mock.patch("subprocess.run", side_effect=AssertionError("tmux was started")), \
                    mock.patch("sys.stderr", io.StringIO()):
                self.assertEqual(menus.main(argv), 2, argv)

    def test_tmux_never_sees_TMUX_or_TMUX_PANE(self):
        seen = {}

        def fake(argv, **kw):
            seen.update(kw["env"])
            return mock.Mock(returncode=0, stdout="")
        with mock.patch.dict("os.environ", {"TMUX": "/tmp/x,1,0", "TMUX_PANE": "%9", "KEEP": "1"}), \
                mock.patch("subprocess.run", fake):
            menus.tmux_run(["-L", "hc", "capture-pane", "-p", "-t", "=hc-x:"])
        self.assertNotIn("TMUX", seen)
        self.assertNotIn("TMUX_PANE", seen)
        self.assertEqual(seen["KEEP"], "1")


if __name__ == "__main__":
    unittest.main()
