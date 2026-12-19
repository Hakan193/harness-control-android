"""Turn snapshots: the working folder at the start and the end of a turn, as git commits the user never sees.

The folder is written into a COPY of the index (GIT_INDEX_FILE), so the user's index, HEAD, branch, stash and files are not touched; only
objects and refs/hc/turns/<session>/<n> are new. The commit of turn n is the state at the end, its parent the state at the start:
`git diff refs/hc/turns/<s>/<n>^ refs/hc/turns/<s>/<n>` is exactly what that answer changed. The subject says
`hc-turn n=3 start=<ts> end=<ts> files=2 added=10 removed=4` (the app reads it; see PROTOKOLL.md 7h).
"""
import os
import re
import shutil
import subprocess
import tempfile

TIMEOUT = 20   # seconds per git call; a folder that needs longer (a huge untracked tree) gets no snapshot
EMPTY_TREE = "4b825dc642cb6eb9a060e54bf8d69288fbee4904"
_GIT = ["git", "--no-pager", "-c", "core.fsmonitor=false", "-c", "commit.gpgsign=false", "-c", "core.hooksPath=/dev/null"]
_ENV = {"GIT_OPTIONAL_LOCKS": "0", "GIT_AUTHOR_NAME": "hc", "GIT_AUTHOR_EMAIL": "hc@localhost",
        "GIT_COMMITTER_NAME": "hc", "GIT_COMMITTER_EMAIL": "hc@localhost"}
SUBJECT = re.compile(r"^hc-turn ((?:\w+=[0-9.]+ ?)+)$")


class SnapshotError(Exception):
    pass


def ref_session(name):
    """A session name as a part of a ref name: nothing git could read as `..`, a lock, a space or an option."""
    return re.sub(r"[^A-Za-z0-9_-]", "_", name or "") or "_"


def git(root, *args, env=None, timeout=TIMEOUT):
    e = {**os.environ, **_ENV, **(env or {})}
    p = subprocess.run([*_GIT, "-C", root, *args], capture_output=True, text=True, env=e, timeout=timeout, stdin=subprocess.DEVNULL)
    if p.returncode != 0:
        raise SnapshotError(p.stderr.strip()[:200])
    return p.stdout


def toplevel(workdir):
    """The top folder of the repository `workdir` is in, or None."""
    try:
        out = git(workdir, "rev-parse", "--show-toplevel").strip()
    except (SnapshotError, OSError, subprocess.SubprocessError):
        return None
    return os.path.realpath(out) if out.startswith("/") else None


def tree(root):
    """The whole folder (new files too, ignored files not) as a tree object, made in a copy of the index."""
    idx = os.path.join(root, git(root, "rev-parse", "--git-path", "index").strip())
    with tempfile.TemporaryDirectory(prefix="hc-snap-", dir=os.path.dirname(idx)) as d:
        mine = os.path.join(d, "index")
        if os.path.isfile(idx):
            shutil.copyfile(idx, mine)
        env = {"GIT_INDEX_FILE": mine}
        git(root, "add", "-A", "--", ".", env=env)
        return git(root, "write-tree", env=env).strip()


def commit(root, tree_sha, parent=None, subject="hc-turn-start"):
    args = ["commit-tree", tree_sha, "-m", subject] + (["-p", parent] if parent else [])
    return git(root, *args).strip()


def turns(root, sess):
    """{n: fields} of the turns of a session that have a ref (fields as floats/ints from the subject)."""
    out = {}
    for line in git(root, "for-each-ref", "--format=%(refname:lstrip=4)%09%(contents:subject)", "refs/hc/turns/%s/" % sess).splitlines():
        name, _, subj = line.partition("\t")
        m = SUBJECT.match(subj)
        if name.isdigit() and m:
            out[int(name)] = {k: float(v) for k, v in (p.split("=") for p in m.group(1).split())}
    return out


def finish(root, sess, start_commit, start_ts, end_ts):
    """The turn ends: snapshot now, and if anything differs from [start_commit] keep it as the next ref. Returns the numbers, or None if nothing changed.
    Without a start (the service was restarted during the turn) the base is the previous turn's end, else HEAD, else the empty tree."""
    have = turns(root, sess)
    n = max(have, default=0) + 1
    if not start_commit:
        prev = "refs/hc/turns/%s/%d" % (sess, n - 1)
        try:
            start_commit = git(root, "rev-parse", "--verify", "-q", prev + "^{commit}").strip()
            start_ts = have.get(n - 1, {}).get("end", 0.0)
        except SnapshotError:
            try:
                start_commit = git(root, "rev-parse", "--verify", "-q", "HEAD^{commit}").strip()
            except SnapshotError:
                start_commit = commit(root, EMPTY_TREE)
    end_tree = tree(root)
    if git(root, "rev-parse", start_commit + "^{tree}").strip() == end_tree:
        return None
    files = added = removed = 0
    for row in git(root, "diff", "--numstat", "--no-renames", start_commit, end_tree).splitlines():
        f = row.split("\t")
        if len(f) >= 2:
            files += 1
            added += int(f[0]) if f[0].isdigit() else 0     # binary files say "-"
            removed += int(f[1]) if f[1].isdigit() else 0
    subj = "hc-turn n=%d start=%.3f end=%.3f files=%d added=%d removed=%d" % (n, start_ts or 0, end_ts, files, added, removed)
    sha = commit(root, end_tree, start_commit, subj)
    git(root, "update-ref", "refs/hc/turns/%s/%d" % (sess, n), sha)
    return {"n": n, "files": files, "added": added, "removed": removed}
