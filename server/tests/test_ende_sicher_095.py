"""Ende sicher erkennen: Claude Code runs in a shell or a start script inside the tmux pane. When it ends without SessionEnd, the pane lives on and
the old signs (pane dead, pane process gone) say nothing. The shim (hc-mcp) and the hooks are children of Claude Code: they name its process
(pid + start time from /proc), the service verifies it, and ends the session when that process is gone, no shim stream is open and a short
grace is over. A process that lives is never a reason. Real processes; the tmux tests run on the tests' own tmux server."""
import json
import os
import queue
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import unittest
from unittest import mock

from hcchannel import daemon, procs
from tests import helpers
from tests import test_repeat_095 as R
from tests.helpers import FakeTmux, enroll
from tests.test_daemon import make_hub

PY = os.path.realpath(sys.executable)
HERE = os.path.dirname(os.path.abspath(__file__))
GRACE = daemon.Hub.PROOF_GONE_SECONDS if hasattr(daemon.Hub, "PROOF_GONE_SECONDS") else 3


def named(argv0, exe=None):
    """`sleep` started under the program name argv0 (like Claude Code is). Popen returns when the exec has happened, but /proc/<pid>/cmdline
    still shows the old arguments for a moment after it: wait until it shows the new name."""
    p = subprocess.Popen([argv0, "300"], executable=exe or shutil.which("sleep"))
    end = time.time() + 5
    while time.time() < end and open("/proc/%d/cmdline" % p.pid, "rb").read().split(b"\0")[0] != argv0.encode():
        time.sleep(0.005)
    return p


def spawn(test, name="claude"):
    p = named(name)
    test.addCleanup(lambda: (p.kill(), p.wait()))
    return p, procs.read(p.pid)[2]


class ProcsTests(unittest.TestCase):
    def test_a_live_process_is_verified_and_not_gone(self):
        p, start = spawn(self)
        self.assertTrue(procs.verify(p.pid, start))
        self.assertIs(procs.gone(p.pid, start), False)

    def test_an_ended_process_is_gone_and_no_longer_verified(self):
        p, start = spawn(self)
        p.kill()
        p.wait()
        self.assertIs(procs.gone(p.pid, start), True)
        self.assertFalse(procs.verify(p.pid, start))

    def test_a_zombie_is_gone(self):
        p, start = spawn(self)
        os.kill(p.pid, signal.SIGKILL)
        end = time.time() + 5
        while procs.read(p.pid)[0] != "Z" and time.time() < end:
            time.sleep(0.02)
        self.assertEqual(procs.read(p.pid)[0], "Z")
        self.assertIs(procs.gone(p.pid, start), True)
        self.assertFalse(procs.verify(p.pid, start))

    def test_a_pid_that_another_process_got_is_gone_by_its_start_time(self):
        p, start = spawn(self)
        self.assertIs(procs.gone(p.pid, start + 1), True)
        self.assertFalse(procs.verify(p.pid, start + 1))

    def test_nothing_is_gone_when_there_is_no_proc(self):
        with mock.patch("hcchannel.procs.os.path.exists", return_value=False):
            self.assertIsNone(procs.gone(2 ** 22 - 5, 1))
            self.assertFalse(procs.verify(2 ** 22 - 5, 1))

    def test_a_process_of_another_user_is_not_verified(self):
        p, start = spawn(self)
        with mock.patch("hcchannel.procs.os.getuid", return_value=os.getuid() + 1):
            self.assertFalse(procs.verify(p.pid, start))

    @unittest.skipIf(os.getuid() == 0, "root owns pid 1")
    def test_pid_1_is_not_verified(self):
        self.assertFalse(procs.verify(1, procs.read(1)[2]))

    def test_numbers_from_the_other_side_must_be_whole_numbers_in_range(self):
        self.assertEqual(procs.valid(1234, 99), (1234, 99))
        for pid, start in ((0, 5), (1, 5), (-3, 5), (2 ** 22 + 1, 5), ("12", 5), (True, 5), (12.0, 5), (None, 5), (12, 0), (12, -1),
                           (12, "x"), (12, True), (12, 2 ** 62), (12, None)):
            self.assertIsNone(procs.valid(pid, start), (pid, start))
        self.assertEqual(procs.valid(2 ** 22, 1), (2 ** 22, 1))   # the largest pid_max of Linux itself is a pid


