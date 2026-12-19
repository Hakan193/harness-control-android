"""Paket B: `hc-hook install <tool>` writes the hook entries into the tool's own settings file, without touching anything else."""
import json
import os
import stat
import tempfile
import unittest
from unittest import mock

from hcchannel import hook, setup

HERE = os.path.dirname(__file__)
EXAMPLES = os.path.join(os.path.dirname(HERE), "examples")


class SetupTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="hc-test-setup-")
        self.file = os.path.join(self.tmp, "sub", "hooks.json")

    def read(self, f=None):
        with open(f or self.file, encoding="utf-8") as fh:
            return json.load(fh)

    def install(self, tool="codex", *extra):
        with mock.patch("sys.stdout"), mock.patch("sys.stderr"):
            return setup.main([tool, "--file", self.file, *extra])

    def commands(self, doc, tool="codex"):
        return {ev: [h["command"] for g in groups for h in g["hooks"]] for ev, groups in doc["hooks"].items()}

    def test_codex_fresh_file(self):
        self.assertEqual(self.install(), 0)
        doc = self.read()
        self.assertEqual(sorted(doc["hooks"]), sorted(["SessionStart", "UserPromptSubmit", "PostToolUse", "PermissionRequest", "Stop",
                                                       "Interrupt", "SubagentStart", "SubagentStop", "SessionEnd"]))
        for ev, cmds in self.commands(doc).items():
            self.assertEqual(cmds, ["hc-hook codex"], ev)
        # seconds (Codex): the permission hook waits for the user, Interrupt/SessionEnd may be 3 s at most
        t = {ev: g[0]["hooks"][0]["timeout"] for ev, g in doc["hooks"].items()}
        self.assertEqual(t["PermissionRequest"], 120)
        self.assertLessEqual(t["SessionEnd"], 3)
        self.assertLessEqual(t["Interrupt"], 3)
        self.assertEqual(stat.S_IMODE(os.stat(self.file).st_mode), 0o600)
        self.assertEqual(doc["hooks"]["PermissionRequest"][0]["hooks"][0]["type"], "command")

    def test_idempotent_and_no_second_backup(self):
        self.install()
        first = open(self.file, "rb").read()
        self.install()
        self.assertEqual(open(self.file, "rb").read(), first)
        self.assertFalse(os.path.exists(self.file + ".hc-bak"))   # nothing existed before the first run

    def test_foreign_entries_and_keys_stay_and_the_old_file_is_kept_once(self):
        os.makedirs(os.path.dirname(self.file))
        old = {"description": "mine", "hooks": {"PreToolUse": [{"matcher": "Bash", "hooks": [{"type": "command", "command": "guard.sh"}]}],
                                                 "Stop": [{"hooks": [{"type": "command", "command": "notify-me.sh"}]}]}}
        with open(self.file, "w") as f:
            json.dump(old, f)
        self.install()
        doc = self.read()
        self.assertEqual(doc["description"], "mine")
        self.assertEqual(doc["hooks"]["PreToolUse"], old["hooks"]["PreToolUse"])
        self.assertEqual(self.commands(doc)["Stop"], ["notify-me.sh", "hc-hook codex"])
        self.assertEqual(self.read(self.file + ".hc-bak"), old)
        doc = self.read()
        del doc["hooks"]["Stop"][1]            # someone removed our Stop entry: the next run writes again
        with open(self.file, "w") as f:
            json.dump(doc, f)
        self.install()
        self.assertEqual(self.commands(self.read())["Stop"], ["notify-me.sh", "hc-hook codex"])
        self.assertEqual(self.read(self.file + ".hc-bak"), old)   # the first copy is never overwritten

    def test_broken_json_is_refused_and_left_alone(self):
        os.makedirs(os.path.dirname(self.file))
        with open(self.file, "w") as f:
            f.write("{not json")
        self.assertEqual(self.install(), 1)
        self.assertEqual(open(self.file).read(), "{not json")
        for bad in ("[]", '{"hooks": []}', '{"hooks": {"Stop": {}}}'):
            with open(self.file, "w") as f:
                f.write(bad)
            self.assertEqual(self.install(), 1, bad)
            self.assertEqual(open(self.file).read(), bad)

    def test_dry_run_writes_nothing(self):
        self.assertEqual(self.install("codex", "--dry-run"), 0)
        self.assertFalse(os.path.exists(self.file))

    def test_gemini_in_milliseconds_and_qwen(self):
        self.install("gemini")
        doc = self.read()
        self.assertEqual(sorted(doc["hooks"]), ["AfterAgent", "BeforeAgent", "Notification", "SessionEnd", "SessionStart"])
        self.assertEqual(doc["hooks"]["AfterAgent"][0]["hooks"][0]["command"], "hc-hook gemini")
        self.assertEqual(doc["hooks"]["AfterAgent"][0]["hooks"][0]["timeout"], 5000)
        os.unlink(self.file)
        self.install("qwen")
        doc = self.read()
        self.assertEqual(sorted(doc["hooks"]), ["SessionEnd", "SessionStart", "Stop", "SubagentStart", "SubagentStop", "UserPromptSubmit"])

    def test_unknown_tool(self):
        self.assertEqual(self.install("nothing"), 2)

    def test_hc_hook_install_goes_to_setup(self):
        with mock.patch.object(setup, "main", return_value=7) as m:
            self.assertEqual(hook.main(["install", "codex", "--dry-run"]), 7)
        m.assert_called_once_with(["codex", "--dry-run"])

    def test_default_files(self):
        self.assertEqual(setup.default_file("codex"), os.path.expanduser("~/.codex/hooks.json"))
        with mock.patch.dict(os.environ, {"CODEX_HOME": "/x/codex"}):
            self.assertEqual(setup.default_file("codex"), "/x/codex/hooks.json")
        self.assertEqual(setup.default_file("gemini"), os.path.expanduser("~/.gemini/settings.json"))

    def test_the_shipped_examples_are_what_install_writes(self):
        for tool, name in (("codex", "codex-hooks.json"), ("gemini", "gemini-settings.json"), ("qwen", "qwen-settings.json")):
            self.assertEqual(setup.build(tool, {}), self.read(os.path.join(EXAMPLES, name)), tool)

    def test_claude_example_has_the_new_hooks_and_the_secret_tool(self):
        doc = self.read(os.path.join(EXAMPLES, "claude-settings.json"))
        for ev in ("SessionStart", "SubagentStart", "SubagentStop", "UserPromptSubmit", "Stop", "SessionEnd"):
            self.assertIn(ev, doc["hooks"])
        self.assertIn("mcp__harness-control__request_secret", doc["permissions"]["allow"])


if __name__ == "__main__":
    unittest.main()
