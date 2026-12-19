"""hc-run must not guess the tool from a launcher (npx, node, bunx ...): a wrong tool means a wrong profile and wrong state rules."""
import os
import tempfile
import unittest
from unittest import mock

from hcchannel import run


class RunToolTests(unittest.TestCase):
    def call(self, argv):
        with mock.patch.object(run.subprocess, "run", side_effect=AssertionError("tmux was started")), \
                mock.patch("sys.stderr"):
            return run.main(argv)

    def test_a_launcher_needs_an_explicit_tool(self):
        for launcher in ("npx", "node", "bunx", "bun", "pnpm", "uvx", "python3", "env", "/usr/bin/npx", "deno", "sh"):
            with self.assertRaises(SystemExit) as e:
                self.call(["-d", "w", "--", launcher, "@anthropic-ai/claude-code"])
            self.assertEqual(e.exception.code, 2, launcher)

    def test_a_named_tool_or_a_direct_command_is_fine(self):
        calls = []

        def fake(argv, **kw):
            calls.append(argv)
            return mock.Mock(returncode=1 if "has-session" in argv else 0, stderr="", stdout="")
        with mock.patch.object(run.subprocess, "run", fake), mock.patch.object(run.client, "post", return_value={"ok": True}), \
                mock.patch.object(run, "STARTER_WAIT", 0), mock.patch.dict(os.environ, {"HC_CONFIG_DIR": tempfile.mkdtemp(prefix="hc-test-run-")}):
            self.assertEqual(run.main(["-d", "--tool", "claude", "w", "--", "npx", "claude-code"]), 0)
            self.assertEqual(run.main(["-d", "w2", "--", "claude"]), 0)
        envs = [" ".join(c) for c in calls if "new-session" in c]
        self.assertIn("HC_TOOL=claude", envs[0])
        self.assertIn("HC_TOOL=claude", envs[1])


if __name__ == "__main__":
    unittest.main()