class Base(unittest.TestCase):
    def setUp(self):
        self.t = FakeTmux()
        self.hub, _ = make_hub(self.t)
        self.clock = [1000.0]
        self.hub.now = lambda: self.clock[0]
        self.sec = enroll(self.hub, "main")
        self.q = queue.Queue()
        self.hub.stream_opened("main", self.q)
        self.hook("working")

    def hook(self, event, name="main", sec=None, tool="claude", **kw):
        self.hub.hook({"type": "hook", "tool": tool, "reg": sec or self.sec, "event": event, **kw})

    def register(self, p, start=None, name="main", sec=None, **kw):
        return self.hub.agent({"type": "register", "session": name, "reg": sec or self.sec, "tool": "claude", "cwd": "/x",
                               "cpid": p.pid, "cstart": procs.read(p.pid)[2] if start is None else start, **kw})

    def state(self, name="main"):
        return self.hub.sessions[name]["state"]

    def scan_after(self, seconds, name="main"):
        self.clock[0] += seconds
        self.hub.scan_once()
        return self.state(name)

    def close(self):
        if self.hub.agents.get("main"):
            self.hub.stream_closed("main", self.hub.agents["main"])

    def die(self, name="main"):
        self.t.panes["=hc-%s:" % name] = "1 4242"

    def end(self, p):
        p.kill()
        p.wait()


class ClaimTests(Base):
    def test_a_dead_claude_in_a_living_pane_is_ended_after_the_short_grace_not_before(self):
        p, _ = spawn(self)
        self.register(p)
        self.close()
        self.end(p)
        self.assertEqual(self.scan_after(0), "working")
        self.assertEqual(self.scan_after(3), "working")            # exactly 3 s: not yet
        self.assertEqual(self.scan_after(0.5), "ended")

    def test_the_old_30_seconds_still_count_when_nothing_names_the_process(self):
        self.close()
        self.die()
        self.assertEqual(self.scan_after(10), "working")
        self.assertEqual(self.scan_after(21), "ended")

    def test_a_claude_that_lives_is_never_ended_whatever_the_state_the_time_or_tmux_says(self):
        p, _ = spawn(self)
        self.register(p)
        self.close()
        self.die()                                                  # tmux says the pane is dead: the named process lives, that wins
        for event, want in (("working", "working"), ("done", "done"), ("ready", "waiting")):
            self.hook(event, text="ok")
            self.assertEqual(self.scan_after(3600), want, event)

    def test_a_crashed_shim_with_a_living_claude_is_not_the_end(self):
        p, _ = spawn(self)
        self.register(p)
        self.close()
        self.assertEqual(self.scan_after(3600), "working")

    def test_an_open_shim_stream_is_never_ended(self):
        p, _ = spawn(self)
        self.register(p)
        self.end(p)
        self.assertEqual(self.scan_after(3600), "working")

    def test_a_zombie_claude_is_ended(self):
        p, _ = spawn(self)
        self.register(p)
        self.close()
        os.kill(p.pid, signal.SIGKILL)
        end = time.time() + 5
        while procs.read(p.pid)[0] != "Z" and time.time() < end:
            time.sleep(0.02)
        self.assertEqual(self.scan_after(3.5), "ended")

    def test_a_pid_that_another_process_got_ends_the_session(self):
        p, _ = spawn(self)
        self.register(p)
        self.close()
        self.hub.proc["main"] = [(p.pid, self.hub.proc["main"][-1][1] + 1)]   # as if the pid had been given to a later process
        self.assertEqual(self.scan_after(3.5), "ended")

    def test_a_crash_while_waiting_or_done_is_ended_too(self):
        for event, want in (("done", "done"), ("ready", "waiting")):
            p, _ = spawn(self)
            self.register(p)
            self.hook(event, text="ok")
            self.assertEqual(self.state(), want)
            self.close()
            self.end(p)
            self.assertEqual(self.scan_after(3.5), "ended", event)
            self.hook("working")
            self.hub.stream_opened("main", self.q)

    def test_the_grace_counts_from_the_last_sign_of_life(self):
        p, _ = spawn(self)
        self.register(p)
        self.close()
        self.clock[0] += 2
        self.hook("working", cpid=p.pid, cstart=procs.read(p.pid)[2])   # a hook 2 s after closing (named: a hook that names nothing drops a dead claim, R2 P3-2)
        self.end(p)
        self.assertEqual(self.scan_after(3), "working")
        self.assertEqual(self.scan_after(0.5), "ended")

    def test_no_signal_but_0_is_ever_sent(self):
        p, _ = spawn(self)
        with mock.patch("os.kill", wraps=os.kill) as k:
            self.register(p)
            self.close()
            self.scan_after(1)
            self.hook("working", cpid=p.pid, cstart=procs.read(p.pid)[2])
            self.scan_after(5)
        self.end(p)
        with mock.patch("os.kill", wraps=os.kill) as k2:
            self.assertEqual(self.scan_after(5), "ended")
        self.assertEqual([c for c in k.call_args_list + k2.call_args_list if c.args[1] != 0], [])


