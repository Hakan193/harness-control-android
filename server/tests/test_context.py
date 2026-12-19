"""Context fill for the app: `kontext` in the usage file. Source of the fields: https://code.claude.com/docs/en/statusline."""
import json
import os
import shutil
import tempfile
import unittest

from hcchannel import context


def line(tokens=None, model="claude-opus-5-5", side=False, kind="assistant"):
    u = {"input_tokens": 2, "cache_creation_input_tokens": 1000, "cache_read_input_tokens": tokens - 1002, "output_tokens": 5}
    return json.dumps({"type": kind, "isSidechain": side, "message": {"model": model, "usage": u}})


class ContextTest(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp(prefix="hc-test-ctx-")
        self.addCleanup(shutil.rmtree, self.d, True)

    def transcript(self, *lines):
        p = os.path.join(self.d, "t.jsonl")
        with open(p, "w") as f:
            f.write("\n".join(lines) + "\n")
        return p

    def test_statusline_percentage_is_exact(self):
        k = context.from_statusline({"context_window": {"used_percentage": 63, "context_window_size": 200000}})
        self.assertEqual((k["prozent"], k["geschaetzt"], k["quelle"]), (63.0, False, "statuszeile"))

    def test_statusline_without_percentage_works_it_out_from_the_tokens(self):
        k = context.from_statusline({"context_window": {"used_percentage": None, "total_input_tokens": 50000, "context_window_size": 200000}})
        self.assertEqual((k["prozent"], k["geschaetzt"]), (25.0, False))

    def test_percent_is_cut_at_100(self):
        self.assertEqual(context.from_statusline({"context_window": {"used_percentage": 131}})["prozent"], 100.0)
        self.assertEqual(context.from_statusline({"context_window": {"total_input_tokens": 300000, "context_window_size": 200000}})["prozent"], 100.0)

    def test_statusline_early_or_after_compact_gives_nothing(self):
        self.assertIsNone(context.from_statusline({"context_window": {"used_percentage": None, "total_input_tokens": 0, "context_window_size": 200000, "current_usage": None}}))
        self.assertIsNone(context.from_statusline({"rate_limits": {}}))
        self.assertIsNone(context.from_statusline("x"))

    def test_transcript_takes_the_last_main_answer_and_is_marked_estimated(self):
        p = self.transcript(line(20000), line(100000), line(190000, side=True), json.dumps({"type": "user", "message": {"content": "hi"}}), "{broken")
        k = context.from_transcript(p)
        self.assertEqual((k["prozent"], k["geschaetzt"], k["quelle"], k["tokens"], k["fenster"]), (50.0, True, "transkript", 100000, 200000))

    def test_transcript_over_200k_means_the_big_window(self):
        self.assertEqual(context.from_transcript(self.transcript(line(310000)))["fenster"], 1_000_000)
        self.assertEqual(context.from_transcript(self.transcript(line(50000, model="claude-opus-5-5[1m]")))["fenster"], 1_000_000)

    def test_transcript_missing_or_empty_gives_nothing(self):
        self.assertIsNone(context.from_transcript(os.path.join(self.d, "none.jsonl")))
        self.assertIsNone(context.from_transcript(self.transcript(json.dumps({"type": "user"}))))

    def test_write_keeps_the_other_fields_and_prefers_the_statusline(self):
        usage = os.path.join(self.d, "usage"); os.makedirs(usage)
        with open(os.path.join(usage, "s1.json"), "w") as f:
            json.dump({"rate_limits": {"five_hour": {"used_percentage": 42}}, "context_window": {"used_percentage": 71}}, f)
        k = context.write("s1", self.transcript(line(100000)), usage)
        self.assertEqual((k["prozent"], k["geschaetzt"]), (71.0, False))
        got = json.load(open(os.path.join(usage, "s1.json")))
        self.assertEqual(got["rate_limits"]["five_hour"]["used_percentage"], 42)
        self.assertEqual(got["kontext"]["prozent"], 71.0)

    def test_write_falls_back_to_the_transcript_and_creates_the_file(self):
        usage = os.path.join(self.d, "usage")
        k = context.write("s2", self.transcript(line(100000)), usage)
        self.assertTrue(k["geschaetzt"])
        self.assertEqual(json.load(open(os.path.join(usage, "s2.json")))["kontext"]["prozent"], 50.0)
        self.assertIsNone(context.write("s3", None, usage))
        self.assertFalse(os.path.exists(os.path.join(usage, "s3.json")))

    def test_write_refuses_a_name_with_a_path(self):
        for bad in ("../x", "a/b", "", ".hidden"):
            with self.assertRaises(ValueError):
                context.write(bad, None, self.d)


if __name__ == "__main__":
    unittest.main()
