"""Findings of an end-to-end run on the emulator. Each test was red before its fix."""
import os
import queue
import shutil
import stat
import subprocess
import tempfile
import unittest
from unittest import mock

from hcchannel import menus, run
from tests.helpers import HERE, FakeTmux, clean_env, enroll, screen, tgt
from tests.test_daemon import events, make_hub

ROOT = os.path.dirname(HERE)
SYSTEMCTL = "#!/bin/sh\necho \"$@\" >> \"$HC_TEST_LOG\"\nexit 0\n"   # stands in for systemctl: the real user service is never touched


class InstallWorkdirs(unittest.TestCase):
    """ProtectHome=read-only kept snapshot.py from writing into the repositories: the installer opens exactly the working folders."""

    def install(self, *args, env=None):
        self.d = tempfile.mkdtemp(prefix="hc-test-inst-")
        self.addCleanup(shutil.rmtree, self.d, True)
        return self.again(*args, env=env)

    def again(self, *args, env=None):
        stub = os.path.join(self.d, "stub")
        os.makedirs(stub, exist_ok=True)
        with open(os.path.join(stub, "systemctl"), "w") as f:
            f.write(SYSTEMCTL)
        os.chmod(os.path.join(stub, "systemctl"), 0o755)
        self.log = os.path.join(self.d, "systemctl.log")
        home = os.path.join(self.d, "home")
        e = clean_env(HOME=home, HC_TEST_LOG=self.log, PATH=stub + ":/usr/bin:/bin", **(env or {}))
        e.pop("HC_CONFIG_DIR", None)
        self.home = home
        os.makedirs(home, exist_ok=True)
        return subprocess.run(["sh", os.path.join(ROOT, "install.sh"), *args], capture_output=True, text=True, env=e, timeout=60)

    def dropin(self):
        with open(os.path.join(self.home, ".config/systemd/user/hc-channeld.service.d/workdirs.conf")) as f:
            return f.read()

    def test_default_opens_the_home_directory_for_the_service(self):
        r = self.install()
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(self.dropin().split(), ["[Service]", "ReadWritePaths=-" + self.home])
        with open(os.path.join(self.home, ".config/harness-control/workdirs")) as f:
            self.assertEqual(f.read(), self.home + "\n")
        with open(self.log) as f:
            self.assertIn("daemon-reload", f.read())   # the drop-in is only read after a reload

    def test_workdirs_option_narrows_it_and_a_reinstall_keeps_the_list(self):
        r = self.install("--workdirs", "/srv/work:/opt/proj")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(self.dropin().split(), ["[Service]", "ReadWritePaths=-/srv/work", "-/opt/proj"])
        self.assertEqual(self.again().returncode, 0)
        self.assertEqual(self.dropin().split(), ["[Service]", "ReadWritePaths=-/srv/work", "-/opt/proj"])

    def test_a_folder_that_cannot_be_written_into_a_unit_is_refused(self):
        for bad in ("relative/dir", "/srv/a b", '/srv/"x', "/srv/a\\b"):
            r = self.install("--workdirs", bad)
            self.assertEqual(r.returncode, 2, bad)
            self.assertFalse(os.path.exists(os.path.join(self.home, ".config/harness-control/workdirs")), bad)

    def test_the_unit_keeps_home_read_only_and_guards_secrets_and_start_up_places(self):
        with open(os.path.join(ROOT, "systemd", "hc-channeld.service")) as f:
            unit = f.read()
        for line in ("ProtectHome=read-only", "ProtectSystem=strict", "InaccessiblePaths=-%h/.ssh -%h/.gnupg -%h/.aws"):
            self.assertIn(line, unit)
        ro = next(l for l in unit.splitlines() if l.startswith("ReadOnlyPaths="))
        for p in ("%h/.config/systemd", "%h/.local/bin", "%h/.local/share/harness-control/lib", "%h/.bashrc"):
            self.assertIn("-" + p, ro)

    def test_hc_run_says_when_the_service_could_not_write_into_the_folder(self):
        d = tempfile.mkdtemp(prefix="hc-test-wd-")
        self.addCleanup(shutil.rmtree, d, True)
        with mock.patch.dict(os.environ, {"HC_CONFIG_DIR": d}):
            self.assertIsNone(run.workdir_note("/srv/x"))                 # no list (older install): no opinion
            with open(os.path.join(d, "workdirs"), "w") as f:
                f.write("/srv/work\n/opt/proj\n")
            self.assertIsNone(run.workdir_note("/srv/work"))
            self.assertIsNone(run.workdir_note("/opt/proj/sub/dir"))
            note = run.workdir_note("/srv/workother")
            self.assertIn("--workdirs", note)
            self.assertIn("/srv/workother", note)


def setup(channel=True):
    t = FakeTmux({tgt("s"): screen("claude_idle_prompt")})
    hub, _ = make_hub(t, notify=False)
    sec = enroll(hub, "s")
    hub.agent({"type": "register", "session": "s", "tool": "claude", "reg": sec, "cwd": "/x", "channels": True})
    q = queue.Queue()
    hub.stream_opened("s", q)
    return hub, sec, q, t


