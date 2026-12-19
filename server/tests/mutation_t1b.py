"""Mutation probe of the turn snapshot (same machinery as tests/mutation.py): break the snapshot code on purpose in a COPY; only tests/test_t1b_turns.py is run (stricter than the suite).

usage: python3 tests/mutation_t1b.py [numbers...]   (the original tree is never touched; sha256 before/after; the copies in /tmp are left, nothing is deleted)
"""
import os
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from tests import mutation  # noqa: E402

S, D = "hcchannel/snapshot.py", "hcchannel/daemon.py"
MUTATIONS = [
    (S, 'env = {"GIT_INDEX_FILE": mine}', "env = {}", "snapshot writes into the user's own index"),
    (S, 're.sub(r"[^A-Za-z0-9_-]", "_", name or "")', 're.sub(r"[^A-Za-z0-9_.-]", "_", name or "")', "dots allowed in the ref name of a session"),
    (S, 'args = ["commit-tree", tree_sha, "-m", subject] + (["-p", parent] if parent else [])', 'args = ["commit-tree", tree_sha, "-m", subject]', "the turn commit has no parent (no start state)"),
    (S, "    if git(root, \"rev-parse\", start_commit + \"^{tree}\").strip() == end_tree:\n        return None\n", "", "a turn without changes leaves a ref"),
    (D, "return root if root and not files.inside(self.home, root) else None", "return root", "the home directory is snapshotted"),
    (D, '        self._turn_end(name) # before `done` goes out, so the app finds the snapshot when it hears it\n        self._state(name, "done")\n        self.publish("done", session=name, summary=summary or "")',
     '        self._state(name, "done")\n        self.publish("done", session=name, summary=summary or "")\n        self._turn_end(name)', "snapshot only after `done` went out (the app looks too early)"),
    (D, 'self.log("turn_snapshot_failed", session=name, why=type(e).__name__)\n\n    def stream_opened', 'self.log("turn_snapshot_failed", session=name, why=type(e).__name__)\n            raise\n\n    def stream_opened', "a failing snapshot stops done"),
    (D, "            self._turn_begin(name)\n", "", "no snapshot at the start of a turn (the user's own edits count as the answer's)"),
    (S, '"add", "-A", "--", "."', '"add", "-u", "--", "."', "new files are not part of the snapshot"),
    (S, "            removed += int(f[1]) if f[1].isdigit() else 0\n", "", "removed lines not counted"),
    (S, "    n = max(have, default=0) + 1\n", "    n = 1\n", "the next turn overwrites the first"),
    (D, 'self.log("turn_snapshot", session=name, n=r["n"], files=r["files"])', 'self.log("turn_snapshot", session=name, n=r["n"], files=r["files"], root=root)', "folder path in the journal"),
    (S, '                start_commit = git(root, "rev-parse", "--verify", "-q", "HEAD^{commit}").strip()', '                raise SnapshotError("x")', "no HEAD fallback for the base"),
    (S, 'start_ts = have.get(n - 1, {}).get("end", 0.0)', "start_ts = 0.0", "start time of a turn without start event lost"),
    (S, 'if name.isdigit() and m:', "if m:", "undo refs of the app counted as turns"),
    (D, "        self.turn_start.pop(name, None)\n        try:\n            root = self._turn_root(name)\n            if root:\n                self.turn_start[name]", "        try:\n            root = self._turn_root(name)\n            if root:\n                self.turn_start[name]", "a stale start state survives when no snapshot can be made"),
]


def run_suite(tree):
    env = {k: v for k, v in os.environ.items() if k not in ("TMUX", "TMUX_PANE")}
    try:
        r = subprocess.run([sys.executable, "-W", "ignore", "-m", "unittest", "tests.test_t1b_turns"], cwd=tree, capture_output=True, text=True, timeout=120, env=env)
    except subprocess.TimeoutExpired:
        return 1, "TIMEOUT"
    return r.returncode, (r.stderr.strip().splitlines() or [""])[-1]


if __name__ == "__main__":
    mutation.MUTATIONS = MUTATIONS
    mutation.run_suite = run_suite
    mutation.shutil.rmtree = lambda *a, **k: None   # nothing is deleted, the copies stay in /tmp
    sys.exit(mutation.main())
