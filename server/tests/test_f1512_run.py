""" hc-run: (HC_SECRET nie in argv), (--isolated), Hinweis (Option hinter dem Namen)."""
import os
import shutil
import stat
import subprocess
import tempfile
import time
import unittest
from unittest import mock

from hcchannel import run
from tests.helpers import SOCK, clean_env, tmux

HAVE_TMUX = shutil.which("tmux") is not None


class Fake:
    """subprocess.run stand-in: remembers argv and stdin of every tmux call."""

    def __init__(self):
        self.calls = []

    def __call__(self, argv, **kw):
        self.calls.append((list(argv), kw.get("input")))
        return mock.Mock(returncode=1 if "has-session" in argv else 0, stderr="", stdout="")


class Env(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="hc-test-run-")
        self.addCleanup(shutil.rmtree, self.tmp, True)
        p = mock.patch.dict(os.environ, {"HC_CONFIG_DIR": os.path.join(self.tmp, "cfg"), "HOME": self.tmp}, clear=False)
        p.start()
        self.addCleanup(p.stop)
        os.environ.pop("CLAUDE_CONFIG_DIR", None)
        w = mock.patch.object(run, "STARTER_WAIT", 0)
        w.start()
        self.addCleanup(w.stop)

    def main(self, argv):
        f, posted = Fake(), []
        with mock.patch.object(run.subprocess, "run", f), \
                mock.patch.object(run.client, "post", lambda path, body: posted.append(body) or {"ok": True}):
            rc = run.main(argv)
        return rc, f, posted


class SecretNeverInArgv(Env):
    def test_no_tmux_call_carries_the_secret_in_its_arguments(self):
        rc, f, posted = self.main(["-d", "w", "--", "claude"])
        self.assertEqual(rc, 0)
        secret = posted[0]["secret"]
        self.assertGreater(len(secret), 20)
        for argv, _ in f.calls:
            self.assertNotIn(secret, " ".join(argv), argv)
            self.assertFalse(any(a.startswith("HC_SECRET=") for a in argv), argv)

    def test_the_session_environment_is_set_through_stdin(self):
        rc, f, posted = self.main(["-d", "w", "--", "claude"])
        src = [(a, i) for a, i in f.calls if "source-file" in a]
        self.assertEqual(len(src), 1)
        self.assertEqual(src[0][0][-1], "-")
        self.assertEqual(src[0][1].split(), ["set-environment", "-t", "=hc-w", "HC_SECRET", posted[0]["secret"]])

    def test_the_pane_process_gets_it_from_a_private_file_that_is_gone_afterwards(self):
        seen = {}

        def fake(argv, **kw):
            if "new-session" in argv:
                path = argv[argv.index("hc-start") + 1]
                seen["mode"] = stat.S_IMODE(os.stat(path).st_mode)
                seen["text"] = open(path).read()
                seen["path"] = path
            return mock.Mock(returncode=1 if "has-session" in argv else 0, stderr="", stdout="")
        posted = []
        with mock.patch.object(run.subprocess, "run", fake), \
                mock.patch.object(run.client, "post", lambda path, body: posted.append(body) or {"ok": True}):
            run.main(["-d", "w", "--", "claude", "--continue"])
        self.assertEqual(seen["mode"], 0o600)
        self.assertEqual(seen["text"].strip(), "HC_SECRET=" + posted[0]["secret"])
        self.assertFalse(os.path.exists(seen["path"]))   # hc-run removes what the starter did not

    def test_hc_run_waits_for_a_slow_starter_before_it_cleans_up(self):
        """A pane process that starts late must still find its file (hc-run deletes it only when the starter never came)."""
        import threading
        got = {}

        def fake(argv, **kw):
            if "new-session" in argv:
                path = argv[argv.index("hc-start") + 1]

                def starter():
                    time.sleep(0.3)
                    try:
                        got["text"] = open(path).read()
                        os.unlink(path)
                    except OSError as e:
                        got["error"] = e
                threading.Thread(target=starter).start()
            return mock.Mock(returncode=1 if "has-session" in argv else 0, stderr="", stdout="")
        with mock.patch.object(run.subprocess, "run", fake), mock.patch.object(run, "STARTER_WAIT", 3.0), \
                mock.patch.object(run.client, "post", return_value={"ok": True}):
            run.main(["-d", "w", "--", "claude"])
        self.assertIn("HC_SECRET=", got.get("text", ""), got)

    def test_the_command_follows_the_starter_unchanged(self):
        rc, f, _ = self.main(["-d", "w", "--", "claude", "--continue", "a b"])
        argv = next(a for a, _ in f.calls if "new-session" in a)
        self.assertEqual(argv[-3:], ["claude", "--continue", "a b"])