class RestartTests(Base):
    def test_claude_started_again_in_the_pane_is_not_ended_by_the_old_process(self):
        p1, _ = spawn(self)
        self.register(p1)
        self.end(p1)                                                # /exit, the script starts Claude again
        p2, _ = spawn(self)
        self.hub.stream_opened("main", queue.Queue())
        self.register(p2)
        self.assertEqual(self.hub.proc["main"][-1][0], p2.pid)
        self.assertEqual(self.scan_after(3600), "working")
        self.close()                                                # its shim crashes: it lives, so nothing ends
        self.assertEqual(self.scan_after(3600), "working")

    def test_a_restart_without_the_mcp_server_is_named_by_its_hooks(self):
        p1, _ = spawn(self)
        self.hook("working", cpid=p1.pid, cstart=procs.read(p1.pid)[2])
        self.close()
        self.end(p1)
        p2, _ = spawn(self)
        self.hook("start", cpid=p2.pid, cstart=procs.read(p2.pid)[2])
        self.assertEqual(self.scan_after(3600), "waiting")

    def test_a_late_message_of_the_dead_old_process_does_not_replace_the_living_new_one(self):
        p1, s1 = spawn(self)
        p2, _ = spawn(self)
        self.register(p2)
        self.end(p1)
        self.hook("working", cpid=p1.pid, cstart=s1)
        self.assertEqual(self.hub.proc["main"][-1][0], p2.pid)

    def test_a_service_restart_forgets_the_process_and_the_old_rule_holds_until_the_shim_names_it_again(self):
        p, _ = spawn(self)
        self.register(p)
        hub2, _ = make_hub(self.t)
        hub2.now = lambda: self.clock[0]
        sec = enroll(hub2, "main")
        hub2.stream_opened("main", queue.Queue())
        self.assertNotIn("main", hub2.proc)
        hub2.agents.pop("main")
        self.clock[0] += 3600
        hub2.scan_once()
        self.assertEqual(hub2.sessions["main"]["state"], "idle")    # the pane lives: nothing is sure, nothing ends
        hub2.agent({"type": "register", "session": "main", "reg": sec, "tool": "claude", "cwd": "/x",
                    "cpid": p.pid, "cstart": procs.read(p.pid)[2]})
        self.assertEqual(hub2.proc["main"][-1][0], p.pid)

    def test_known_limit_claude_that_ends_while_the_service_is_off_stays_unseen_in_a_living_pane(self):
        hub2, _ = make_hub(self.t)
        hub2.now = lambda: self.clock[0]
        enroll(hub2, "main")
        self.clock[0] += 3600
        hub2.scan_once()
        self.assertEqual(hub2.sessions["main"]["state"], "idle")

    def test_enrolling_again_and_forgetting_drop_the_process(self):
        p, _ = spawn(self)
        self.register(p)
        enroll(self.hub, "main", secret=self.sec)
        self.assertNotIn("main", self.hub.proc)
        self.register(p)
        self.hub._forget("main")
        self.assertNotIn("main", self.hub.proc)

    def test_two_sessions_in_one_folder_end_independently(self):
        sec2 = enroll(self.hub, "other")
        self.hub.stream_opened("other", queue.Queue())
        a, _ = spawn(self)
        b, _ = spawn(self)
        self.register(a)
        self.register(b, name="other", sec=sec2)
        self.close()
        self.hub.stream_closed("other", self.hub.agents["other"])
        self.end(a)
        self.hook("working", name="other", sec=sec2)
        self.assertEqual(self.scan_after(3.5, "main"), "ended")
        self.assertEqual(self.state("other"), "working")