class FileOnlyAnswer(unittest.TestCase):
    """a file without text starts a turn; if Claude answers at the terminal only, the Stop text is the bubble."""

    def test_the_stop_text_after_a_bare_file_is_the_answer_bubble(self):
        hub, sec, q, _ = setup()
        hub.receive_file("s", "a.txt", 3, lambda n: b"abc", "")
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "done", "text": "Datei ohne Anweisung erhalten"})
        self.assertEqual([e["text"] for e in events(hub, "message") if e["role"] == "assistant"], ["Datei ohne Anweisung erhalten"])

    def test_a_reply_in_the_turn_is_not_doubled(self):
        hub, sec, q, _ = setup()
        hub.receive_file("s", "a.txt", 3, lambda n: b"abc", "")
        hub.agent({"type": "reply", "session": "s", "text": "Danke", "reg": sec})
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "done", "text": "Danke"})
        self.assertEqual([e["text"] for e in events(hub, "message") if e["role"] == "assistant"], ["Danke"])


class StopLight(unittest.TestCase):
    """after Stop (Escape) without a following text, Claude stands at the prompt: the light leaves "working"."""

    def test_stop_without_a_new_text_ends_working(self):
        hub, sec, q, t = setup()
        hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": "working", "text": None})
        self.assertEqual(hub.sessions["s"]["state"], "working")
        hub.app({"type": "stop", "session": "s"})
        self.assertEqual(hub.sessions["s"]["state"], "waiting")
        self.assertEqual(events(hub, "state")[-1]["state"], "waiting")

    def test_stop_while_waiting_publishes_nothing_new(self):
        hub, sec, q, t = setup()
        n = len(events(hub, "state"))
        hub.app({"type": "stop", "session": "s"})
        self.assertEqual(len(events(hub, "state")), n)


FOOTERS = ("manual", "auto", "bypass", "plain")


class IdleFooters(unittest.TestCase):
    """Claude 2.1.348 shows no "? for shortcuts" at the prompt, but the mode line (or nothing of the old kind)."""

    def test_every_footer_of_2348_counts_as_an_empty_prompt(self):
        claude = menus.load_profile("claude")
        for name in FOOTERS:
            s = screen("fs_claude_idle_%s_2348" % name)
            self.assertTrue(menus.is_idle(s, claude), name)
            self.assertTrue(menus.screen_ready(s, claude), name)

    def test_a_footer_nobody_knows_is_not_idle(self):   # fail closed: nothing is pasted at a screen that cannot be read
        self.assertFalse(menus.is_idle(screen("fs_claude_idle_nofooter_2348"), menus.load_profile("claude")))

    def test_a_draft_or_a_turn_in_progress_is_not_idle(self):
        claude = menus.load_profile("claude")
        draft = screen("fs_claude_idle_manual_2348").replace("❯ \n", "❯ halber Satz\n")
        self.assertNotEqual(draft, screen("fs_claude_idle_manual_2348"))
        self.assertFalse(menus.is_idle(draft, claude))
        self.assertFalse(menus.is_idle(screen("fs_claude_working_2348"), claude))

    def test_dialogs_and_the_old_footer_stay_as_before(self):
        claude = menus.load_profile("claude")
        self.assertTrue(menus.is_idle(screen("claude_idle_prompt"), claude))
        for name in ("claude_permission_bash", "claude_trust", "fs_claude_model_switch_2348"):
            self.assertFalse(menus.is_idle(screen(name), claude), name)


class ModelSwitchCard(unittest.TestCase):
    """the real pane of Claude 2.1.348 ("Switch model?", "1. Yes, switch to Sonnet 5.5") is a first-start card."""

    def test_the_real_pane_gives_a_card_without_the_old_answer_text(self):
        claude = menus.load_profile("claude")
        m = menus.detect_first_start(screen("fs_claude_model_switch_2348"), claude)
        self.assertIsNotNone(m)
        self.assertEqual(m.title, "Switch model?")
        self.assertEqual([o.label for o in m.options], ["Yes, switch to Sonnet 5.5", "No, go back"])
        self.assertFalse(any("Ubuntu" in c or "Worked for" in c for c in m.context), m.context)   # the answer above the frame is not part of it


class BypassWarningCard(unittest.TestCase):
    """E12b: what stood above the dialog (the line of the restart into Code Mode) is not part of the warning card."""

    def test_the_text_above_the_heading_is_not_in_the_card(self):
        m = menus.detect_first_start(screen("fs_claude_bypass_after_restart_2348"), menus.load_profile("claude"))
        self.assertIsNotNone(m)
        self.assertEqual(m.title, "WARNING: Claude Code running in Bypass Permissions mode")
        self.assertFalse(any("Restarting" in c for c in m.context), m.context)
        self.assertTrue(m.context[0].startswith("In Bypass Permissions mode"), m.context)


if __name__ == "__main__":
    unittest.main()