@unittest.skipUnless(HAVE_TMUX, "tmux not installed")
class SecretWithRealTmux(Env):
    def setUp(self):
        super().setUp()
        w = mock.patch.object(run, "STARTER_WAIT", 3.0)   # the real starter has to read the file before hc-run looks again
        w.start()
        self.addCleanup(w.stop)

    def test_ps_does_not_show_it_but_the_session_and_the_process_have_it(self):
        name = "test-f11-%s" % os.urandom(2).hex()
        posted = []
        t0 = time.time()
        with mock.patch.object(run.client, "post", lambda path, body: posted.append(body) or {"ok": True}):
            self.addCleanup(lambda: tmux("kill-session", "-t", "=hc-" + name))
            rc = run.main(["-d", "--socket", SOCK, name, "--", "sleep", "60"])
        self.assertEqual(rc, 0)
        self.assertLess(time.time() - t0, 2.5)   # the starter deleted its file at once: hc-run did not have to wait out the time
        secret = posted[0]["secret"]
        time.sleep(0.5)
        ps = subprocess.run(["ps", "-eo", "args"], capture_output=True, text=True).stdout
        self.assertNotIn(secret, ps)
        env = tmux("show-environment", "-t", "=hc-" + name, "HC_SECRET").stdout.strip()
        self.assertEqual(env, "HC_SECRET=" + secret)
        pid = tmux("display-message", "-p", "-t", "=hc-%s:" % name, "#{pane_pid}").stdout.strip()
        with open("/proc/%s/environ" % pid, "rb") as f:
            self.assertIn(("HC_SECRET=" + secret).encode(), f.read().split(b"\0"))
        self.assertEqual(os.listdir(os.path.join(self.tmp, "cfg", "run")), [])   # read and deleted by the starter, not by the timeout
        self.assertEqual(open("/proc/%s/cmdline" % pid, "rb").read().split(b"\0")[0], b"sleep")   # the starter was replaced by the command


class OptionBehindTheName(Env):
    def test_an_option_after_the_name_is_reported_and_nothing_is_started(self):
        for word in ("-d", "--detach", "--socket", "--tool", "--isolated"):
            err = mock.Mock()
            with mock.patch("sys.stderr", err), self.assertRaises(SystemExit) as e:
                self.main(["w", word, "--", "claude"])
            self.assertEqual(e.exception.code, 2, word)
            self.assertIn("hc-run -d <name>", "".join(c.args[0] for c in err.write.call_args_list))

    def test_a_command_that_starts_with_something_else_is_fine(self):
        rc, f, _ = self.main(["-d", "w", "--", "claude", "-d"])   # -d as an argument of the command stays one
        self.assertEqual(rc, 0)


class Isolated(Env):
    def test_the_session_gets_its_own_config_dir_with_the_login_linked(self):
        home = os.path.join(self.tmp, ".claude")
        os.makedirs(home)
        open(os.path.join(home, ".credentials.json"), "w").write("{}")
        open(os.path.join(home, "settings.json"), "w").write('{"hooks": "fremd"}')
        rc, f, _ = self.main(["-d", "--isolated", "w", "--", "claude"])
        d = os.path.join(self.tmp, "cfg", "isolated", "w")
        argv = next(a for a, _ in f.calls if "new-session" in a)
        self.assertIn("CLAUDE_CONFIG_DIR=" + d, argv)
        self.assertEqual(stat.S_IMODE(os.stat(d).st_mode), 0o700)
        self.assertEqual(open(os.path.join(d, "settings.json")).read().strip(), "{}")   # not the user's hooks
        self.assertEqual(os.readlink(os.path.join(d, ".credentials.json")), os.path.join(home, ".credentials.json"))

    def test_the_login_comes_from_the_dir_the_caller_already_uses(self):
        other = os.path.join(self.tmp, "other")
        os.makedirs(other)
        open(os.path.join(other, ".credentials.json"), "w").write("{}")
        with mock.patch.dict(os.environ, {"CLAUDE_CONFIG_DIR": other}):
            self.main(["-d", "--isolated", "w", "--", "claude"])
        self.assertEqual(os.readlink(os.path.join(self.tmp, "cfg", "isolated", "w", ".credentials.json")),
                         os.path.join(other, ".credentials.json"))

    def test_without_the_switch_nothing_is_set(self):
        rc, f, _ = self.main(["-d", "w", "--", "claude"])
        argv = next(a for a, _ in f.calls if "new-session" in a)
        self.assertFalse(any(a.startswith("CLAUDE_CONFIG_DIR") for a in argv))
        self.assertFalse(os.path.exists(os.path.join(self.tmp, "cfg", "isolated")))

    def test_a_second_start_keeps_what_is_there(self):
        self.main(["-d", "--isolated", "w", "--", "claude"])
        d = os.path.join(self.tmp, "cfg", "isolated", "w")
        open(os.path.join(d, "settings.json"), "w").write('{"x": 1}')
        self.main(["-d", "--isolated", "w", "--", "claude"])
        self.assertEqual(open(os.path.join(d, "settings.json")).read(), '{"x": 1}')


if __name__ == "__main__":
    unittest.main()
