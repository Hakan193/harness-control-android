"""Nachzug R2 (second review of the 0.9.5 channel package). A second Claude with the same hooks (`claude -p` from the Bash tool, another Claude in the
window, a teammate) must not end the session of the living main Claude; a session ends only when EVERY process named for it is proven gone.
Also: the journal line of a damaged memory file reaches the journal at the start, one tmux error does not switch the end detection off, a message
without a name drops dead claims, the service checks that a named process is Claude, and the three gaps in the check of "what is Claude" (A1, A2, A3).
Real processes (`sleep` under another program name); the tmux tests run on the tests' own tmux server."""
import contextlib
import io
import json
import os
import queue
import shutil
import signal
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from unittest import mock

from hcchannel import daemon, menus, procs
from tests import helpers
from tests.helpers import FakeTmux, enroll
from tests.test_daemon import make_hub
from tests.test_ende_sicher_095 import GRACE, Base, RealBase, named, spawn

HERE = os.path.dirname(os.path.abspath(__file__))


def start_of(p):
    return procs.read(p.pid)[2]


class SecondClaude(Base):
    """Two living processes with the same hooks: the main Claude (named by its shim) and a second one (named by its hooks)."""

    def setUp(self):
        super().setUp()
        self.main, _ = spawn(self)
        self.register(self.main)
        self.close()                                                # the shim of the main Claude is gone (MCP crash): only claims count
        self.second, _ = spawn(self)
        self.mstart, self.sstart = start_of(self.main), start_of(self.second)   # read while they live
        self.hook("working", cpid=self.second.pid, cstart=self.sstart)

    def by_second(self, event, **kw):
        self.hook(event, cpid=self.second.pid, cstart=self.sstart, **kw)

    def by_main(self, event, **kw):
        self.hook(event, cpid=self.main.pid, cstart=self.mstart, **kw)

    def test_both_are_claimed_not_the_last_one_only(self):
        self.assertEqual(sorted(p for p, _ in self.hub.proc["main"]), sorted([self.main.pid, self.second.pid]))

    def test_the_second_claude_ending_without_a_word_does_not_end_the_session_of_the_living_main(self):    # P2-1
        self.end(self.second)
        self.assertEqual(self.scan_after(3.5), "working")
        self.assertEqual(self.scan_after(3600), "working")

    def test_the_session_ends_when_the_last_named_process_is_gone(self):
        self.end(self.second)
        self.assertEqual(self.scan_after(3.5), "working")
        self.by_main("working")                                     # a sign of life of the main Claude: the grace of the end starts here
        self.end(self.main)
        self.assertEqual(self.scan_after(0), "working")
        self.assertEqual(self.scan_after(3.5), "ended")

    def test_one_gone_and_one_unclear_is_no_proof_the_old_rules_count(self):
        real = procs.gone
        self.end(self.second)
        with mock.patch("hcchannel.procs.gone", side_effect=lambda pid, start: None if pid == self.main.pid else real(pid, start)):
            self.assertEqual(self.scan_after(3.5), "working")
            self.assertEqual(self.scan_after(3600), "working")      # the pane lives, nothing else is sure
            self.die()
            self.assertEqual(self.scan_after(0), "ended")           # the old rule: the pane process is gone

    def test_the_main_claude_ending_while_the_second_lives_is_not_the_end_the_second_ending_is(self):
        self.end(self.main)
        self.assertEqual(self.scan_after(3600), "working")          # decided: a living named process of the session is never a reason
        self.end(self.second)
        self.assertEqual(self.scan_after(0), "ended")               # the last one is gone, and the last sign of life was long ago

    def test_session_end_of_the_second_claude_removes_its_claim_only(self):    # Altbestand: SessionEnd of a second process
        self.by_second("ended")
        self.assertEqual(self.state(), "working")
        self.assertEqual([p for p, _ in self.hub.proc["main"]], [self.main.pid])
        self.end(self.second)
        self.assertEqual(self.scan_after(3600), "working")

    def test_the_normal_exit_of_the_only_claude_is_ended_at_once(self):
        self.end(self.second)
        self.by_main("ended")
        self.assertEqual(self.state(), "ended")

    def test_session_end_of_the_main_claude_while_a_second_lives_keeps_the_state_and_the_second_decides(self):
        self.by_main("ended")
        self.assertEqual(self.state(), "working")
        self.assertEqual([p for p, _ in self.hub.proc["main"]], [self.second.pid])
        self.end(self.second)
        self.assertEqual(self.scan_after(0), "working")
        self.assertEqual(self.scan_after(3.5), "ended")

    def test_session_end_without_a_name_while_named_processes_live_goes_on(self):    # R3 P3-1: was "ended as before"; without any claim it still is (test_nachzug_r3)
        self.hook("ended")
        self.assertEqual(self.state(), "working")

    def test_session_end_of_a_dead_claim_with_nothing_else_alive_is_ended(self):
        self.end(self.main)
        self.end(self.second)
        self.by_main("ended")
        self.assertEqual(self.state(), "ended")

    def test_dead_claims_are_dropped_when_a_new_one_comes(self):
        self.end(self.main)
        self.end(self.second)
        p, _ = spawn(self)
        self.hook("start", cpid=p.pid, cstart=start_of(p))
        self.assertEqual(self.hub.proc["main"], [(p.pid, start_of(p))])

    def test_the_claims_of_a_session_are_a_small_bounded_set(self):
        for _ in range(daemon.Hub.MAX_CLAIMS + 5):
            p, _ = spawn(self)
            self.hook("working", cpid=p.pid, cstart=start_of(p))
        self.assertEqual(len(self.hub.proc["main"]), daemon.Hub.MAX_CLAIMS)
        self.assertEqual(self.hub.proc["main"][-1][0], p.pid)       # the newest is kept

    def test_the_same_process_naming_itself_again_is_one_claim(self):
        for _ in range(4):
            self.by_second("working")
        self.assertEqual(len(self.hub.proc["main"]), 2)

    def test_the_session_of_another_name_is_not_touched(self):
        sec2 = enroll(self.hub, "other")
        self.hub.stream_opened("other", queue.Queue())
        self.hook("working", name="other", sec=sec2)
        self.end(self.second)
        self.end(self.main)
        self.scan_after(3.5)
        self.assertEqual(self.state(), "ended")
        self.assertEqual(self.state("other"), "working")

    def test_a_restart_in_the_same_pane_after_the_end_names_the_new_process(self):
        self.by_main("ended")
        self.end(self.second)
        self.assertEqual(self.scan_after(3.5), "ended")
        p, _ = spawn(self)
        self.hook("start", cpid=p.pid, cstart=start_of(p))
        self.assertEqual(self.scan_after(3600), "waiting")
        self.assertEqual(self.hub.proc["main"], [(p.pid, start_of(p))])