class TrustTests(Base):
    def test_numbers_that_are_not_a_pid_and_a_start_time_are_dropped_and_the_message_still_works(self):
        p, start = spawn(self)
        for pid, st in ((0, 5), (1, 5), (-3, 5), (2 ** 22 + 1, 5), ("12", 5), (True, 5), (12.5, 5), (None, 5),
                        (p.pid, 0), (p.pid, -1), (p.pid, "x"), (p.pid, True), (p.pid, None)):
            r = self.hub.agent({"type": "register", "session": "main", "reg": self.sec, "tool": "claude", "cwd": "/x", "cpid": pid, "cstart": st})
            self.assertTrue(r["ok"])
            self.assertNotIn("main", self.hub.proc, (pid, st))

    def test_a_process_that_does_not_exist_or_has_another_start_time_is_not_taken(self):
        p, start = spawn(self)
        self.register(p, start=start + 1)
        self.assertNotIn("main", self.hub.proc)
        q, qs = spawn(self)
        self.end(q)
        self.register(q, start=qs)
        self.assertNotIn("main", self.hub.proc)

    def test_a_process_of_another_user_is_not_taken(self):
        p, _ = spawn(self)
        with mock.patch("hcchannel.procs.os.getuid", return_value=os.getuid() + 1):
            self.register(p)
        self.assertNotIn("main", self.hub.proc)

    def test_a_hook_with_bad_numbers_is_still_a_hook(self):
        self.hook("done", text="ok", cpid="x", cstart=[1])
        self.assertEqual(self.state(), "done")
        self.assertNotIn("main", self.hub.proc)

    def test_other_tools_are_never_named_by_a_process(self):
        sec = enroll(self.hub, "cx", tool="codex")
        p, start = spawn(self)
        self.hook("working", name="cx", sec=sec, tool="codex", cpid=p.pid, cstart=start)
        self.assertNotIn("cx", self.hub.proc)
        self.hub.stream_opened("cx", queue.Queue())
        self.hub.stream_closed("cx", self.hub.agents["cx"])
        self.end(p)
        self.assertEqual(self.scan_after(3600, "cx"), "working")

    def test_an_old_shim_without_the_fields_and_an_old_hook_work_as_before(self):
        r = self.hub.agent({"type": "register", "session": "main", "reg": self.sec, "tool": "claude", "cwd": "/x", "channels": True})
        self.assertTrue(r["ok"])
        self.hook("done", text="ok")
        self.assertNotIn("main", self.hub.proc)
        self.close()
        self.die()
        self.assertEqual(self.scan_after(31), "ended")


