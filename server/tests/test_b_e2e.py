"""Package B end to end with a FAKE Codex (tests/codex_fake.py): real daemon process, real TCP + token, hc-run, real tmux on the test socket,
real hc-hook processes. Nothing here ran against a real Codex: the server has none signed in."""
import http.client
import json
import os
import sys
import threading
import time
import unittest

from tests.helpers import HERE, tmux
from tests.test_e2e import E2ETests

TEXT = "Grüße aus der App, größer als einundachtzig Zeichen: " + "ä" * 40 + "\nzweite Zeile mit Umlauten öü ß\ndritte"


class Events:
    """The app's event stream, read in a thread."""

    def __init__(self, port, token):
        self.items, self.stop = [], False
        self.c = http.client.HTTPConnection("127.0.0.1", port, timeout=30)
        self.c.request("GET", "/v1/events?since=0", headers={"Authorization": "Bearer " + token})
        self.resp = self.c.getresponse()
        threading.Thread(target=self.run, daemon=True).start()

    def run(self):
        try:
            for ln in self.resp:
                if ln.startswith(b"data: "):
                    self.items.append(json.loads(ln[6:]))
        except (OSError, ValueError):
            pass

    def find(self, pred, t=15):
        end = time.time() + t
        while time.time() < end:
            for e in list(self.items):
                if pred(e):
                    return e
            time.sleep(0.05)
        raise AssertionError("event not seen; got %s" % [(e["type"], e.get("state"), e.get("kind")) for e in self.items][-12:])

    def close(self):
        self.c.close()


class CodexEndToEnd(E2ETests):
    def start_codex(self, name):
        r = self.hc_run(name, sys.executable, os.path.join(HERE, "codex_fake.py"), flags=("-d", "--tool", "codex"))
        self.assertEqual((r.returncode, r.stderr), (0, ""))
        self.wait(lambda: "Ask Codex" in self.api("GET", "/v1/screen?session=" + name)[1].get("screen", ""))

    def test_text_in_answer_as_whole_done_and_the_approval_card(self):
        name = self.new_name()
        self.start_codex(name)
        ev = Events(self.port, self.token)
        self.addCleanup(ev.close)
        ev.find(lambda e: e["type"] == "state" and e["session"] == name and e["state"] == "waiting")   # SessionStart: ready
        s, b = self.api("POST", "/v1/send", {"v": 1, "type": "message", "session": name, "text": TEXT})
        self.assertEqual((s, b.get("route")), (200, "tmux"), b)
        done = ev.find(lambda e: e["type"] == "done" and e["session"] == name)
        self.assertEqual(done["summary"], "Echo: " + TEXT)              # the whole answer, umlauts, 3 lines, > 81 characters
        self.assertGreater(len(TEXT), 81)
        # a second text before the turn is over is refused, after the Stop hook it goes in again
        self.wait(lambda: self.api("POST", "/v1/send", {"v": 1, "type": "message", "session": name, "text": "RISKY"})[0] == 200)
        card = ev.find(lambda e: e["type"] == "choice" and e["session"] == name)
        self.assertEqual((card["source"], card["kind"], card["actionable"], card["title"]), ("hook", "permission", True, "Allow Bash?"))
        self.assertEqual(card["context"][0], "Befehl ausführen: rm -rf build")
        s, b = self.api("POST", "/v1/send", {"type": "choose", "card": card["card"], "selected": ["1"]})
        self.assertEqual(s, 200, b)
        again = ev.find(lambda e: e["type"] == "done" and e["session"] == name and e["summary"] == "allowed")
        self.assertTrue(again)
        sess = ev.find(lambda e: e["type"] == "session" and e["session"] == name and e.get("approvals") == "relay")
        self.assertEqual(sess["tool"], "codex")

    def test_denied_in_the_app_reaches_codex_as_deny(self):
        name = self.new_name()
        self.start_codex(name)
        ev = Events(self.port, self.token)
        self.addCleanup(ev.close)
        self.wait(lambda: self.api("POST", "/v1/send", {"v": 1, "type": "message", "session": name, "text": "RISKY"})[0] == 200)
        card = ev.find(lambda e: e["type"] == "choice" and e["session"] == name)
        self.api("POST", "/v1/send", {"type": "choose", "card": card["card"], "selected": ["2"]})
        ev.find(lambda e: e["type"] == "done" and e["session"] == name and e["summary"] == "not allowed")

    def test_stop_sends_the_abort_key_of_the_profile_only(self):
        name = self.new_name()
        self.start_codex(name)
        s, b = self.api("POST", "/v1/send", {"v": 1, "type": "stop", "session": name})
        self.assertEqual(s, 200, b)
        self.assertEqual(tmux("has-session", "-t", "=hc-" + name).returncode, 0)


for _n in [n for n in dir(E2ETests) if n.startswith("test_")]:
    setattr(CodexEndToEnd, _n, None)   # the inherited tests ran in test_e2e already
for _n in ("test_text_in_answer_as_whole_done_and_the_approval_card", "test_denied_in_the_app_reaches_codex_as_deny",
           "test_stop_sends_the_abort_key_of_the_profile_only"):
    setattr(CodexEndToEnd, _n, vars(unittest.TestCase) and getattr(CodexEndToEnd, _n, None))