class NoNameTests(Base):
    def test_a_dead_claim_does_not_end_a_living_successor_that_names_nothing(self):    # P3-2
        a, _ = spawn(self)
        self.hook("working", cpid=a.pid, cstart=start_of(a))
        self.close()
        self.end(a)
        self.clock[0] += 1
        self.hook("working")                                        # the successor cannot name itself (no cpid)
        for _ in range(6):
            self.assertIn(self.scan_after(1), ("working",))
        self.assertNotIn("main", self.hub.proc)

    def test_a_living_claim_stays_when_a_message_names_nothing(self):
        a, _ = spawn(self)
        self.hook("working", cpid=a.pid, cstart=start_of(a))
        self.hook("working")
        self.assertEqual(self.hub.proc["main"], [(a.pid, start_of(a))])

    def test_the_old_rule_holds_for_the_unnamed_successor(self):
        a, _ = spawn(self)
        self.hook("working", cpid=a.pid, cstart=start_of(a))
        self.close()
        self.end(a)
        self.hook("working")
        self.die()
        self.assertEqual(self.scan_after(10), "working")
        self.assertEqual(self.scan_after(21), "ended")


class VerifyIsClaudeTests(Base):
    def test_a_process_that_is_not_claude_is_not_taken_as_the_process_of_the_session(self):    # P3-1
        p, _ = spawn(self, name="sleep")
        self.hook("working", cpid=p.pid, cstart=start_of(p))
        self.assertNotIn("main", self.hub.proc)
        r = self.hub.agent({"type": "register", "session": "main", "reg": self.sec, "tool": "claude", "cwd": "/x",
                            "cpid": p.pid, "cstart": start_of(p)})
        self.assertTrue(r["ok"])
        self.assertNotIn("main", self.hub.proc)

    def test_the_service_itself_the_parent_shell_and_a_start_script_are_not_taken(self):
        for pid in (os.getpid(), os.getppid()):
            self.hook("working", cpid=pid, cstart=procs.read(pid)[2])
            self.assertNotIn("main", self.hub.proc, pid)

    def test_verify_wants_claude(self):
        c, _ = spawn(self)
        s, _ = spawn(self, name="sleep")
        self.assertTrue(procs.verify(c.pid, start_of(c)))
        self.assertFalse(procs.verify(s.pid, start_of(s)))

    def test_a_living_process_that_is_not_claude_is_no_reason_to_wait(self):
        s, _ = spawn(self, name="sleep")
        self.hook("working", cpid=s.pid, cstart=start_of(s))
        self.close()
        self.die()
        self.assertEqual(self.scan_after(10), "working")
        self.assertEqual(self.scan_after(21), "ended")              # not named: the old rule, the living `sleep` is no reason to wait


