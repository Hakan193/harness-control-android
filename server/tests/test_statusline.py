"""hc-statusline (L): the status line of a session started with hc-run keeps Claude Code's JSON for the app (limits: rate_limits.five_hour/seven_day)
and hands it on to the status line command the user had before. Fields: https://code.claude.com/docs/en/statusline (table of rate_limits)."""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

from hcchannel import statusline

JSON = json.dumps({"rate_limits": {"five_hour": {"used_percentage": 42, "resets_at": 4102444800}, "seven_day": {"used_percentage": 61, "resets_at": 4102444800}}})
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


class StatuslineTest(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp(prefix="hc-test-sl-")
        self.addCleanup(shutil.rmtree, self.d, True)

    def test_json_goes_to_the_file_of_the_session(self):
        statusline.run(JSON, {"HC_SESSION": "orchestra"}, [], self.d)
        with open(os.path.join(self.d, "orchestra.json")) as f:
            self.assertEqual(json.load(f)["rate_limits"]["five_hour"]["used_percentage"], 42)

    def test_the_old_command_gets_the_json_and_its_text_is_the_status_line(self):
        out = statusline.run(JSON, {"HC_SESSION": "s1"}, ["sh", "-c", "jq -r '.rate_limits.seven_day.used_percentage' | sed 's/^/week /'"], self.d)
        self.assertEqual(out.strip(), "week 61")

    def test_no_session_no_file_but_the_old_command_still_runs(self):
        out = statusline.run(JSON, {}, ["sh", "-c", "echo still-here"], self.d)
        self.assertEqual(out.strip(), "still-here")
        self.assertEqual(os.listdir(self.d), [])

    def test_a_session_name_with_a_path_writes_nothing(self):
        statusline.run(JSON, {"HC_SESSION": "../evil"}, [], self.d)
        self.assertEqual(os.listdir(self.d), [])
        self.assertFalse(os.path.exists(os.path.join(os.path.dirname(self.d), "evil.json")))

    def test_a_broken_old_command_does_not_break_the_file_or_raise(self):
        out = statusline.run(JSON, {"HC_SESSION": "s2"}, ["/nonexistent/command"], self.d)
        self.assertEqual(out, "")
        self.assertTrue(os.path.exists(os.path.join(self.d, "s2.json")))

    def test_the_started_program_does_it_end_to_end(self):
        env = dict(os.environ, HC_SESSION="e2e", HOME=self.d, PYTHONPATH=ROOT)
        r = subprocess.run([sys.executable, "-I", "-c", "import sys; sys.path.insert(0, %r); from hcchannel import statusline; statusline.main()" % ROOT, "--", "cat"],
                           input=JSON, capture_output=True, text=True, env=env, timeout=20)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(json.loads(r.stdout)["rate_limits"]["seven_day"]["used_percentage"], 61)
        self.assertTrue(os.path.exists(os.path.join(self.d, ".config", "harness-control", "usage", "e2e.json")))


if __name__ == "__main__":
    unittest.main()
