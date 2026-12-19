"""hc-statusline [-- <old status line command>]: the status line command of a session started with hc-run (L).

Claude Code hands its status JSON (context window, cost and, for Pro/Max/Ultra, `rate_limits.five_hour` / `seven_day` with `used_percentage` and `resets_at`)
only to the status line command; hooks do not carry the limits (https://code.claude.com/docs/en/statusline, table "Available data"). So:
  1. with HC_SESSION set (only hc-run sets it) the JSON goes to ~/.config/harness-control/usage/<session>.json, where the app reads it;
  2. the old status line command (everything after `--`) gets the same JSON on stdin and its output is the status line, so the user's own line stays.
Never fails the calling tool: whatever goes wrong, the exit code is 0.
"""
import os
import subprocess
import sys

from . import context
from .protocol import SESSION_RE


def _keep(text, session, usage_dir):
    if not session or not SESSION_RE.match(session) or session.startswith("."):
        return
    try:
        os.makedirs(usage_dir, exist_ok=True)
        path = os.path.join(usage_dir, session + ".json")
        with open(path + ".sl.tmp", "w", encoding="utf-8") as f:
            f.write(text)
        os.replace(path + ".sl.tmp", path)
    except OSError:
        pass


def run(text, env, cmd, usage_dir=context.USAGE_DIR):
    """Keep [text] for the session in [env] and return what the old command [cmd] (argv list, may be empty) prints for it."""
    _keep(text, env.get("HC_SESSION"), usage_dir)
    if not cmd:
        return ""
    try:
        return subprocess.run(cmd, input=text, capture_output=True, text=True, timeout=5).stdout
    except (OSError, subprocess.SubprocessError):
        return ""


def main():
    argv = sys.argv[1:]
    cmd = argv[1:] if argv[:1] == ["--"] else argv
    sys.stdout.write(run(sys.stdin.read(), os.environ, cmd))


if __name__ == "__main__":
    main()