class ClaudeNameTests(unittest.TestCase):
    """A1, A2, A3 of the review: what counts as Claude Code."""

    def test_a1_the_native_install_folder_counts_by_the_program_path(self):
        d = tempfile.mkdtemp(prefix="hc-test-cn-")
        self.addCleanup(shutil.rmtree, d, True)
        os.makedirs(os.path.join(d, "claude", "versions"))
        exe = os.path.join(d, "claude", "versions", "2.1.99")        # the process name of the native version is its version number
        shutil.copy(shutil.which("sleep"), exe)
        other = os.path.join(d, "other", "2.1.99")
        os.makedirs(os.path.dirname(other))
        shutil.copy(shutil.which("sleep"), other)
        p = named("2.1.99", exe)
        q = named("2.1.99", other)
        self.addCleanup(lambda: (p.kill(), p.wait(), q.kill(), q.wait()))
        self.assertTrue(procs._is_claude(p.pid))
        self.assertFalse(procs._is_claude(q.pid))
        self.assertEqual(procs.claude_above(p.pid), (p.pid, start_of(p)))

    def test_a2_a_script_whose_name_only_starts_with_claude_is_not_claude(self):
        for name in ("claude-smart-resume.sh", "claudette", "claude.sh", "my-claude", "Claude"):
            p = named(name)
            self.addCleanup(lambda p=p: (p.kill(), p.wait()))
            self.assertFalse(procs._is_claude(p.pid), name)
        p = named("claude")
        self.addCleanup(lambda: (p.kill(), p.wait()))
        self.assertTrue(procs._is_claude(p.pid))

    def test_a3_a_claude_of_another_user_is_not_found_above_a_child(self):
        p = named("claude")
        self.addCleanup(lambda: (p.kill(), p.wait()))
        self.assertEqual(procs.claude_above(p.pid), (p.pid, start_of(p)))
        with mock.patch("hcchannel.procs.os.getuid", return_value=os.getuid() + 1):
            self.assertIsNone(procs.claude_above(p.pid))

    def test_a3_a_claude_that_is_a_zombie_is_not_found(self):
        p = named("claude")
        self.addCleanup(lambda: (p.kill(), p.wait()))
        os.kill(p.pid, signal.SIGKILL)
        end = time.time() + 5
        while procs.read(p.pid)[0] != "Z" and time.time() < end:
            time.sleep(0.02)
        self.assertIsNone(procs.claude_above(p.pid))


