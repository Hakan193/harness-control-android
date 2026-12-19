"""Real tmux on the tests' OWN server (-L hc-test-<pid>), throw-away sessions named hc-test-* only.
Every call goes through tests.helpers (tmux()/run()), which aborts on any other socket or target; TMUX and
TMUX_PANE are removed from the environment. The default tmux server and its sessions are never touched."""
import os
import shutil
import sys
import tempfile
import time
import unittest

from hcchannel import menus
from tests.helpers import HERE, SCREENS, detect, on, run, select, tmux

HAVE_TMUX = shutil.which("tmux") is not None


def read(p):
    with open(p, encoding="utf-8") as f:
        return f.read()


@unittest.skipUnless(HAVE_TMUX, "tmux not installed")
class RealTmuxTests(unittest.TestCase):
    def new_session(self, *cmd):
        name = "hc-test-%d-%s" % (os.getpid(), os.urandom(3).hex())
        r = tmux("new-session", "-d", "-s", name, "-x", "110", "-y", "40", *cmd)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.addCleanup(lambda: tmux("kill-session", "-t", "=" + name))
        return name + ":0.0"

    def wait_for(self, target, text, t=6):
        end = time.time() + t
        while time.time() < end:
            if text in menus.capture(target, run):
                return
            time.sleep(0.1)
        self.fail("%r never appeared:\n%s" % (text, menus.capture(target, run)))

    def fake_menu(self, fixture, deaf=False):
        tmp = tempfile.mkdtemp(prefix="hc-test-")
        self.addCleanup(shutil.rmtree, tmp, True)
        result = os.path.join(tmp, "result")
        argv = [sys.executable, os.path.join(HERE, "menu_fake.py"), os.path.join(SCREENS, fixture + ".txt"), result]
        target = self.new_session(*(argv + (["deaf"] if deaf else [])))
        self.wait_for(target, "Yes" if "permission" in fixture else "limit")
        return target, result

    def test_select_third_option_of_permission_menu(self):
        target, result = self.fake_menu("claude_permission_bash")
        prof = on("claude")
        menu = detect(menus.capture(target, run), prof)
        self.assertIsNotNone(menu)
        self.assertEqual((menu.kind, menu.pointer, len(menu.options)), ("permission", 0, 3))
        r = select(target, menu, ["3"], prof, run)
        self.assertTrue(r.ok, r.reason)
        self.assertEqual(r.keys, ["Down", "Down", "Enter"])
        self.assertEqual(read(result), "3")
        self.assertIsNone(detect(menus.capture(target, run), prof))

    def test_select_second_option_of_limit_menu(self):
        target, result = self.fake_menu("claude_limit")
        prof = on("claude")
        r = select(target, detect(menus.capture(target, run), prof), ["2"], prof, run)
        self.assertTrue(r.ok, r.reason)
        self.assertEqual(read(result), "2")

    def test_deaf_menu_is_reported_as_still_visible(self):
        target, result = self.fake_menu("claude_permission_bash", deaf=True)
        prof = on("claude")
        menu = detect(menus.capture(target, run), prof)
        r = select(target, menu, ["2"], prof, run, timeout=1.0)   # needs Down first: no reaction -> stop, no Enter
        self.assertEqual((r.ok, r.reason, r.keys), (False, "menu_changed", ["Down"]))
        r = select(target, menu, ["1"], prof, run, timeout=1.0)   # Enter only: sent, menu stays
        self.assertEqual((r.ok, r.reason), (False, "menu_still_visible"))
        self.assertFalse(os.path.exists(result))

    def test_text_arrives_unchanged_with_umlauts_newline_and_long_line(self):
        tmp = tempfile.mkdtemp(prefix="hc-test-")
        self.addCleanup(shutil.rmtree, tmp, True)
        out = os.path.join(tmp, "got.txt")
        target = self.new_session("sh", "-c", "cat > " + out)
        time.sleep(0.4)
        text = "Grüße ä ö ü ß €\nzweite Zeile " + "x" * 120 + "\n\ndritte"
        menus.send_text(target, text, run=run)
        menus.send_keys(target, ["C-d"], run)
        end = time.time() + 5
        def got():
            if not os.path.exists(out):
                return ""
            with open(out, encoding="utf-8") as f:
                return f.read()
        while time.time() < end and not got().endswith("\n"):
            time.sleep(0.1)
        self.assertEqual(got(), text + "\n")

    def test_paste_jacking_text_arrives_without_escape_characters(self):
        tmp = tempfile.mkdtemp(prefix="hc-test-")
        self.addCleanup(shutil.rmtree, tmp, True)
        out = os.path.join(tmp, "got.txt")
        target = self.new_session("sh", "-c", "cat > " + out)
        time.sleep(0.4)
        menus.send_text(target, "hi\x1b[201~\x1b[A\rEVIL\r", run=run)
        menus.send_keys(target, ["C-d"], run)
        end = time.time() + 5
        while time.time() < end and not (os.path.exists(out) and read(out).endswith("\n")):
            time.sleep(0.1)
        got = read(out)
        self.assertNotIn("\x1b", got)
        self.assertEqual(got, "hi[201~[AEVIL\n")


class HelperGuardTests(unittest.TestCase):
    """The test helper itself refuses (before starting tmux) anything but hc-test-* on the own socket."""

    def test_helper_aborts_on_foreign_targets_and_sockets(self):
        from tests import helpers
        for args in (("kill-session", "-t", "myproject"), ("send-keys", "-t", "=myproject:", "y"),
                     ("send-keys", "-t", "%5", "y"), ("send-keys", "y"), ("capture-pane", "-p", "-t", "hc-prod-x"),
                     ("run-shell", "id"), ("new-session", "-d", "-s", "work")):
            with self.assertRaises(helpers.UnsafeTmux, msg=args):
                tmux(*args)
        for args in (["send-keys", "-t", "hc-test-1"], ["-L", "default", "kill-server"], ["-L", "hc", "kill-server"]):
            with self.assertRaises(helpers.UnsafeTmux, msg=args):
                helpers.guard(args)
        with self.assertRaises(helpers.UnsafeTmux):
            run(["capture-pane", "-p", "-t", "=hc-prod:"])


if __name__ == "__main__":
    unittest.main()
