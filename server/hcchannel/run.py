"""hc-run <name> -- <command...>: start a harness in its own tmux session and enroll it with hc-channeld.

The only way a tmux session becomes a target of the channel service. It creates session `hc-<name>` on an own tmux
server (`tmux -L hc`, never the default server), puts a fresh secret into that session's environment
(HC_SESSION, HC_SECRET, HC_TOOL) and enrolls it. Hooks and hc-mcp started inside that session report with the secret.
Nothing is read from the caller's TMUX / TMUX_PANE.
"""
import argparse
import os
import secrets
import shlex
import subprocess
import sys
import tempfile
import time

from . import client, config
from .protocol import NAME_RE, SOCK_RE, TOOL_RE


# commands that only start the real tool: its name says nothing about the profile, so --tool is required
LAUNCHERS = frozenset("npx node nodejs bunx bun pnpm pnpx npm yarn uvx uv pipx python python3 env sh bash zsh deno".split())


# the starter of the pane process: reads the secret from the private file (and deletes it), then becomes the command. The secret is never an argument
# of any process (`ps` shows arguments to every user of the server).
STARTER = '. "$1" && rm -f "$1" && shift && export HC_SECRET && exec "$@"'
STARTER_WAIT = 3.0   # seconds hc-run gives the starter to read the file
OPTION_WORDS = ("-d", "--detach", "--socket", "--tool", "--isolated")


def _tmux(sock, *args, input=None):
    env = {k: v for k, v in os.environ.items() if k not in ("TMUX", "TMUX_PANE")}
    return subprocess.run(["tmux", "-L", sock, *args], capture_output=True, text=True, env=env, input=input)


def _private_file(text):
    """A file with mode 600 in a private folder of the config dir; its path."""
    d = os.path.join(config.config_dir(), "run")
    os.makedirs(d, mode=0o700, exist_ok=True)
    fd, path = tempfile.mkstemp(prefix="start-", dir=d)   # 0600
    with os.fdopen(fd, "w") as f:
        f.write(text)
    return path


def isolated_dir(name):
    """A config dir of its own for a test session (CLAUDE_CONFIG_DIR): empty settings, so the hooks and permissions of the user's own
    ~/.claude do not run in it, and the login linked in from the config dir the caller uses. Whatever is there already is kept."""
    d = os.path.join(config.config_dir(), "isolated", name)
    os.makedirs(d, mode=0o700, exist_ok=True)
    settings = os.path.join(d, "settings.json")
    if not os.path.exists(settings):
        with open(settings, "w") as f:
            f.write("{}\n")
    cred = os.path.join(os.path.expanduser(os.environ.get("CLAUDE_CONFIG_DIR") or "~/.claude"), ".credentials.json")
    link = os.path.join(d, ".credentials.json")
    if os.path.exists(cred) and not os.path.lexists(link):
        os.symlink(cred, link)
    return d


def workdir_note(cwd):
    """Text for the user when the service (ProtectHome=read-only) cannot write into `cwd`: no turn diff and no undo there. None when the
    folder is on the list install.sh keeps (~/.config/harness-control/workdirs), or when there is no list (older install: no opinion)."""
    try:
        with open(os.path.join(config.config_dir(), "workdirs")) as f:
            roots = [l.strip().rstrip("/") for l in f if l.strip()]
    except OSError:
        return None
    if any(cwd == r or cwd.startswith(r + "/") for r in roots):
        return None
    return ("hc-run: the channel service may not write into %s: no diff chip and no undo for this session. "
            "Add the folder: ./install.sh --workdirs %s" % (cwd, ":".join(roots + [cwd])))


