"""Paket B: the request_secret tool of the real hc-mcp process, and the Codex permission hook through the real Unix socket."""
import http.client
import json
import os
import shutil
import sys
import tempfile
import threading
import time
import unittest

from hcchannel import client, config, daemon, hook
from hcchannel.notify import Notifier
from tests.helpers import FakeTmux, enroll
from tests.test_mcp import Shim, ROOT


class RequestSecretTool(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.mkdtemp(prefix="hc-test-bmcp-")
        cls.work = os.path.realpath(os.path.join(cls.tmp, "work"))
        os.makedirs(cls.work)
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(cls.tmp, "s", "c.sock")
        cls.hub, cls.tcp, cls.unix, cls.stop, _ = daemon.serve(cfg, notifier=Notifier({}), token="x" * 40)
        cls.hub.tmux = FakeTmux()
        cls.secret = enroll(cls.hub, "t1", path=cls.work)

    @classmethod
    def tearDownClass(cls):
        cls.stop.set()
        for s in (cls.tcp, cls.unix):
            s.stopping = True
            s.shutdown()
            s.server_close()
        shutil.rmtree(cls.tmp, True)

    def start(self):
        old = self.hub.agents.get("t1")
        s = Shim(self.unix.path, False, self.secret)
        self.addCleanup(s.close)
        r = s.rpc("initialize", {"protocolVersion": "2025-11-25", "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}})
        s.send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        end = time.time() + 5
        while self.hub.agents.get("t1") in (None, old) and time.time() < end:
            time.sleep(0.02)
        return s, r["result"]

    def card(self):
        return [e for e in self.hub.ring if e["type"] == "choice" and e["kind"] == "secret"][-1]

    def test_tool_is_listed_with_a_schema_without_a_value(self):
        s, res = self.start()
        tools = {t["name"]: t for t in s.rpc("tools/list")["result"]["tools"]}
        schema = tools["request_secret"]["inputSchema"]
        self.assertEqual(sorted(schema["properties"]), ["name", "reason", "target"])
        self.assertEqual(schema["required"], ["name"])
        self.assertIn("request_secret", res["instructions"])
        self.assertIn("never", res["instructions"].lower())

    def test_denied_and_ok_arrive_as_channel_messages(self):
        s, _ = self.start()
        r = s.rpc("tools/call", {"name": "request_secret", "arguments": {"name": "STRIPE_KEY", "reason": "Zahlungen"}})["result"]
        self.assertFalse(r["isError"])
        self.assertIn("channel message", r["content"][0]["text"])   # it does not block: the answer comes later
        c = self.card()
        self.assertEqual(c["secret"]["name"], "STRIPE_KEY")
        self.hub.app({"type": "choose", "card": c["card"], "selected": ["deny"]})
        n = s.get()
        self.assertEqual(n["method"], "notifications/claude/channel")
        self.assertEqual(n["params"]["meta"]["kind"], "secret_result")
        self.assertEqual(n["params"]["meta"]["status"], "denied")
        self.assertEqual(n["params"]["meta"]["request_id"], c["secret"]["request"])
        self.assertIn("STRIPE_KEY", n["params"]["content"])
        self.assertIn("denied", n["params"]["content"])
        s.rpc("tools/call", {"name": "request_secret", "arguments": {"name": "DB_PASSWORD"}})
        c = self.card()
        self.hub.app({"type": "choose", "card": c["card"], "selected": ["allow"]})
        self.hub.app({"type": "secret_result", "card": c["card"], "status": "ok"})
        n = s.get()
        self.assertEqual(n["params"]["meta"]["status"], "ok")
        for k, v in n["params"]["meta"].items():
            self.assertRegex(k, r"^[A-Za-z0-9_]+$")
            self.assertIsInstance(v, str)

    def test_bad_name_is_an_error_to_the_ai(self):
        s, _ = self.start()
        r = s.rpc("tools/call", {"name": "request_secret", "arguments": {"name": "not a name", "reason": "x"}})["result"]
        self.assertTrue(r["isError"])
        self.assertIn("bad_field", r["content"][0]["text"])

    def test_a_value_argument_is_never_forwarded(self):
        s, _ = self.start()
        s.rpc("tools/call", {"name": "request_secret", "arguments": {"name": "X_KEY", "value": "sk_live_LEAK", "reason": "r"}})
        self.assertNotIn("sk_live_LEAK", repr(list(self.hub.ring)))


class ShimForwardsNoValue(unittest.TestCase):
    def test_only_name_reason_target_leave_the_shim(self):
        from unittest import mock
        from hcchannel import mcp_shim
        sent = []
        with mock.patch.dict(os.environ, {"HC_SESSION": "t1", "HC_SECRET": "s" * 24}):
            shim = mcp_shim.Shim(out=open(os.devnull, "w"), post=lambda path, obj, **k: sent.append(obj) or {"ok": True, "request": "r"})
        r = shim.tool({"name": "request_secret", "arguments": {"name": "X_KEY", "reason": "r", "target": ".env", "value": "sk_live_LEAK",
                                                               "password": "p"}})
        self.assertFalse(r["isError"])
        self.assertEqual(sorted(sent[0]), ["name", "reason", "reg", "session", "target", "type"])
        self.assertNotIn("LEAK", repr(sent))


class CodexHookOverTheSocket(unittest.TestCase):
    """hc-hook codex with a PermissionRequest on stdin, against the real daemon on a real Unix socket."""

    def test_permission_round_trip(self):
        tmp = tempfile.mkdtemp(prefix="hc-test-bperm-")
        self.addCleanup(shutil.rmtree, tmp, True)
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(tmp, "s", "c.sock")
        hub, tcp, unix, stop, _ = daemon.serve(cfg, notifier=Notifier({}), token="x" * 40)
        self.addCleanup(lambda: (stop.set(), [(s.__setattr__("stopping", True), s.shutdown(), s.server_close()) for s in (tcp, unix)]))
        hub.tmux = FakeTmux()
        sec = enroll(hub, "cx", "codex")
        payload = {"hook_event_name": "PermissionRequest", "session_id": "c", "turn_id": "t", "tool_name": "Bash",
                   "tool_input": {"command": "ls -la", "description": None}, "cwd": "/w", "model": "m", "transcript_path": None}
        import io
        from unittest import mock
        out = io.StringIO()
        env = {"HC_SOCKET": unix.path, "HC_SESSION": "cx", "HC_SECRET": sec}
        result = {}

        def run_hook():
            with mock.patch.dict(os.environ, env), mock.patch("sys.stdin", io.StringIO(json.dumps(payload))), \
                    mock.patch("sys.stdout", out):
                result["rc"] = hook.main(["codex"])
        th = threading.Thread(target=run_hook)
        th.start()
        end = time.time() + 5
        while not [e for e in hub.ring if e["type"] == "choice"] and time.time() < end:
            time.sleep(0.02)
        card = [e for e in hub.ring if e["type"] == "choice"][-1]
        self.assertEqual(card["context"][0], "Befehl ausführen: ls -la")
        hub.app({"type": "choose", "card": card["card"], "selected": ["1"]})
        th.join(5)
        self.assertEqual(result["rc"], 0)
        self.assertEqual(json.loads(out.getvalue())["hookSpecificOutput"]["decision"], {"behavior": "allow"})

    def test_hook_permission_is_not_reachable_over_tcp_without_the_token_and_not_at_all_with_it(self):
        tmp = tempfile.mkdtemp(prefix="hc-test-bperm2-")
        self.addCleanup(shutil.rmtree, tmp, True)
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(tmp, "s", "c.sock")
        hub, tcp, unix, stop, _ = daemon.serve(cfg, notifier=Notifier({}), token="x" * 40)
        self.addCleanup(lambda: (stop.set(), [(s.__setattr__("stopping", True), s.shutdown(), s.server_close()) for s in (tcp, unix)]))
        for hdr in ({}, {"Authorization": "Bearer " + "x" * 40}):
            c = http.client.HTTPConnection("127.0.0.1", tcp.server_address[1], timeout=5)
            c.request("POST", "/v1/hook/permission", "{}", {"Host": "127.0.0.1", **hdr})
            self.assertIn(c.getresponse().status, (401, 403))


if __name__ == "__main__":
    unittest.main()
