"""Package B: limits of Codex and Antigravity into ~/.config/harness-control/usage/<session>.json (the app reads it).

Sources of the samples (nothing here was recorded from a real call, nobody is signed in on this server, no real call is made):
  Codex   RateLimitWindow.ts / RateLimitSnapshot.ts of openai/codex (codex-rs/app-server-protocol/schema/typescript/v2, read 15.12.2026): windows {usedPercent, windowDurationMins, resetsAt};
          wrapper rateLimits / rateLimitsByLimitId and the error code -32600 with error.data.reason "usageUnavailable" from codex-rs/app-server/README.md;
          handshake (initialize, initialized, JSONL on stdio) from https://learn.chatgpt.com/docs/app-server
  Agy     https://antigravity.google/docs/cli/commands/usage names `agy usage --json` and "model group, limit, left (percent or count), reset time" but NO field names:
          the sample is SYNTHETIC and the parser accepts only what it can read with certainty
"""
import json
import os
import shutil
import stat
import sys
import tempfile
import textwrap
import time
import unittest

from hcchannel import usage
from tests.helpers import FakeTmux, enroll
from tests.test_daemon import make_hub

RESETS5, RESETS7 = 1797164400, 1797600000
CODEX_RESULT = {"rateLimits": {"limitId": "codex", "limitName": None, "primary": {"usedPercent": 25, "windowDurationMins": 300, "resetsAt": RESETS5},
                               "secondary": {"usedPercent": 61.5, "windowDurationMins": 10080, "resetsAt": RESETS7}, "credits": None,
                               "individualLimit": None, "spendControlReached": None, "planType": "plus", "rateLimitReachedType": None},
                "rateLimitsByLimitId": {"codex": {"limitId": "codex"}}}


class CodexNormalize(unittest.TestCase):
    def test_the_documented_shape(self):
        d = usage.normalize_codex(CODEX_RESULT)
        self.assertEqual(d["primary"], {"usedPercent": 25, "windowDurationMins": 300, "resetsAt": RESETS5})
        self.assertEqual(d["secondary"], {"usedPercent": 61.5, "windowDurationMins": 10080, "resetsAt": RESETS7})
        self.assertEqual((d["quelle"], d["estimated"], d["planType"]), ("offiziell", False, "plus"))

    def test_a_snapshot_without_the_wrapper_and_one_from_the_by_id_map(self):
        snap = CODEX_RESULT["rateLimits"]
        self.assertEqual(usage.normalize_codex(snap)["primary"]["usedPercent"], 25)
        self.assertEqual(usage.normalize_codex({"rateLimitsByLimitId": {"codex": snap}})["secondary"]["usedPercent"], 61.5)
        self.assertEqual(usage.normalize_codex({"rateLimits": None, "rateLimitsByLimitId": {"x": {"primary": None, "secondary": None}, "codex": snap}})["primary"]["usedPercent"], 25)

    def test_a_window_with_null_parts_and_one_window_only(self):
        d = usage.normalize_codex({"rateLimits": {"primary": {"usedPercent": 3, "windowDurationMins": None, "resetsAt": None}, "secondary": None}})
        self.assertEqual(d["primary"], {"usedPercent": 3, "windowDurationMins": None, "resetsAt": None})
        self.assertNotIn("secondary", d)

    def test_nothing_readable_is_none_never_a_made_up_zero(self):
        for bad in (None, [], "x", {}, {"rateLimits": {}}, {"rateLimits": {"primary": None, "secondary": None, "individualLimit": {"unit": "usd"}}},
                    {"rateLimits": {"primary": {"usedPercent": "50"}}}, {"rateLimits": {"primary": {"usedPercent": True}}},
                    {"rateLimits": {"primary": {"usedPercent": -1}}}, {"rateLimits": {"primary": {"usedPercent": 101}}},
                    {"rateLimits": {"primary": {"usedPercent": float("nan")}}}, {"rateLimits": {"primary": {"windowDurationMins": 300}}}):
            self.assertIsNone(usage.normalize_codex(bad), bad)

    def test_a_bad_part_of_a_window_is_dropped_not_the_window(self):
        d = usage.normalize_codex({"rateLimits": {"primary": {"usedPercent": 10, "windowDurationMins": "x", "resetsAt": -5}}})
        self.assertEqual(d["primary"], {"usedPercent": 10, "windowDurationMins": None, "resetsAt": None})