class Flaky(FakeTmux):
    """A tmux whose capture-pane / show-environment fail while `fail` is set."""
    fail = False
    fail_env = False

    def __call__(self, args, input=None, timeout=5):
        if self.fail and "capture-pane" in args:
            raise menus.TmuxError("timeout")
        if self.fail_env and "show-environment" in args:
            raise menus.TmuxError("timeout")
        return super().__call__(args, input, timeout)


class TmuxHiccupTests(unittest.TestCase):
    def setUp(self):
        self.t = Flaky()
        self.hub, _ = make_hub(self.t)
        self.clock = [1000.0]
        self.hub.now = lambda: self.clock[0]
        self.sec = enroll(self.hub, "main")
        self.hub.stream_opened("main", queue.Queue())
        self.p, _ = spawn(self)
        self.hub.hook({"type": "hook", "tool": "claude", "reg": self.sec, "event": "working", "cpid": self.p.pid, "cstart": start_of(self.p)})
        self.hub.agents.pop("main")                                  # the shim is gone

    def state(self):
        return self.hub.sessions["main"]["state"]

    def scan(self, seconds):
        self.clock[0] += seconds
        self.hub.scan_once()

    def hiccup(self):
        self.t.fail = True
        self.hub.scan_once()
        self.t.fail = False

    def test_one_tmux_error_does_not_switch_off_the_end_detection(self):    # P2-3
        self.hiccup()
        self.assertIsNone(self.hub.sessions["main"]["tmux"])
        self.t.fail = True                                           # tmux stays broken the whole time
        self.p.kill()
        self.p.wait()
        self.scan(1)
        self.assertEqual(self.state(), "working")
        self.scan(3.5)
        self.assertEqual(self.state(), "ended")

    def test_a_living_process_is_never_ended_without_tmux(self):
        self.hiccup()
        for _ in range(3):
            self.scan(3600)
        self.assertEqual(self.state(), "working")

    def test_the_session_gets_its_tmux_back_after_the_hiccup(self):
        self.hiccup()
        self.assertIsNone(self.hub.sessions["main"]["tmux"])
        self.scan(1)
        self.assertEqual(self.hub.sessions["main"]["tmux"], "hc-main")

    def test_it_is_not_given_back_while_tmux_cannot_answer(self):
        self.hiccup()
        self.t.fail_env = True
        self.scan(1)
        self.assertIsNone(self.hub.sessions["main"]["tmux"])

    def test_it_is_not_given_back_to_a_tmux_session_with_another_secret(self):
        self.hiccup()
        self.t.envs["=hc-main"]["HC_SECRET"] = "x" * 40               # the name now belongs to another tmux session
        self.scan(1)
        self.assertIsNone(self.hub.sessions["main"]["tmux"])

    def test_it_is_not_given_back_when_the_tmux_session_is_gone(self):
        self.hiccup()
        self.t.envs.pop("=hc-main")
        self.scan(1)
        self.assertIsNone(self.hub.sessions["main"]["tmux"])

    def test_an_ended_session_without_tmux_is_not_asked_again(self):
        self.hiccup()
        self.hub._ended("main")
        calls = len(self.t.socks)
        self.scan(1)
        self.assertIsNone(self.hub.sessions["main"]["tmux"])
        self.assertEqual(len(self.t.socks), calls)                   # no call to tmux for it at all

    def test_a_session_that_was_never_enrolled_has_no_tmux_to_get_back(self):
        self.hub.hook({"type": "hook", "tool": "claude", "reg": self.sec, "event": "working"})
        self.hub.reg.pop("main")
        self.hiccup()
        self.scan(1)
        self.assertIsNone(self.hub.sessions["main"]["tmux"])

    def test_the_journal_is_not_flooded_by_the_watch_of_a_session_without_tmux(self):
        self.hiccup()
        n = len(self.hub.ring)
        for _ in range(5):
            self.scan(1)
        self.assertLessEqual(len(self.hub.ring) - n, 1)              # at most the one event that gives the tmux back


