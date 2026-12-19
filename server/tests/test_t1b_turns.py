""" snapshot of the working folder at the end of every turn (refs/hc/turns/<session>/<n>), in a real git repository below a temp folder.

The user's history must stay as it is: HEAD, branch, index, stash, working files. Only the objects and the refs/hc/turns/ refs are new.
"""
import hashlib
import os
import subprocess
import tempfile
import unittest
from unittest import mock

from hcchannel import snapshot
from tests.helpers import enroll
from tests.test_daemon import events, make_hub

GENV = {"GIT_CONFIG_GLOBAL": "/dev/null", "GIT_CONFIG_NOSYSTEM": "1", "GIT_AUTHOR_NAME": "T", "GIT_AUTHOR_EMAIL": "t@example.org",
        "GIT_COMMITTER_NAME": "T", "GIT_COMMITTER_EMAIL": "t@example.org"}


def git(root, *a):
    env = {**os.environ, **GENV}
    p = subprocess.run(["git", "-C", root, *a], capture_output=True, text=True, env=env)
    return p.stdout


def hook(hub, sec, event, **kw):
    return hub.hook({"type": "hook", "tool": "claude", "reg": sec, "event": event, **kw})


class Repo(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = os.path.realpath(os.path.join(self.tmp.name, "work"))
        os.makedirs(self.root)
        git(self.root, "init", "-q", "-b", "main")
        self.write("a.txt", "one\ntwo\n")
        self.write("b.txt", "bee\n")
        self.write("gone.txt", "bye\n")
        self.write(".gitignore", "ignored.log\n")
        git(self.root, "add", "-A")
        git(self.root, "commit", "-q", "-m", "first")
        self.hub, _ = make_hub(notify=False)
        self.hub.home = os.path.realpath(self.tmp.name)       # the repo is below "home", like a project folder
        self.sec = enroll(self.hub, "s")
        self.hub.workdir["s"] = self.root

    def write(self, name, text):
        p = os.path.join(self.root, name)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "w") as f:
            f.write(text)

    def refs(self, sess="s"):
        return git(self.root, "for-each-ref", "--format=%(refname)", "refs/hc/turns/" + sess + "/").split()

    def user_state(self):
        """Everything of the user's history and tree that a snapshot must not change."""
        idx = open(os.path.join(self.root, ".git", "index"), "rb").read()
        return (git(self.root, "rev-parse", "HEAD"), git(self.root, "symbolic-ref", "HEAD"), hashlib.sha256(idx).hexdigest(),
                git(self.root, "stash", "list"), git(self.root, "status", "--porcelain=v1", "-uall"),
                git(self.root, "for-each-ref", "--format=%(refname) %(objectname)", "refs/heads", "refs/tags", "refs/stash"))

    def turn(self, edit, text="done"):
        hook(self.hub, self.sec, "working")
        edit()
        self.hub.last_done.clear()
        hook(self.hub, self.sec, "done", text=text)