class SideTests(unittest.TestCase):
    def test_hook_and_shim_say_the_process_of_their_claude_parent_and_nothing_else(self):
        from hcchannel import hook, mcp_shim
        posts = []
        with mock.patch("hcchannel.procs.fields", return_value={"cpid": 4242, "cstart": 99}), \
                mock.patch("hcchannel.client.whoami", return_value=("main", "s" * 20)), \
                mock.patch("hcchannel.client.post", side_effect=lambda path, msg, **k: posts.append(msg) or {"ok": True}), \
                mock.patch("sys.stdin", mock.Mock(isatty=lambda: False, read=lambda: json.dumps({"hook_event_name": "UserPromptSubmit"}))):
            hook.main(["claude"])
        self.assertEqual([(m["cpid"], m["cstart"]) for m in posts], [(4242, 99)])

    def test_other_tools_send_no_process(self):
        from hcchannel import hook
        posts = []
        with mock.patch("hcchannel.procs.fields", return_value={"cpid": 4242, "cstart": 99}), \
                mock.patch("hcchannel.client.whoami", return_value=("main", "s" * 20)), \
                mock.patch("hcchannel.client.post", side_effect=lambda path, msg, **k: posts.append(msg) or {"ok": True}), \
                mock.patch("sys.stdin", mock.Mock(isatty=lambda: False, read=lambda: json.dumps({"hook_event_name": "UserPromptSubmit"}))):
            hook.main(["codex"])
        self.assertEqual(len(posts), 1)
        self.assertNotIn("cpid", posts[0])


class RealBase(unittest.TestCase):
    """Claude's stand-in `claude` in a living shell (`sh -c "claude ...; sleep 300"`) inside a pane of the tests' own tmux server."""
    n = 0

    def start(self, mode="direct", program="claude"):
        RealBase.n += 1
        self.tmp = os.path.realpath(tempfile.mkdtemp(prefix="hc-test-end-"))
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.h = R.HttpBase.make(self)
        self.hub = self.h.hub
        self.hub._forget("main")   # the listener's own session is not a tmux session of this test
        self.name = "test-end%d-%d" % (os.getpid(), RealBase.n)
        self.sec = enroll(self.hub, self.name)
        self.hub.tmux = lambda args, input=None, timeout=5: helpers.run(args[2:], input, timeout)
        link = os.path.join(self.tmp, "claude")
        os.symlink(PY, link)
        self.ctl = os.path.join(self.tmp, "ctl")
        sock = self.hub.cfg["unix"]
        prog = link if program == "claude" else PY
        cmd = "%s %s %s %s %s %s %s; sleep 300" % (prog, os.path.join(HERE, "claude_fake.py"), self.name, self.sec, sock, self.ctl, mode)
        r = subprocess.run(["tmux", "-L", helpers.SOCK, "new-session", "-d", "-s", "hc-" + self.name, "-x", "110", "-y", "40", "sh", "-c", cmd],
                           capture_output=True, env=helpers.clean_env())
        self.assertEqual(r.returncode, 0, r.stderr)
        self.addCleanup(lambda: helpers.tmux("kill-session", "-t", "=hc-" + self.name))
        self.wait(lambda: self.hub.agents.get(self.name), "the shim never connected")
        self.hub.hook({"type": "hook", "tool": "claude", "reg": self.sec, "event": "working"})
        self.assertEqual(self.state(), "working")

    def state(self):
        return self.hub.sessions[self.name]["state"]

    def wait(self, cond, why, t=8):
        end = time.time() + t
        while time.time() < end:
            if cond():
                return
            time.sleep(0.05)
        self.fail(why)

    def ctl_do(self, what, text=""):
        with open(self.ctl + "." + what, "w") as f:
            f.write(text)

    def scan_until(self, state, t):
        """Scans like the watcher does (every 0.1 s) until the state is `state` or `t` seconds are over; seconds it took."""
        t0 = time.time()
        while time.time() - t0 < t:
            self.hub.scan_once()
            if self.state() == state:
                break
            time.sleep(0.1)
        return time.time() - t0

    def claude_pid(self):
        self.wait(lambda: os.path.exists(self.ctl + ".pid") and os.path.getsize(self.ctl + ".pid"), "no pid of the stand-in")
        with open(self.ctl + ".pid") as f:
            return int(f.read())

    def wait_gone(self, pid):
        self.wait(lambda: procs.read(pid) is None, "the stand-in did not end")
        return time.time()


