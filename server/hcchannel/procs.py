"""The process of Claude Code, found from a child of it (hc-mcp, hc-hook) and checked by the service: a SURE sign that a session is over.

Only reads /proc, never sends a signal. A process is named by (pid, start time of /proc/<pid>/stat): a pid that a later process got again has
another start time and counts as gone. The shim and the hook name the process; the service does not trust them (`verify`: the process exists,
is ours, is not a zombie, has that start time) and asks again later (`gone`). Anything unclear is None / False: then the old rules count.
"""
import os

PID_MAX = 4194304   # 2**22, the largest pid_max of Linux
DEPTH = 10          # ancestors looked at: shim -> (shell, launcher) -> claude is 1 to 3 steps


def read(pid):
    """(state, parent pid, start time) of a process, None if there is no such process. OSError/ValueError: unclear (no /proc, no access)."""
    try:
        with open("/proc/%d/stat" % pid, "rb") as f:
            raw = f.read()
    except (FileNotFoundError, ProcessLookupError):
        if not os.path.exists("/proc/self/stat"):   # no /proc at all: nothing is "gone"
            raise OSError("no /proc")
        return None
    rest = raw.rsplit(b")", 1)[1].split()   # the name in front may hold spaces and brackets
    return rest[0].decode("ascii"), int(rest[1]), int(rest[19])


def _ours(pid):
    return os.stat("/proc/%d" % pid).st_uid == os.getuid()


def _is_claude(pid):
    """Claude Code by what the process IS: its program name `claude`, or the install folder of the native version (…/claude/versions/2.1.x,
    where the process name is the version number). A shell script that starts Claude is not."""
    with open("/proc/%d/cmdline" % pid, "rb") as f:
        argv0 = f.read().split(b"\0")[0]
    try:
        exe = os.readlink("/proc/%d/exe" % pid).encode()
    except OSError:
        exe = b""
    return any(os.path.basename(p) == b"claude" or b"/claude/versions/" in p for p in (argv0, exe))


def claude_above(pid):
    """(pid, start time) of the nearest process from `pid` upward (itself first) that is Claude Code, owned by us and alive; None if
    there is none within DEPTH steps or anything is unclear."""
    try:
        for _ in range(DEPTH):
            if not 1 < pid <= PID_MAX:
                return None
            st = read(pid)
            if st is None or st[0] in "ZXx" or not _ours(pid):
                return None
            if _is_claude(pid):
                return pid, st[2]
            pid = st[1]
    except (OSError, ValueError, IndexError):
        return None
    return None


def fields(pid=None):
    """What a child of Claude Code adds to its message to the service: {"cpid", "cstart"} or {} (not sure: it says nothing)."""
    c = claude_above(os.getppid() if pid is None else pid)
    return {"cpid": c[0], "cstart": c[1]} if c else {}


def valid(pid, start):
    """The two numbers as they may come from the other side: whole numbers (no bool) in the range of a pid / a start time, else None."""
    ok = (isinstance(pid, int) and isinstance(start, int) and not isinstance(pid, bool) and not isinstance(start, bool)
          and 1 < pid <= PID_MAX and 0 < start < 2 ** 62)
    return (pid, start) if ok else None


def verify(pid, start):
    """True only if that process exists now, is ours, is no zombie, has that start time and is Claude Code (the same test as for the sender)."""
    try:
        st = read(pid)
        return st is not None and st[0] not in "ZXx" and st[2] == start and _ours(pid) and _is_claude(pid)
    except (OSError, ValueError, IndexError):
        return False


def gone(pid, start):
    """True: the process is over (not there, a zombie, or its pid belongs to another process now). False: it lives. None: unclear."""
    try:
        st = read(pid)
    except (OSError, ValueError, IndexError):
        return None
    return st is None or st[0] in "ZXx" or st[2] != start