def main(argv=None):
    ap = argparse.ArgumentParser(prog="hc-run", description=__doc__.split("\n\n")[0])
    ap.add_argument("name", help="harness name; tmux session hc-<name> (letters, digits, _ -)")
    ap.add_argument("cmd", nargs=argparse.REMAINDER, help="-- command, e.g. -- claude --dangerously-load-development-channels server:harness-control")
    ap.add_argument("--socket", default="hc", help="tmux -L label of the own server (default hc, must match channel.json tmux_socket)")
    ap.add_argument("--tool", help="tool (claude, codex, gemini, aider); default: name of the command; REQUIRED if the command is a launcher like npx/node/bunx")
    ap.add_argument("--isolated", action="store_true", help="own CLAUDE_CONFIG_DIR for this session (test runs): empty settings, login linked in; keeps ~/.claude hooks out")
    ap.add_argument("-d", "--detach", action="store_true", help="do not attach")
    a = ap.parse_args(argv)
    if a.cmd[:1] and a.cmd[0] in OPTION_WORDS:   # `hc-run name -d -- cmd`: everything after the name belongs to the command
        ap.error("options go before the name: hc-run -d <name> -- <command> (%s is part of the command here)" % a.cmd[0])
    cmd = a.cmd[1:] if a.cmd[:1] == ["--"] else a.cmd
    tool = (a.tool or os.path.basename(cmd[0]) if cmd else "").lower()
    if not NAME_RE.match(a.name) or not SOCK_RE.match(a.socket) or not cmd:
        ap.error("need a name (letters, digits, _ -, max 56), an hc* socket label and a command after --")
    if not a.tool and tool in LAUNCHERS:
        ap.error("the command is a launcher (%s): say which tool runs with --tool claude|codex|gemini|aider" % tool)
    if not TOOL_RE.match(tool):
        tool = "default"
    sess, secret = "hc-" + a.name, secrets.token_urlsafe(24)
    note = workdir_note(os.path.realpath(os.getcwd()))
    if note:
        print(note, file=sys.stderr)
    if _tmux(a.socket, "has-session", "-t", "=" + sess).returncode == 0:
        print("hc-run: session %s already exists (attach: tmux -L %s attach -t =%s)" % (sess, a.socket, sess), file=sys.stderr)
        return 1
    extra = ["-e", "CLAUDE_CONFIG_DIR=" + isolated_dir(a.name)] if a.isolated else []
    path = _private_file("HC_SECRET=%s\n" % shlex.quote(secret))
    r = _tmux(a.socket, "new-session", "-d", "-s", sess, "-c", os.getcwd(), "-e", "HC_SESSION=" + a.name,
              "-e", "HC_TOOL=" + tool, *extra, "--", "sh", "-c", STARTER, "hc-start", path, *cmd)
    if r.returncode == 0:   # the session's own environment (hc-channeld checks it when enrolling): through stdin, not through an argument
        r = _tmux(a.socket, "source-file", "-", input="set-environment -t =%s HC_SECRET %s\n" % (sess, shlex.quote(secret)))
    end = time.time() + STARTER_WAIT
    while os.path.exists(path) and time.time() < end:   # the starter deletes it as soon as it has read it
        time.sleep(0.05)
    if os.path.exists(path):   # it never ran (tmux failed, no such shell): do not leave the secret lying around
        os.unlink(path)
    if r.returncode:
        print("hc-run: tmux failed:", r.stderr.strip(), file=sys.stderr)
        return 1
    try:
        res = client.post("/v1/enroll", {"type": "enroll", "session": a.name, "tool": tool, "sock": a.socket,
                                         "secret": secret})
        err = None if res.get("ok") else "%s %s" % (res.get("error"), res.get("detail", ""))
    except OSError as e:
        err = "hc-channeld not reachable: %s" % e
    if err:  # the session keeps running; a (re)started daemon enrolls it again by itself
        print("hc-run: not enrolled (%s). Start hc-channeld; it picks up hc-* sessions on start." % err, file=sys.stderr)
    if not a.detach:
        env = {k: v for k, v in os.environ.items() if k not in ("TMUX", "TMUX_PANE")}
        os.execvpe("tmux", ["tmux", "-L", a.socket, "attach-session", "-t", "=" + sess], env)
    return 0 if not err else 3


if __name__ == "__main__":
    sys.exit(main())
