"""Incident 13.12.2026 (P1): a process inside a FOREIGN tmux session ran the hook/client; its $TMUX_PANE became the
target of the daemon's send-keys/paste-buffer, and two lines arrived as user input in that session.

Rebuilt here with a real daemon, a real hook process and real tmux, all on the test socket: the "foreign" session is
hc-test-foreign-*, the caller's environment carries its TMUX_PANE. No text may reach that session.
Old code: this test is red (the daemon pastes into the foreign pane).
"""
import http.client
import json
import os
import shutil
import socket
import stat
import subprocess
import sys
import tempfile
import time
import unittest

from tests.helpers import HERE, SOCK, clean_env, tmux

ROOT = os.path.dirname(HERE)
HAVE_TMUX = shutil.which("tmux") is not None


@unittest.skipUnless(HAVE_TMUX, "tmux not installed")
class IncidentTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="hc-test-inc-")
        self.addCleanup(shutil.rmtree, self.tmp, True)
        # old code calls a bare `tmux`: point it at the TEST socket so the "foreign" pane is reachable for it, nothing else
        bindir = os.path.join(self.tmp, "bin")
        os.mkdir(bindir)
        shim = os.path.join(bindir, "tmux")
        with open(shim, "w") as f:
            f.write('#!/bin/sh\nexec %s -L %s "$@"\n' % (shutil.which("tmux"), SOCK))
        os.chmod(shim, os.stat(shim).st_mode | stat.S_IEXEC)
        s = socket.socket()
        s.bind(("127.0.0.1", 0))
        self.port = s.getsockname()[1]
        s.close()
        self.unix = os.path.join(self.tmp, "run", "c.sock")
        with open(os.path.join(self.tmp, "channel.json"), "w") as f:
            json.dump({"listen": {"port": self.port}, "unix": self.unix, "poll_interval": 0.2}, f)
        self.env = clean_env(HC_CONFIG_DIR=self.tmp, PYTHONPATH=ROOT, PATH=bindir + os.pathsep + os.environ["PATH"])
        self.d = subprocess.Popen([sys.executable, "-m", "hcchannel.daemon", "run"], env=self.env, cwd=ROOT,
                                  stderr=subprocess.PIPE, text=True)
        self.addCleanup(self._stop)
        end = time.time() + 5
        while time.time() < end and not os.path.exists(os.path.join(self.tmp, "token")):
            time.sleep(0.05)
        self.token = open(os.path.join(self.tmp, "token")).read().strip()
        end = time.time() + 8
        while time.time() < end and self.api("GET", "/v1/hello")[0] != 200:
            time.sleep(0.1)

    def _stop(self):
        self.d.terminate()
        self.d.wait(5)
        self.d.stderr.close()

    def api(self, method, path, body=None):
        try:
            c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
            c.request(method, path, json.dumps(body) if body is not None else None,
                      {"Authorization": "Bearer " + self.token})
            r = c.getresponse()
            data = json.loads(r.read() or b"{}")
            c.close()
            return r.status, data
        except OSError:
            return 0, {}

    def test_foreign_tmux_pane_in_callers_environment_is_never_a_target(self):
        foreign = "hc-test-foreign-%d-%s" % (os.getpid(), os.urandom(3).hex())
        self.assertEqual(tmux("new-session", "-d", "-s", foreign, "-x", "110", "-y", "40", "cat").returncode, 0)
        self.addCleanup(lambda: tmux("kill-session", "-t", "=" + foreign))
        pane = tmux("display-message", "-p", "-t", foreign, "#{pane_id}").stdout.strip()
        self.assertRegex(pane, r"^%\d+$")
        # the caller: a hook process started inside the foreign session (TMUX and TMUX_PANE inherited)
        env = {**self.env, "HC_SOCKET": self.unix, "TMUX_PANE": pane, "TMUX": "/tmp/x/%s,1,0" % SOCK}
        h = subprocess.run([sys.executable, "-m", "hcchannel.hook", "claude"], env=env, cwd=ROOT, text=True,
                           input=json.dumps({"hook_event_name": "UserPromptSubmit"}), capture_output=True, timeout=15)
        self.assertEqual(h.returncode, 0)
        marker = "INJECTED-%s" % os.urandom(3).hex()
        s, b = self.api("POST", "/v1/send", {"v": 1, "type": "message", "text": marker})
        self.assertEqual(s, 400, "daemon accepted a message for a session nobody enrolled: %r" % b)
        s, b = self.api("POST", "/v1/send", {"v": 1, "type": "key", "session": foreign, "keys": ["y", "Enter"]})
        self.assertEqual(s, 400, b)
        s, b = self.api("POST", "/v1/send", {"v": 1, "type": "stop", "session": foreign})
        self.assertEqual(s, 400, b)
        time.sleep(0.5)
        shown = tmux("capture-pane", "-p", "-t", foreign).stdout
        self.assertNotIn(marker, shown)
        self.assertEqual(shown.strip(), "", "something was typed into the foreign session: %r" % shown)


if __name__ == "__main__":
    unittest.main()
