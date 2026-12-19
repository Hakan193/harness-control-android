"""hc-hook claude: at the end of a turn (Stop) the field `kontext` is written from the transcript, also without a status line (open point)."""
import io
import json
import os
import tempfile
import unittest
from unittest import mock

from hcchannel import context, hook


def run(payload, usage_dir, tool="claude", name="sess"):
    with mock.patch.object(hook.client, "post", lambda *a, **k: {"ok": True}), \
            mock.patch.object(hook.client, "whoami", lambda: (name, "secret-0123456789ab")), \
            mock.patch.object(context, "USAGE_DIR", usage_dir), \
            mock.patch("sys.stdin", io.StringIO(json.dumps(payload))), mock.patch("sys.stdout", io.StringIO()), mock.patch("sys.stderr", io.StringIO()):
        return hook.main([tool])


class ContextAtTurnEnd(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp()
        self.t = os.path.join(self.d, "t.jsonl")
        with open(self.t, "w") as f:
            f.write(json.dumps({"type": "assistant", "message": {"model": "claude-x", "usage": {"input_tokens": 10, "cache_read_input_tokens": 99_990}}}) + "\n")
        self.u = os.path.join(self.d, "usage")

    def test_stop_writes_the_field_from_the_transcript(self):
        run({"hook_event_name": "Stop", "transcript_path": self.t}, self.u)
        k = json.load(open(os.path.join(self.u, "sess.json")))["kontext"]
        self.assertEqual((k["prozent"], k["geschaetzt"], k["quelle"]), (50.0, True, "transkript"))

    def test_other_events_and_other_tools_write_nothing(self):
        run({"hook_event_name": "UserPromptSubmit", "transcript_path": self.t}, self.u)
        run({"hook_event_name": "Stop", "transcript_path": self.t}, self.u, tool="codex")
        self.assertFalse(os.path.exists(os.path.join(self.u, "sess.json")))

    def test_a_bad_transcript_never_breaks_the_hook(self):
        self.assertEqual(run({"hook_event_name": "Stop", "transcript_path": "/nonexistent/x.jsonl"}, self.u), 0)
        self.assertEqual(run({"hook_event_name": "Stop", "transcript_path": 5}, self.u), 0)


if __name__ == "__main__":
    unittest.main()