class StartJournalTests(unittest.TestCase):
    def test_a_damaged_memory_file_is_reported_in_the_journal_of_the_start(self):    # P2-2
        tmp = os.path.realpath(tempfile.mkdtemp(prefix="hc-test-sj-"))
        self.addCleanup(shutil.rmtree, tmp, True)
        os.makedirs(os.path.join(tmp, "state", "outbox"), mode=0o700)
        with open(os.path.join(tmp, "state", "outbox", "recent.json"), "w") as f:
            f.write('{"entries":' + "[" * 100000 + "]" * 100000 + "}")
        os.chmod(os.path.join(tmp, "state", "outbox", "recent.json"), 0o600)
        cfgfile = os.path.join(tmp, "channel.json")
        with open(cfgfile, "w") as f:
            json.dump({"listen": {"port": 0}, "unix": os.path.join(tmp, "run", "c.sock"), "files": {"dir": os.path.join(tmp, "state")},
                       "token_file": os.path.join(tmp, "token"), "tmux_socket": "hc-test-sj-%d" % os.getpid(),
                       "usage": {"enabled": False}}, f)
        err = io.StringIO()
        stops = []
        real = daemon.serve

        def keep(*a, **k):
            r = real(*a, **k)
            stops.append(r)
            return r
        with mock.patch.object(daemon, "serve", keep), mock.patch.object(daemon.time, "sleep", side_effect=KeyboardInterrupt), \
                contextlib.redirect_stderr(err):
            self.assertEqual(daemon.main(["run", "--config", cfgfile]), 0)
        for _, tcp, unix, _, _ in stops:
            for s in (tcp, unix):
                s.server_close()
        lines = err.getvalue().splitlines()
        self.assertTrue(any(l.startswith("hc-channeld: recent_ignored") for l in lines), lines)


class RealSecondClaude(RealBase):
    """The review's reproduction (e2): the main Claude lost its shim, a second Claude with the same hooks runs and ends without SessionEnd."""

    def second(self, hold, *events):
        link = os.path.join(self.tmp, "claude")
        return subprocess.Popen([link, os.path.join(HERE, "claude_p_fake.py"), self.name, self.sec, self.hub.cfg["unix"], str(hold), *events])

    def test_a_claude_p_that_ends_without_session_end_does_not_end_the_main_session(self):
        self.start()
        main = self.claude_pid()
        self.ctl_do("killshim")
        self.wait(lambda: not self.hub.agents.get(self.name), "the shim did not go")
        self.assertEqual(self.second(0, "UserPromptSubmit", "Stop").wait(20), 0)
        self.assertEqual(sorted(p for p, _ in self.hub.proc[self.name]).count(main), 1)
        t = self.scan_until("ended", GRACE + 3)
        self.assertGreaterEqual(t, GRACE + 3)
        self.assertNotEqual(self.state(), "ended")
        self.assertIsNotNone(procs.read(main))

    def test_the_session_ends_after_the_last_of_both_is_gone(self):
        self.start()
        main = self.claude_pid()
        self.ctl_do("killshim")
        self.wait(lambda: not self.hub.agents.get(self.name), "the shim did not go")
        sec = self.second(30, "UserPromptSubmit")
        self.addCleanup(lambda: (sec.kill(), sec.wait()))
        self.wait(lambda: len(self.hub.proc[self.name]) == 2, "the second one was not named")
        self.ctl_do("exit")
        self.wait_gone(main)
        t = self.scan_until("ended", GRACE + 3)
        self.assertGreaterEqual(t, GRACE + 3)                        # the second lives: nothing ends
        self.assertNotEqual(self.state(), "ended")
        sec.kill()
        sec.wait()
        t = self.scan_until("ended", 15)
        self.assertEqual(self.state(), "ended")
        self.assertLess(t, GRACE + 3)


if __name__ == "__main__":
    unittest.main()
