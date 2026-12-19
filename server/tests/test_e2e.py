"""End to end: real hc-channeld process, real TCP + token, hc-run, real tmux on the test socket, fake TUI."""
import http.client
import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import unittest

from hcchannel import client
from tests.helpers import HERE, SCREENS, SOCK, clean_env, tmux
from tests.test_tmux_real import HAVE_TMUX, read

ROOT = os.path.dirname(HERE)


@unittest.skipUnless(HAVE_TMUX, "tmux not installed")
class E2ETests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="hc-test-e2e-")
        self.addCleanup(shutil.rmtree, self.tmp, True)
        s = socket.socket()
        s.bind(("127.0.0.1", 0))
        self.port = s.getsockname()[1]
        s.close()
        self.unix = os.path.join(self.tmp, "run", "c.sock")
        with open(os.path.join(self.tmp, "channel.json"), "w") as f:
            json.dump({"listen": {"port": self.port}, "unix": self.unix, "poll_interval": 0.2,
                       "tmux_socket": SOCK}, f)
        self.env = clean_env(HC_CONFIG_DIR=self.tmp, PYTHONPATH=ROOT, HC_SOCKET=self.unix)
        self.d = None
        self.start_daemon()
        self.addCleanup(self.stop_daemon)
        self.token = read(os.path.join(self.tmp, "token")).strip()

    def start_daemon(self):
        self.d = subprocess.Popen([sys.executable, "-m", "hcchannel.daemon", "run"], env=self.env, cwd=ROOT,
                                  stderr=subprocess.PIPE, text=True)
        end = time.time() + 5
        while time.time() < end and not os.path.exists(os.path.join(self.tmp, "token")):
            time.sleep(0.05)
        self.wait(lambda: self.api("GET", "/v1/hello", token=os.path.exists(os.path.join(self.tmp, "token")) and
                                   read(os.path.join(self.tmp, "token")).strip())[0] == 200)

    def stop_daemon(self):
        if self.d:
            self.d.terminate()
            self.d.wait(5)
            self.d.stderr.close()
            self.d = None

    def api(self, method, path, body=None, token=None):
        try:
            c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
            c.request(method, path, json.dumps(body) if body is not None else None,
                      {"Authorization": "Bearer " + (token or self.token)})
            r = c.getresponse()
            data = json.loads(r.read() or b"{}")
            c.close()
            return r.status, data
        except OSError:
            return 0, {}

    def wait(self, cond, t=8):
        end = time.time() + t
        while time.time() < end:
            v = cond()
            if v:
                return v
            time.sleep(0.1)
        self.fail("timeout")

    def hc_run(self, name, *cmd, env=None, flags=("-d",)):
        """hc-run on the test socket. The caller's environment is a FOREIGN tmux (TMUX/TMUX_PANE set on purpose)."""
        e = {**self.env, "TMUX": "/tmp/tmux-1000/default,1,0", "TMUX_PANE": "%0", **(env or {})}
        r = subprocess.run([sys.executable, "-m", "hcchannel.run", "--socket", SOCK, *flags, name, "--", *cmd],
                           env=e, cwd=ROOT, capture_output=True, text=True, timeout=20)
        self.addCleanup(lambda: tmux("kill-session", "-t", "=hc-" + name))
        return r

    def new_name(self):
        return "test-%d-%s" % (os.getpid(), os.urandom(3).hex())

    def test_a_limit_menu_is_shown_but_a_tap_sends_no_key(self):
        """Claude waits in the terminal: the card is display only (actionable false), choose is 409 terminal_only."""
        name = self.new_name()
        result = os.path.join(self.tmp, "result")
        r = self.hc_run(name, sys.executable, os.path.join(HERE, "menu_fake.py"),
                        os.path.join(SCREENS, "claude_limit.txt"), result, flags=("-d", "--tool", "claude"))
        self.assertEqual((r.returncode, r.stderr), (0, ""))
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)   # the app reads the event stream
        c.request("GET", "/v1/events", headers={"Authorization": "Bearer " + self.token})
        resp = c.getresponse()
        card = None
        end = time.time() + 8
        while card is None and time.time() < end:
            ln = resp.readline().decode()
            if ln.startswith("data: "):
                ev = json.loads(ln[6:])
                cards = ev.get("cards") or ([ev] if ev["type"] == "choice" else [])
                card = cards[0] if cards else None
        c.close()
        self.assertIsNotNone(card)
        self.assertEqual((card["session"], card["source"], card["kind"], card["title"], card["actionable"]),
                         (name, "terminal", "limit", "What do you want to do?", False))
        self.assertEqual(len(card["options"]), 3)
        for sel in (["3"], ["1"]):
            s, b = self.api("POST", "/v1/send", {"type": "choose", "card": card["card"], "selected": sel})
            self.assertEqual((s, b["error"]), (409, "terminal_only"))
        time.sleep(0.6)
        self.assertFalse(os.path.exists(result))           # not a single key reached the menu
        # the user answers in the terminal view: that is what `key` with terminal_view is for
        s, b = self.api("POST", "/v1/send", {"type": "key", "session": name, "keys": ["Down", "Down", "Enter"], "terminal_view": True})
        self.assertEqual(s, 200)
        self.wait(lambda: os.path.exists(result))
        self.assertEqual(read(result), "3")

    def test_hc_run_enrolls_and_text_goes_only_to_that_session(self):
        name, out = self.new_name(), os.path.join(self.tmp, "got.txt")
        r = self.hc_run(name, "sh", "-c", 'printf "> "; cat > ' + out, flags=("-d", "--tool", "sh"))
        self.assertEqual((r.returncode, r.stderr), (0, ""))
        env = tmux("show-environment", "-t", "=hc-" + name).stdout
        self.assertIn("HC_SESSION=" + name, env)
        self.assertRegex(env, r"HC_SECRET=[A-Za-z0-9_-]{32}")
        self.assertIn("HC_TOOL=sh", env)
        self.wait(lambda: "> " in self.api("GET", "/v1/screen?session=" + name)[1].get("screen", ""))  # enrolled; at its prompt
        s, b = self.api("POST", "/v1/send", {"v": 1, "type": "message", "text": "Grüße\nzwei"})
        self.assertEqual((s, b.get("route")), (200, "tmux"), b)
        tmux("send-keys", "-t", "=hc-" + name + ":", "C-d")
        self.wait(lambda: os.path.exists(out) and read(out).endswith("\n"))
        self.assertEqual(read(out), "Grüße\nzwei\n")

    def snapshot_cards(self):
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        c.request("GET", "/v1/events", headers={"Authorization": "Bearer " + self.token})
        resp = c.getresponse()
        while True:
            ln = resp.readline().decode()
            if ln.startswith("data: "):
                ev = json.loads(ln[6:])
                c.close()
                return ev["cards"]

    def test_probe_spoofed_bash_approval_gets_no_card_and_no_key(self):
        """Probe e2e_spoof: `echo usage limit` in a Bash approval made a 'limit' card; a tap sent Enter."""
        for fixture in ("spoof_bash_limit_cmd", "spoof_bash_login_cmd", "spoof_bash_model_cmd", "ask_spoof", "ask_hidden", "ask_longdesc"):
            name, result = self.new_name(), os.path.join(self.tmp, "result-" + fixture)
            r = self.hc_run(name, sys.executable, os.path.join(HERE, "menu_fake.py"), os.path.join(SCREENS, fixture + ".txt"),
                            result, flags=("-d", "--tool", "claude"))
            self.assertEqual((r.returncode, r.stderr), (0, ""))
        time.sleep(2.0)                                   # many scans (poll 0.2 s, 2 needed)
        self.assertEqual(self.snapshot_cards(), [])
        self.assertFalse([f for f in os.listdir(self.tmp) if f.startswith("result-")])

    def test_probe_message_and_keys_into_an_open_approval_are_refused(self):
        """Probe e2e_msg: without a channel, a message (paste + Enter) answered the open Bash approval."""
        name, result = self.new_name(), os.path.join(self.tmp, "result")
        self.hc_run(name, sys.executable, os.path.join(HERE, "menu_fake.py"),
                    os.path.join(SCREENS, "claude_permission_bash.txt"), result, flags=("-d", "--tool", "claude"))
        self.wait(lambda: "Do you want to proceed" in self.api("GET", "/v1/screen?session=" + name)[1].get("screen", ""))
        s, b = self.api("POST", "/v1/send", {"v": 1, "type": "message", "session": name, "text": "warte, nicht ausfuehren"})
        self.assertEqual((s, b.get("error")), (400, "no_hook_state"))   # no hook seen: no text, whatever the screen shows
        secret = tmux("show-environment", "-t", "=hc-" + name, "HC_SECRET").stdout.strip().partition("=")[2]
        for ev, code in (("working", "busy"), ("approval", "busy"), ("done", "busy")):   # "done": the screen is the 2nd lock
            self.assertTrue(self.unix_post("/v1/hook", {"type": "hook", "tool": "claude", "event": ev, "reg": secret})["ok"])
            s, b = self.api("POST", "/v1/send", {"v": 1, "type": "message", "session": name, "text": "warte"})
            self.assertEqual((s, b.get("error")), (400, code), ev)
        for keys in (["Enter"], ["1"], ["Down", "Enter"], ["Escape"]):
            s, b = self.api("POST", "/v1/send", {"v": 1, "type": "key", "session": name, "keys": keys})   # the chat: no terminal_view
            self.assertEqual((s, b.get("error")), (400, "terminal_view_required"), keys)
        self.assertEqual(self.api("POST", "/v1/send", {"v": 1, "type": "key", "session": name, "keys": ["Escape"],
                                                        "terminal_view": True})[0], 200)
        time.sleep(0.6)
        self.assertFalse(os.path.exists(result))          # nothing reached the dialog's Enter handler

    def test_hc_run_without_daemon_keeps_session_and_reports(self):
        name = self.new_name()
        r = self.hc_run(name, "sleep", "30", env={"HC_SOCKET": os.path.join(self.tmp, "nope.sock")})
        self.assertEqual(r.returncode, 3)
        self.assertIn("not enrolled", r.stderr)
        self.assertEqual(tmux("has-session", "-t", "=hc-" + name).returncode, 0)
        r = self.hc_run(name, "sleep", "30")  # name taken
        self.assertEqual(r.returncode, 1)

    def test_restarted_daemon_recovers_enrolled_sessions_and_secrets_still_work(self):
        name = self.new_name()
        self.hc_run(name, "sleep", "60")
        secret = tmux("show-environment", "-t", "=hc-" + name, "HC_SECRET").stdout.strip().partition("=")[2]
        hook = {"type": "hook", "tool": "sleep", "event": "working", "session": name, "reg": secret}
        self.assertEqual(self.unix_post("/v1/hook", hook).get("ok"), True)
        self.stop_daemon()
        self.start_daemon()
        self.assertEqual(self.unix_post("/v1/hook", hook).get("ok"), True)
        self.assertEqual(self.unix_post("/v1/hook", {**hook, "reg": "w" * 32}).get("error"), "not_registered")
        self.assertEqual(self.unix_post("/v1/hook", {**hook, "reg": "w" * 32, "session": "x"}).get("error"), "not_registered")

    def unix_post(self, path, obj):
        old = os.environ.get("HC_SOCKET")
        os.environ["HC_SOCKET"] = self.unix
        try:
            return client.post(path, obj)
        finally:
            if old is None:
                del os.environ["HC_SOCKET"]
            else:
                os.environ["HC_SOCKET"] = old


if __name__ == "__main__":
    unittest.main()
