"""0.9.4: a big file through reply (a 69 MB APK arrived, but the tool said "hc-channeld not reachable: timed out").
The daemon copies and scans the file before it answers (69 MB of random data: 6.5 s on the build host); the shim waited only 5 s,
so the agent saw an error although the message went out, and sent the file again. Only a throw-away daemon on a temp socket."""
import os
import shutil
import tempfile
import time
import unittest
import unittest.mock

from hcchannel import config, daemon, files
from hcchannel.notify import Notifier
from tests.helpers import FakeTmux, enroll
from tests.test_mcp import Shim

SLOW_S = 6.5   # as long as the content scan of the 69 MB APK took


class BigFileReply(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = os.path.realpath(tempfile.mkdtemp(prefix="hc-test-big-"))
        cls.work = os.path.join(cls.tmp, "home", "bots", "one")
        os.makedirs(cls.work)
        cfg = config.load("/nonexistent")
        cfg["listen"]["port"] = 0
        cfg["unix"] = os.path.join(cls.tmp, "s", "c.sock")
        cfg["files"] = {**cfg["files"], "dir": os.path.join(cls.tmp, "state")}
        cls.hub, cls.tcp, cls.unix, cls.stop, _ = daemon.serve(cfg, notifier=Notifier({}), token="x" * 40)
        cls.hub.tmux = FakeTmux()
        cls.hub.home = os.path.join(cls.tmp, "home")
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
        s = Shim(self.unix.path, False, self.secret)
        self.addCleanup(s.close)
        s.rpc("initialize", {"protocolVersion": "2025-11-25", "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}})
        s.send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        return s

    def messages_with_files(self):
        return [e for e in self.hub.ring if e["type"] == "message" and e.get("files")]

    def test_a_slow_copy_is_answered_after_delivery_not_with_a_timeout(self):
        p = os.path.join(self.work, "gross.bin")
        with open(p, "wb") as f:
            f.write(b"hello world, harmless content\n" * 100)
        real = files.secret_like
        def slow(buf, deadline):
            time.sleep(SLOW_S)   # the scan of the first (only) chunk takes as long as the real one
            return real(buf, time.monotonic() + 60)
        before = len(self.messages_with_files())
        s = self.start()
        with unittest.mock.patch.object(files, "secret_like", slow):
            s.send({"jsonrpc": "2.0", "id": 99, "method": "tools/call", "params": {"name": "reply", "arguments": {"text": "APK", "files": [p]}}})
            r = s.get(timeout=40)["result"]
        self.assertEqual(r["content"][0]["text"], "sent", r)
        self.assertFalse(r["isError"])
        self.assertEqual(len(self.messages_with_files()), before + 1)   # delivered exactly once

    def test_when_the_daemon_is_still_busy_the_answer_says_so_and_does_not_invite_a_second_send(self):
        from hcchannel import mcp_shim
        def never(path, obj, timeout=5):
            raise TimeoutError("timed out")
        out = []
        class O:
            def write(self, x): out.append(x)
            def flush(self): pass
        shim = mcp_shim.Shim(out=O(), post=never)
        shim.secret, shim.session = "x", "t1"
        r = shim.tool({"name": "reply", "arguments": {"text": "t", "files": ["/a"]}})
        text = r["content"][0]["text"]
        self.assertNotIn("not reachable", text)
        self.assertIn("still running", text)
        self.assertIn("do not send", text.lower())
        self.assertFalse(r["isError"])


if __name__ == "__main__":
    unittest.main()