class TurnSnapshotTests(Repo):
    def test_a_turn_leaves_a_ref_with_the_difference_of_the_turn(self):
        def edit():
            self.write("a.txt", "one\ntwo\nthree\nfour\n")      # +2
            self.write("b.txt", "BEE\n")                          # +1 -1
            os.unlink(os.path.join(self.root, "gone.txt"))        # -1
            self.write("new/n.txt", "x\ny\n")                     # untracked, +2
            self.write("ignored.log", "noise\n")                  # ignored: not part of it
        self.turn(edit)
        self.assertEqual(self.refs(), ["refs/hc/turns/s/1"])
        ns = git(self.root, "diff", "--numstat", "refs/hc/turns/s/1^", "refs/hc/turns/s/1")
        self.assertEqual(sorted(ns.splitlines()), sorted(["2\t0\ta.txt", "1\t1\tb.txt", "0\t1\tgone.txt", "2\t0\tnew/n.txt"]))
        subj = git(self.root, "log", "-1", "--format=%s", "refs/hc/turns/s/1").strip()
        f = dict(p.split("=") for p in subj.split()[1:])
        self.assertEqual((f["n"], f["files"], f["added"], f["removed"]), ("1", "4", "5", "2"))
        self.assertLessEqual(float(f["start"]), float(f["end"]))

    def test_the_users_history_index_stash_and_files_stay_as_they_are(self):
        self.write("a.txt", "user edit, staged\n")
        git(self.root, "add", "a.txt")
        self.write("b.txt", "user edit, not staged\n")
        self.write("u.txt", "untracked of the user\n")
        before = self.user_state()
        self.turn(lambda: self.write("c.txt", "claude\n"))
        after = self.user_state()
        self.assertEqual(after[:4], before[:4])                               # HEAD, branch, index bytes, stash
        self.assertEqual(sorted(after[4].splitlines()), sorted((before[4] + "?? c.txt\n").splitlines()))                  # only the file Claude made is new; the user's staged/unstaged/untracked state is as it was
        self.assertEqual(after[5], before[5])                                 # branches and tags
        self.assertEqual(open(os.path.join(self.root, "u.txt")).read(), "untracked of the user\n")

    def test_what_the_user_did_between_turns_is_not_part_of_the_next_turn(self):
        self.turn(lambda: self.write("c.txt", "turn one\n"))
        self.write("user.txt", "typed by the user between the turns\n")
        self.turn(lambda: self.write("d.txt", "turn two\n"))
        self.assertEqual(self.refs(), ["refs/hc/turns/s/1", "refs/hc/turns/s/2"])
        names = git(self.root, "diff", "--name-only", "refs/hc/turns/s/2^", "refs/hc/turns/s/2").split()
        self.assertEqual(names, ["d.txt"])

    def test_a_turn_without_changes_leaves_no_ref(self):
        self.turn(lambda: None)
        self.assertEqual(self.refs(), [])
        self.assertTrue(events(self.hub, "done"))

    def test_second_done_of_the_same_turn_is_one_snapshot(self):
        hook(self.hub, self.sec, "working")
        self.write("c.txt", "x\n")
        hook(self.hub, self.sec, "done", text="a")
        hook(self.hub, self.sec, "done", text="a")
        self.assertEqual(self.refs(), ["refs/hc/turns/s/1"])

    def test_without_a_working_event_the_turn_starts_at_the_last_snapshot_or_head(self):
        self.write("c.txt", "x\n")
        hook(self.hub, self.sec, "done", text="a")       # no UserPromptSubmit seen (daemon restarted mid-turn)
        self.assertEqual(git(self.root, "diff", "--name-only", "refs/hc/turns/s/1^", "refs/hc/turns/s/1").split(), ["c.txt"])

    def test_without_a_working_event_after_an_earlier_turn_the_base_is_that_turns_end(self):
        self.turn(lambda: self.write("c.txt", "turn one\n"))
        self.write("d.txt", "x\n")
        self.hub.last_done.clear()
        hook(self.hub, self.sec, "done", text="b")
        self.assertEqual(git(self.root, "diff", "--name-only", "refs/hc/turns/s/2^", "refs/hc/turns/s/2").split(), ["d.txt"])
        t = snapshot.turns(self.root, "s")
        self.assertEqual(t[2]["start"], t[1]["end"])          # the start time is the end of the turn before

    def test_a_start_snapshot_that_failed_does_not_leave_the_start_of_the_turn_before(self):
        self.write("u.txt", "there before the first working event\n")
        hook(self.hub, self.sec, "working")                    # start state S1 contains u.txt
        self.write("c.txt", "x\n")
        with mock.patch.object(snapshot, "tree", side_effect=OSError("boom")):
            hook(self.hub, self.sec, "working")                # the next prompt: its start snapshot fails
        hook(self.hub, self.sec, "done", text="a")
        self.assertEqual(sorted(git(self.root, "diff", "--name-only", "refs/hc/turns/s/1^", "refs/hc/turns/s/1").split()), ["c.txt", "u.txt"])   # base = HEAD, not S1

    def test_a_ref_that_is_no_turn_does_not_disturb_the_numbering(self):
        self.turn(lambda: self.write("c.txt", "x\n"))
        git(self.root, "update-ref", "refs/hc/turns/s/undo-1", git(self.root, "rev-parse", "refs/hc/turns/s/1").strip())
        self.turn(lambda: self.write("d.txt", "x\n"))
        self.assertEqual(sorted(snapshot.turns(self.root, "s")), [1, 2])

    def test_no_snapshot_for_a_folder_that_is_no_repository_or_is_home(self):
        plain = os.path.join(self.tmp.name, "plain")
        os.makedirs(plain)
        self.hub.workdir["s"] = plain
        self.turn(lambda: None)
        self.assertEqual(self.refs(), [])
        self.hub.workdir["s"] = self.root
        self.hub.home = self.root                         # the repository IS the home directory: never
        self.turn(lambda: self.write("c.txt", "x\n"))
        self.assertEqual(self.refs(), [])

    def test_no_folder_known_no_snapshot_and_done_still_comes(self):
        del self.hub.workdir["s"]
        self.turn(lambda: self.write("c.txt", "x\n"))
        self.assertEqual(self.refs(), [])
        self.assertEqual(len(events(self.hub, "done")), 1)

    def test_a_failing_snapshot_never_stops_done(self):
        with mock.patch.object(snapshot, "tree", side_effect=OSError("boom")):
            self.turn(lambda: self.write("c.txt", "x\n"))
        self.assertEqual(len(events(self.hub, "done")), 1)
        self.assertEqual(self.refs(), [])

    def test_the_snapshot_is_taken_before_done_is_published(self):
        hook(self.hub, self.sec, "working")
        self.write("c.txt", "x\n")
        seen = []
        orig = self.hub.publish
        self.hub.publish = lambda t, **kw: (seen.append((t, self.refs())), orig(t, **kw))[1]
        hook(self.hub, self.sec, "done", text="a")
        self.assertEqual([r for t, r in seen if t == "done"], [["refs/hc/turns/s/1"]])

    def test_session_names_become_safe_ref_names(self):
        self.assertEqual(snapshot.ref_session("a b/../c.lock"), "a_b____c_lock")
        self.assertEqual(snapshot.ref_session("plain-name_1"), "plain-name_1")
        self.assertEqual(snapshot.ref_session(""), "_")

    def test_the_journal_has_no_paths_or_file_names(self):
        lines = []
        self.hub.logger = lines.append
        self.turn(lambda: self.write("secret-name.txt", "x\n"))
        self.assertTrue(any(l.startswith("turn_snapshot ") for l in lines))
        self.assertFalse(any("secret-name" in l or self.root in l for l in lines))


if __name__ == "__main__":
    unittest.main()
