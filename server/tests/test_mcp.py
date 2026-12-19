"""Drives the real hc-mcp process over stdio against an in-process daemon (Unix socket)."""
import json
import os
import queue
import re
import subprocess
import sys
import tempfile
import threading
import time
import unittest
import unittest.mock

from hcchannel import config, daemon
from hcchannel.notify import Notifier
from tests.helpers import FakeTmux, clean_env, enroll

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


class Shim:
    def __init__(self, sock, relay=False, secret=None):
        # TMUX/TMUX_PANE of a FOREIGN session are set on purpose: the shim must ignore them
        env = clean_env(HC_SOCKET=sock, HC_SESSION="t1", PYTHONPATH=ROOT, HC_PERMISSION_RELAY="1" if relay else "0",
                        TMUX_PANE="%999", TMUX="/tmp/tmux-1000/default,1,0")
        env.pop("HC_SECRET", None)
        if relay is None:   # variable not set at all: the default
            env.pop("HC_PERMISSION_RELAY")
        if secret:
            env["HC_SECRET"] = secret
        env["HC_CHANNELS"] = "1" # the parent is this test, not Claude with its switch
        self.p = subprocess.Popen([sys.executable, "-m", "hcchannel.mcp_shim"], stdin=subprocess.PIPE,
                                  stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, env=env, cwd=ROOT)
        self.q = queue.Queue()
        threading.Thread(target=self._pump, daemon=True).start()
        self.n = 0

    def _pump(self):
        for line in self.p.stdout:
            self.q.put(json.loads(line))

    def send(self, obj):
        self.p.stdin.write(json.dumps(obj) + "\n")
        self.p.stdin.flush()

    def rpc(self, method, params=None):
        self.n += 1
        self.send({"jsonrpc": "2.0", "id": self.n, "method": method, "params": params or {}})
        return self.get()

    def get(self, timeout=5):
        return self.q.get(timeout=timeout)

    def close(self):
        self.p.stdin.close()
        self.p.wait(5)
        self.p.stderr.close()
        self.p.stdout.close()


class McpTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.mkdtemp(prefix="hc-test-mcp-")
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(cls.tmp, "s", "c.sock")
        cls.hub, cls.tcp, cls.unix, cls.stop, _ = daemon.serve(cfg, notifier=Notifier({}), token="x" * 40)
        cls.hub.tmux = FakeTmux()
        cls.secret = enroll(cls.hub, "t1")

    @classmethod
    def tearDownClass(cls):
        cls.stop.set()
        for s in (cls.tcp, cls.unix):
            s.stopping = True
            s.shutdown()
            s.server_close()

    def start(self, relay=False):
        old = self.hub.agents.get("t1")   # stream of the previous test's shim, may still be closing
        s = Shim(self.unix.path, relay, self.secret)
        self.addCleanup(s.close)
        r = s.rpc("initialize", {"protocolVersion": "2026-07-28", "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}})
        s.send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        self.wait(lambda: self.hub.agents.get("t1") not in (None, old))  # OUR stream, not the stale one
        return s, r["result"]

    def wait(self, cond, t=5):
        end = time.time() + t
        while time.time() < end:
            if cond():
                return
            time.sleep(0.02)
        self.fail("timeout")

    def test_initialize_declares_channel_and_avoids_unsupported_revision(self):
        s, res = self.start()
        self.assertIn("claude/channel", res["capabilities"]["experimental"])
        self.assertNotIn("claude/channel/permission", res["capabilities"]["experimental"])
        self.assertIn("tools", res["capabilities"])
        self.assertNotEqual(res["protocolVersion"], "2026-07-28")
        self.assertEqual(res["serverInfo"]["name"], "harness-control")
        self.assertIn("reply", res["instructions"])

    def test_without_registration_secret_the_shim_has_no_channel(self):
        before = dict(self.hub.sessions)
        s = Shim(self.unix.path)
        self.addCleanup(s.close)
        s.rpc("initialize", {"protocolVersion": "2025-11-25", "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}})
        s.send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        r = s.rpc("tools/call", {"name": "reply", "arguments": {"text": "x"}})["result"]
        self.assertTrue(r["isError"])
        self.assertIn("hc-run", r["content"][0]["text"])
        self.assertEqual(self.hub.sessions, before)

    def test_tools_list_and_unknown_method(self):
        s, _ = self.start()
        names = [t["name"] for t in s.rpc("tools/list")["result"]["tools"]]
        self.assertEqual(names, ["reply", "download_attachment", "ask", "request_secret", "done"])
        self.assertEqual(s.rpc("discover/whatever")["error"]["code"], -32601)
        self.assertEqual(s.rpc("ping")["result"], {})

    def test_app_message_arrives_as_channel_notification(self):
        s, _ = self.start()
        text = "Grüße ä ö ü\nzweite Zeile " + "x" * 100
        self.hub.app({"type": "message", "session": "t1", "text": text, "id": "m1"})
        n = s.get()
        self.assertEqual(n["method"], "notifications/claude/channel")
        self.assertEqual(n["params"]["content"], text)
        meta = n["params"]["meta"]
        self.assertEqual((meta["chat_id"], meta["kind"], meta["msg_id"]), ("t1", "message", "m1"))
        for k, v in meta.items():  # docs: keys = letters, digits, underscore; values strings
            self.assertRegex(k, r"^[A-Za-z0-9_]+$")
            self.assertIsInstance(v, str)

    def test_reply_tool_reaches_app_and_ask_answer_comes_back(self):
        s, _ = self.start()
        r = s.rpc("tools/call", {"name": "reply", "arguments": {"text": "Fertig, siehe oben"}})["result"]
        self.assertFalse(r["isError"])
        self.assertEqual([e for e in self.hub.ring if e["type"] == "message" and e["role"] == "assistant"][-1]["text"], "Fertig, siehe oben")
        r = s.rpc("tools/call", {"name": "ask", "arguments": {"question": "Welche?", "options": ["Eins", "Zwei"]}})["result"]
        self.assertFalse(r["isError"])
        card = [e for e in self.hub.ring if e["type"] == "choice"][-1]
        self.hub.app({"type": "choose", "card": card["card"], "selected": ["2"]})
        n = s.get()
        self.assertEqual((n["params"]["content"], n["params"]["meta"]["kind"], n["params"]["meta"]["card_id"]),
                         ("Zwei", "answer", card["card"]))

    def test_done_tool_and_bad_tool(self):
        s, _ = self.start()
        before = len([e for e in self.hub.ring if e["type"] == "done"])
        self.assertFalse(s.rpc("tools/call", {"name": "done", "arguments": {"summary": "ok"}})["result"]["isError"])
        self.hub.last_done.clear()
        self.assertEqual(len([e for e in self.hub.ring if e["type"] == "done"]), before + 1)
        self.assertTrue(s.rpc("tools/call", {"name": "rm", "arguments": {}})["result"]["isError"])

    def test_permission_relay_is_on_by_default_and_hook_owned_tools_are_not_relayed(self):
        """The documented relay is the main path for allow/deny; AskUserQuestion and plan approval come via hooks."""
        os.environ.pop("HC_PERMISSION_RELAY", None)
        s0 = Shim(self.unix.path, relay=None, secret=self.secret)
        self.addCleanup(s0.close)
        res = s0.rpc("initialize", {"protocolVersion": "2025-11-25", "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}})
        self.assertIn("claude/channel/permission", res["result"]["capabilities"]["experimental"])
        s0.send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        self.wait(lambda: self.hub.agents.get("t1"))
        before = len([e for e in self.hub.ring if e["type"] == "choice"])
        for tool in ("AskUserQuestion", "ExitPlanMode"):
            s0.send({"jsonrpc": "2.0", "method": "notifications/claude/channel/permission_request",
                     "params": {"request_id": "abcde", "tool_name": tool, "description": "d", "input_preview": "{}"}})
        s0.send({"jsonrpc": "2.0", "method": "notifications/claude/channel/permission_request",
                 "params": {"request_id": "fghij", "tool_name": "Bash", "description": "d", "input_preview": "{}"}})
        self.wait(lambda: len([e for e in self.hub.ring if e["type"] == "choice"]) > before)
        cards = [e for e in self.hub.ring if e["type"] == "choice"][before:]
        self.assertEqual([c["title"] for c in cards], ["Allow Bash?"])

    def test_a_verdict_may_only_name_an_open_unanswered_request(self):
        import io
        from hcchannel import mcp_shim
        out = io.StringIO()
        with unittest.mock.patch.dict("os.environ", {"HC_SESSION": "t1", "HC_SECRET": "s" * 24}):
            shim = mcp_shim.Shim(out=out, post=lambda *a, **k: {"ok": True})
        verdict = {"type": "verdict", "request_id": "abcde", "behavior": "allow"}
        shim.on_event(verdict)                                         # never announced by Claude Code
        self.assertEqual(out.getvalue(), "")
        shim.handle({"method": "notifications/claude/channel/permission_request",
                     "params": {"request_id": "abcde", "tool_name": "Bash", "description": "d", "input_preview": "{}"}})
        shim.on_event({**verdict, "request_id": "fghij"})              # another id
        self.assertEqual(out.getvalue(), "")
        shim.on_event(verdict)
        self.assertEqual(json.loads(out.getvalue())["params"], {"request_id": "abcde", "behavior": "allow"})
        out.truncate(0)
        shim.on_event(verdict)                                         # answered once: a repeat is dropped
        self.assertEqual(out.getvalue(), "")

    def test_attachments_reach_claude_in_meta_only(self):
        import io
        from hcchannel import mcp_shim
        out = io.StringIO()
        with unittest.mock.patch.dict("os.environ", {"HC_SESSION": "t1", "HC_SECRET": "s" * 24}):
            shim = mcp_shim.Shim(out=out, post=lambda *a, **k: {"ok": True})
        att = {"id": "0123456789abcdef", "name": "pic.png", "mime": "image/png", "size": 24, "image": True,
               "path": "/home/x/.local/share/harness-control/inbox/t1/0123456789abcdef_pic.png"}
        shim.on_event({"type": "message", "id": "m1", "text": "schau mal", "attachment": att})
        n = json.loads(out.getvalue().splitlines()[-1])["params"]
        self.assertEqual(n["content"], "schau mal")                      # the path is not in the (forgeable) text
        meta = n["meta"]
        self.assertEqual((meta["attachment_id"], meta["attachment_kind"], meta["attachment_mime"], meta["image_path"]),
                         ("0123456789abcdef", "image", "image/png", att["path"]))
        for k, v in meta.items():
            self.assertRegex(k, r"^[A-Za-z0-9_]+$")
            self.assertIsInstance(v, str)
        out.truncate(0)
        out.seek(0)
        shim.on_event({"type": "message", "id": "m2", "text": "", "attachment": {**att, "image": False, "mime": "text/plain", "name": "a.txt"}})
        meta2 = json.loads(out.getvalue().splitlines()[-1])["params"]["meta"]
        self.assertNotIn("image_path", meta2)                            # only pictures carry a path; others use download_attachment
        self.assertEqual((meta2["attachment_kind"], meta2["attachment_id"]), ("file", "0123456789abcdef"))

    def test_a_repeated_request_id_is_never_answered(self):
        import io
        from hcchannel import mcp_shim
        out = io.StringIO()
        with unittest.mock.patch.dict("os.environ", {"HC_SESSION": "t1", "HC_SECRET": "s" * 24}):
            shim = mcp_shim.Shim(out=out, post=lambda *a, **k: {"ok": True})
        req = {"method": "notifications/claude/channel/permission_request",
               "params": {"request_id": "abcde", "tool_name": "Bash", "description": "d", "input_preview": "{}"}}
        shim.handle(req)
        with unittest.mock.patch("sys.stderr", io.StringIO()) as err:
            shim.handle(req)                                           # the same id again
        self.assertIn("repeated", err.getvalue())
        shim.on_event({"type": "verdict", "request_id": "abcde", "behavior": "allow"})
        self.assertEqual(out.getvalue(), "")                           # Claude Code would drop it: we do not send it
        for i in range(300):                                           # the open set stays small
            shim.handle({**req, "params": {**req["params"], "request_id": "id%03d" % i}})
        self.assertLessEqual(len(shim.pending), 200)

    def test_the_session_says_approvals_are_relay_only_after_a_real_relay_exchange(self):
        """Not by version: "relay" only once Claude Code really sent a permission request; "terminal" again at once when
        the shim goes away (not after the next keepalive)."""
        old = self.hub.agents.get("t1")
        s = Shim(self.unix.path, relay=True, secret=self.secret)
        s.rpc("initialize", {"protocolVersion": "2025-11-25", "capabilities": {},
                             "clientInfo": {"name": "claude-code", "version": "2.1.333"}})   # a new version proves nothing
        s.send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        self.wait(lambda: self.hub.agents.get("t1") not in (None, old))
        time.sleep(0.3)
        self.assertEqual(self.hub.sessions["t1"]["approvals"], "terminal")
        s.send({"jsonrpc": "2.0", "method": "notifications/claude/channel/permission_request",
                "params": {"request_id": "qwert", "tool_name": "Bash", "description": "d", "input_preview": "{}"}})
        self.wait(lambda: self.hub.sessions["t1"]["approvals"] == "relay")
        s.close()
        t0 = time.time()
        self.wait(lambda: self.hub.sessions["t1"]["approvals"] == "terminal", t=3)
        self.assertLess(time.time() - t0, 3)                              # keepalive would be 15 s
        s2 = Shim(self.unix.path, relay=False, secret=self.secret)        # HC_PERMISSION_RELAY=0: requests are ignored
        self.addCleanup(s2.close)
        old = self.hub.agents.get("t1")
        s2.rpc("initialize", {"protocolVersion": "2025-11-25", "capabilities": {}, "clientInfo": {"name": "t", "version": "2.1.333"}})
        s2.send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        self.wait(lambda: self.hub.agents.get("t1") not in (None, old))
        s2.send({"jsonrpc": "2.0", "method": "notifications/claude/channel/permission_request",
                 "params": {"request_id": "asdfg", "tool_name": "Bash", "description": "d", "input_preview": "{}"}})
        time.sleep(0.5)
        self.assertEqual(self.hub.sessions["t1"]["approvals"], "terminal")

    def test_permission_relay_is_opt_in_and_round_trips(self):
        s, res = self.start(relay=True)
        n0 = len([e for e in self.hub.ring if e["type"] == "choice" and e["source"] == "permission"])
        self.assertIn("claude/channel/permission", res["capabilities"]["experimental"])
        s.send({"jsonrpc": "2.0", "method": "notifications/claude/channel/permission_request",
                "params": {"request_id": "abcde", "tool_name": "Bash", "description": "Run shell command",
                           "input_preview": "{\"command\":\"ls\"}"}})
        self.wait(lambda: len([e for e in self.hub.ring if e["type"] == "choice" and e["source"] == "permission"]) > n0)
        card = [e for e in self.hub.ring if e["type"] == "choice" and e["source"] == "permission"][-1]
        self.assertIn("Befehl ausführen: ls", card["context"])
        self.hub.app({"type": "choose", "card": card["card"], "selected": ["allow"]})
        n = s.get()
        self.assertEqual(n["method"], "notifications/claude/channel/permission")
        self.assertEqual(n["params"], {"request_id": "abcde", "behavior": "allow"})


if __name__ == "__main__":
    unittest.main()