AGY_SAMPLE = [  # SYNTHETIC: field names guessed, see the module doc
    {"modelGroup": "Gemini Pro", "window": "5-hour", "remainingPercent": 70, "resetsAt": RESETS5},
    {"modelGroup": "Gemini Pro", "window": "weekly", "remainingPercent": 40, "resetsAt": RESETS7},
    {"modelGroup": "Flash", "window": "5-hour", "remainingPercent": 90, "resetsAt": RESETS5 + 60},
]


class AgyNormalize(unittest.TestCase):
    def test_the_tightest_row_of_each_window_wins_and_remaining_becomes_used(self):
        d = usage.normalize_agy({"limits": AGY_SAMPLE})
        self.assertEqual(d["primary"], {"usedPercent": 30, "windowDurationMins": 300, "resetsAt": RESETS5})
        self.assertEqual(d["secondary"], {"usedPercent": 60, "windowDurationMins": 10080, "resetsAt": RESETS7})
        self.assertEqual((d["quelle"], d["estimated"]), ("offiziell", False))
        self.assertEqual(usage.normalize_agy(AGY_SAMPLE)["primary"]["usedPercent"], 30)           # a bare list too

    def test_used_percent_and_iso_reset_times(self):
        d = usage.normalize_agy([{"group": "x", "period": "5 hour", "usedPercent": 12, "resetAt": "2026-12-15T20:00:00Z"}])
        self.assertEqual(d["primary"]["usedPercent"], 12)
        self.assertEqual(d["primary"]["resetsAt"], 1797364800)

    def test_a_row_it_cannot_place_is_never_guessed(self):
        for bad in (None, {}, [], "x", [{"remainingPercent": 70}], [{"window": "daily", "remainingPercent": 70}], [{"window": "5-hour"}],
                    [{"window": "5-hour", "remainingPercent": "70"}], [{"window": "5-hour", "remainingPercent": 170}],
                    [{"window": "5-hour", "remaining": 30, "limit": 50}]):     # a count is not a percent: no number is made up
            self.assertIsNone(usage.normalize_agy(bad), bad)


FAKE_APP_SERVER = textwrap.dedent('''
    import json, sys
    RESULT = json.loads(%r)
    mode = sys.argv[1]
    for line in sys.stdin:
        m = json.loads(line)
        if m.get("method") == "initialize":
            print(json.dumps({"id": m["id"], "result": {"userAgent": "fake", "platformFamily": "unix", "platformOs": "linux"}}), flush=True)
        elif m.get("method") == "account/rateLimits/read":
            if mode == "ok":
                print(json.dumps({"method": "account/rateLimits/updated", "params": {}}), flush=True)    # a notification in between
                print(json.dumps({"id": m["id"], "result": RESULT}), flush=True)
            elif mode == "unavailable":
                print(json.dumps({"id": m["id"], "error": {"code": -32600, "message": "usage unavailable", "data": {"reason": "usageUnavailable"}}}), flush=True)
            elif mode == "hang":
                import time; time.sleep(60)
            elif mode == "junk":
                print("not json", flush=True)
                print(json.dumps({"id": m["id"], "result": {"x": 1}}), flush=True)
''' % json.dumps(CODEX_RESULT))


class CodexProcess(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="hc-test-usage-")
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.script = os.path.join(self.tmp, "fake.py")
        with open(self.script, "w") as f:
            f.write(FAKE_APP_SERVER)

    def run_mode(self, mode, timeout=5):
        return usage.codex_limits([sys.executable, self.script, mode], timeout=timeout)

    def test_handshake_and_the_documented_answer(self):
        d = self.run_mode("ok")
        self.assertEqual((d["primary"]["usedPercent"], d["secondary"]["windowDurationMins"]), (25, 10080))

    def test_not_available_hanging_and_junk_give_none(self):
        self.assertIsNone(self.run_mode("unavailable"))
        t = time.time()
        self.assertIsNone(self.run_mode("hang", timeout=1.5))
        self.assertLess(time.time() - t, 6)                                                   # the process is killed, nobody waits for it
        self.assertIsNone(self.run_mode("junk"))

    def test_no_codex_installed(self):
        self.assertIsNone(usage.codex_limits(["/nonexistent/codex", "app-server"]))
        with unittest.mock.patch.object(usage, "find_tool", return_value=None):
            self.assertIsNone(usage.codex_limits())

    def test_the_handshake_is_what_the_docs_show(self):
        sent = []

        class P:
            stdin = type("W", (), {"write": lambda s, t: sent.append(json.loads(t)), "flush": lambda s: None, "close": lambda s: None})()
            stdout = None

            def kill(self): pass
            def wait(self, *a, **k): return 0
        replies = iter([{"id": 0, "result": {}}, {"id": 1, "result": CODEX_RESULT}])
        with unittest.mock.patch.object(usage, "_spawn", return_value=P()), unittest.mock.patch.object(usage, "_read", lambda p, dl: next(replies, None)):
            self.assertEqual(usage.codex_limits(["codex", "app-server"])["primary"]["usedPercent"], 25)
        self.assertEqual([m.get("method") for m in sent], ["initialize", "initialized", "account/rateLimits/read"])
        self.assertEqual((sent[0]["id"], sent[0]["params"]["clientInfo"]["name"]), (0, "harness-control"))
        self.assertNotIn("id", sent[1])                                                       # a notification