class RealEndTests(RealBase):
    def test_exit_in_a_living_shell_is_seen_and_how_fast(self):
        self.start()
        pid = self.claude_pid()
        self.assertEqual(open("/proc/%d/cmdline" % pid, "rb").read().split(b"\0")[0], os.path.join(self.tmp, "claude").encode())
        self.ctl_do("exit")
        t0 = self.wait_gone(pid)
        self.scan_until("ended", 15)
        took = time.time() - t0
        print("\nmeasured: /exit in a living shell -> ended after %.2f s" % took, file=sys.stderr)
        self.assertEqual(self.state(), "ended")
        self.assertLess(took, GRACE + 3)

    def test_the_shim_names_the_claude_process_not_a_shell_and_not_itself(self):
        self.start()
        pid = self.claude_pid()
        self.assertEqual(self.hub.proc[self.name], [(pid, procs.read(pid)[2])])

    def test_kill_9_of_claude_is_seen(self):
        self.start()
        t0 = time.time()
        os.kill(self.claude_pid(), signal.SIGKILL)
        self.scan_until("ended", 15)
        took = time.time() - t0
        print("\nmeasured: kill -9 of claude -> ended after %.2f s" % took, file=sys.stderr)
        self.assertEqual(self.state(), "ended")
        self.assertLess(took, GRACE + 3)

    def test_a_shell_between_claude_and_its_shim_does_not_hide_claude(self):
        self.start(mode="shell")
        pid = self.claude_pid()
        self.assertEqual(self.hub.proc[self.name][-1][0], pid)
        self.ctl_do("exit")
        self.assertLess(self.scan_until("ended", 15), GRACE + 3 + 1)
        self.assertEqual(self.state(), "ended")

    def test_a_living_claude_is_not_ended(self):
        self.start()
        t = self.scan_until("ended", GRACE + 2)
        self.assertGreaterEqual(t, GRACE + 2)
        self.assertEqual(self.state(), "working")

    def test_a_crashed_mcp_shim_with_a_living_claude_is_not_ended(self):
        self.start()
        self.ctl_do("killshim")
        self.wait(lambda: not self.hub.agents.get(self.name), "the shim did not go")
        t = self.scan_until("ended", GRACE + 3)
        self.assertGreaterEqual(t, GRACE + 3)
        self.assertEqual(self.state(), "working")

    def test_the_hook_names_the_process_by_itself(self):
        self.start()
        pid = self.claude_pid()
        self.hub.proc.pop(self.name)
        self.ctl_do("hook", "UserPromptSubmit")
        self.wait(lambda: self.name in self.hub.proc, "the hook did not name the process")
        self.assertEqual(self.hub.proc[self.name][-1][0], pid)

    def test_when_nothing_is_named_claude_in_the_chain_nothing_is_reported_and_the_old_rule_holds(self):
        self.start(program="python")
        self.assertNotIn(self.name, self.hub.proc)
        self.ctl_do("exit")
        t = self.scan_until("ended", GRACE + 3)
        self.assertGreaterEqual(t, GRACE + 3)
        self.assertEqual(self.state(), "working")

    def test_a_process_without_claude_above_it_names_nothing(self):
        out = os.path.join(tempfile.mkdtemp(prefix="hc-test-end-"), "out")
        self.addCleanup(shutil.rmtree, os.path.dirname(out), True)
        child = ("import sys,time,json; sys.path.insert(0, sys.argv[2]); from hcchannel import procs; time.sleep(0.6); "
                 "open(sys.argv[1], 'w').write(json.dumps(procs.fields()))")
        parent = "import subprocess,sys; subprocess.Popen([sys.executable, '-c', sys.argv[1], sys.argv[2], sys.argv[3]], start_new_session=True)"
        subprocess.run([PY, "-c", parent, child, out, os.path.dirname(HERE)], check=True)   # the parent ends: the child is an orphan, whatever runs this suite
        self.wait(lambda: os.path.exists(out) and os.path.getsize(out), "no answer", 5)
        self.assertEqual(json.load(open(out)), {})


if __name__ == "__main__":
    unittest.main()