class AgyProcess(unittest.TestCase):
    def test_runs_agy_usage_json_and_parses_it(self):
        calls = []

        def run(argv, **kw):
            calls.append(argv)
            return unittest.mock.Mock(returncode=0, stdout=json.dumps({"limits": AGY_SAMPLE}))
        with unittest.mock.patch.object(usage.subprocess, "run", run), unittest.mock.patch.object(usage, "find_tool", return_value="/x/agy"):
            self.assertEqual(usage.agy_limits()["primary"]["usedPercent"], 30)
        self.assertEqual(calls, [["/x/agy", "usage", "--json"]])

    def test_not_signed_in_or_not_json_or_not_installed(self):
        for rc, out in ((1, "please sign in"), (0, "not json"), (0, ""), (0, "{}")):
            with unittest.mock.patch.object(usage.subprocess, "run", return_value=unittest.mock.Mock(returncode=rc, stdout=out)), \
                    unittest.mock.patch.object(usage, "find_tool", return_value="/x/agy"):
                self.assertIsNone(usage.agy_limits(), (rc, out))
        with unittest.mock.patch.object(usage, "find_tool", return_value=None):
            self.assertIsNone(usage.agy_limits())
        with unittest.mock.patch.object(usage.subprocess, "run", side_effect=usage.subprocess.TimeoutExpired("agy", 1)), \
                unittest.mock.patch.object(usage, "find_tool", return_value="/x/agy"):
            self.assertIsNone(usage.agy_limits())


class WriteFile(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="hc-test-usagew-")
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.dir = os.path.join(self.tmp, "usage")

    def test_private_atomic_and_readable_by_the_app(self):
        doc = usage.normalize_codex(CODEX_RESULT)
        p = usage.write("work", doc, self.dir, now=1797100000)
        self.assertEqual(p, os.path.join(self.dir, "work.json"))
        self.assertEqual(stat.S_IMODE(os.stat(p).st_mode), 0o600)
        self.assertEqual(stat.S_IMODE(os.stat(self.dir).st_mode), 0o700)
        got = json.load(open(p))
        self.assertEqual(got["primary"]["usedPercent"], 25)                                    # the Codex format the app reads
        self.assertEqual((got["quelle"], got["estimated"], got["stand"]), ("offiziell", False, 1797100000))
        self.assertEqual([n for n in os.listdir(self.dir) if n != "work.json"], [])            # no temp file left

    def test_an_estimate_is_marked_both_ways(self):
        got = json.load(open(usage.write("w", {**usage.normalize_codex(CODEX_RESULT), "quelle": "geschaetzt"}, self.dir)))
        self.assertEqual((got["quelle"], got["estimated"]), ("geschaetzt", True))

    def test_only_plain_session_names(self):
        for bad in ("../x", "a/b", "", "x" * 65, ".", "..", "a b"):
            self.assertIsNone(usage.write(bad, {"primary": {"usedPercent": 1}}, self.dir), bad)
        self.assertFalse(os.path.exists(self.dir))

    def test_a_link_as_target_is_replaced_not_followed(self):
        os.makedirs(self.dir, mode=0o700)
        victim = os.path.join(self.tmp, "victim")
        open(victim, "w").write("keep")
        os.symlink(victim, os.path.join(self.dir, "work.json"))
        usage.write("work", usage.normalize_codex(CODEX_RESULT), self.dir)
        self.assertEqual(open(victim).read(), "keep")


class HubUsage(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="hc-test-usageh-")
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.hub, _ = make_hub(FakeTmux(), notify=False)
        self.hub.usage_dir = os.path.join(self.tmp, "usage")
        self.calls = []
        self.doc = usage.normalize_codex(CODEX_RESULT)

        def fetch():
            self.calls.append(1)
            return self.doc
        self.hub.usage_fetchers = {"codex": fetch, "agy": fetch, "antigravity": fetch}
        self.cx = enroll(self.hub, "cx", "codex")
        self.cl = enroll(self.hub, "cl", "claude")

    def done(self, sec=None, tool="codex", **kw):
        self.hub.hook({"type": "hook", "tool": tool, "reg": sec or self.cx, "event": "done", "text": "x"})
        self.hub.usage_wait()

    def files(self):
        return sorted(os.listdir(self.hub.usage_dir)) if os.path.isdir(self.hub.usage_dir) else []

    def test_the_end_of_a_turn_writes_the_file_of_that_session(self):
        self.done()
        self.assertEqual(self.files(), ["cx.json"])
        self.assertEqual(json.load(open(os.path.join(self.hub.usage_dir, "cx.json")))["secondary"]["usedPercent"], 61.5)

    def test_claude_is_not_touched_and_asks_nobody(self):
        self.done(self.cl, "claude")
        self.assertEqual((self.files(), self.calls), ([], []))

    def test_every_session_of_the_tool_gets_the_same_account_values_with_one_call(self):
        enroll(self.hub, "cx2", "codex")
        self.done()
        self.assertEqual((self.files(), len(self.calls)), (["cx.json", "cx2.json"], 1))

    def test_asked_at_most_once_in_the_gap(self):
        self.done()
        t0 = time.time()
        self.hub.now = lambda: t0 + 10
        self.done(); self.done()
        self.assertEqual(len(self.calls), 1)
        self.hub.now = lambda: t0 + 3600
        self.hub.hook({"type": "hook", "tool": "codex", "reg": self.cx, "event": "working"})
        self.done()
        self.assertEqual(len(self.calls), 2)

    def test_not_signed_in_leaves_everything_as_it_is(self):
        self.doc = None
        self.done()
        self.assertEqual(self.files(), [])
        self.doc = usage.normalize_codex(CODEX_RESULT)
        os.makedirs(self.hub.usage_dir, mode=0o700)
        old = os.path.join(self.hub.usage_dir, "cx.json")
        open(old, "w").write('{"old": 1}')
        self.doc = None
        self.hub.now = lambda: time.time() + 7200
        self.done()
        self.assertEqual(open(old).read(), '{"old": 1}')

    def test_a_failing_fetcher_never_breaks_the_hook(self):
        def boom():
            raise RuntimeError("x")
        self.hub.usage_fetchers = {"codex": boom}
        self.done()
        self.assertEqual(self.files(), [])
        self.assertEqual(self.hub.sessions["cx"]["state"], "done")

    def test_the_watcher_refreshes_now_and_then(self):
        self.hub.refresh_all_usage()
        self.hub.usage_wait()
        self.assertEqual(self.files(), ["cx.json"])
        self.hub.refresh_all_usage()                                                          # inside the interval: no second call
        self.hub.usage_wait()
        self.assertEqual(len(self.calls), 1)

    def test_the_journal_has_codes_and_no_numbers(self):
        logs = []
        self.hub.logger = logs.append
        self.done()
        text = "\n".join(logs)
        self.assertIn("usage_written", text)
        self.assertNotIn("61", text)

    def test_no_fetchers_by_default_in_a_bare_hub_and_the_switch_in_the_environment(self):
        from hcchannel import config, daemon
        self.assertEqual(daemon.Hub(config.load("/nonexistent")).usage_fetchers, {})
        with unittest.mock.patch.dict(os.environ, {"HC_NO_USAGE": "1"}):
            self.assertEqual(daemon.usage_fetchers_for(config.load("/nonexistent")), {})
        with unittest.mock.patch.dict(os.environ, {}, clear=False):
            os.environ.pop("HC_NO_USAGE", None)
            self.assertEqual(sorted(daemon.usage_fetchers_for(config.load("/nonexistent"))), ["agy", "antigravity", "codex"])


import unittest.mock  # noqa: E402

if __name__ == "__main__":
    unittest.main()
