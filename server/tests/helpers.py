import atexit
import json
import os
import re
import subprocess

from hcchannel import menus

HERE = os.path.dirname(__file__)
SCREENS = os.path.join(HERE, "fixtures", "screens")

# Every real tmux call of the tests goes through tmux()/run() below: own server (-L hc-test-<pid>), targets hc-test-*.
SOCK = "hc-test-%d" % os.getpid()
_NEEDS = {"new-session": "-s", "kill-session": "-t", "display-message": "-t", "send-keys": "-t",
          "capture-pane": "-t", "paste-buffer": "-t", "has-session": "-t", "show-environment": "-t",
          "set-environment": "-t"}
_FREE = {"kill-server", "list-sessions", "load-buffer"}


class UnsafeTmux(RuntimeError):
    """A test tried to reach something that is not a hc-test-* session on the test's own tmux server."""


def clean_env(**extra):
    """os.environ without TMUX/TMUX_PANE (a test shell may sit inside another tmux)."""
    env = {k: v for k, v in os.environ.items() if k not in ("TMUX", "TMUX_PANE")}
    env["HC_NO_USAGE"] = "1"   # no test ever starts a real codex/agy to ask for limits
    env.update(extra)
    return env


def guard(args):
    """args = full tmux argv after `tmux`. Abort unless: own socket set, known command, target starts with hc-test-."""
    if len(args) < 3 or args[0] != "-L" or not args[1].startswith("hc-test"):
        raise UnsafeTmux("no own tmux socket (-L hc-test*): %r" % (args,))
    cmd = args[2]
    if cmd not in _NEEDS and cmd not in _FREE:
        raise UnsafeTmux("tmux command not allowed in tests: %r" % (cmd,))
    if cmd in _NEEDS:
        flag = _NEEDS[cmd]
        if flag not in args[3:]:
            raise UnsafeTmux("%s without %s: %r" % (cmd, flag, args))
        val = args[args.index(flag, 3) + 1]
        if not val.lstrip("=").startswith("hc-test-"):
            raise UnsafeTmux("target %r does not start with hc-test-: %r" % (val, args))
    return args


def tmux(*args, input=None):
    """Real tmux on the test socket, for test set-up and checks."""
    a = guard(["-L", SOCK, *args])
    return subprocess.run(["tmux", *a], capture_output=True, text=True, input=input, env=clean_env(), timeout=10)


def run(args, input=None, timeout=5):
    """`run` argument for hcchannel.menus functions, bound to the test socket and the same guard."""
    return menus.tmux_run(guard(["-L", SOCK, *args]), input=input, timeout=timeout)


def _cleanup():  # own server only: kill it and drop its socket file
    subprocess.run(["tmux", "-L", SOCK, "kill-server"], capture_output=True, env=clean_env())
    try:
        os.unlink(os.path.join(os.environ.get("TMUX_TMPDIR", "/tmp"), "tmux-%d" % os.getuid(), SOCK))
    except OSError:
        pass


atexit.register(_cleanup)


def on(profile):
    """Profile with cards switched on (shipped: codex/gemini/default/aider off)."""
    return {**menus.load_profile(profile), "cards": True}


def detect(screen, prof):
    """The raw detector, without the code-level lock (tests of the machinery only; the daemon never does this)."""
    return menus.detect(screen, prof, unlocked=True)


def select(*a, **k):
    return menus.select(*a, unlocked=True, **k)


def screen(name):
    with open(os.path.join(SCREENS, name + ".txt"), encoding="utf-8") as f:
        return f.read()


_OPT = re.compile(r"^([│ ]*)([❯ ]) (\d+)\. ")


def menu_keys(t, target, after):
    """on_keys for FakeTmux that behaves like a menu: Up/Down move the ❯ pointer, Enter shows `after`."""
    def on_keys(tg, keys):
        for k in keys:
            lines = t.screens[target].split("\n")
            idx = [i for i, l in enumerate(lines) if _OPT.match(l)]
            cur = next((n for n, i in enumerate(idx) if _OPT.match(lines[i]).group(2) == "❯"), 0)
            if k in ("Up", "Down"):
                new = max(0, min(len(idx) - 1, cur + (1 if k == "Down" else -1)))
                for n, i in enumerate(idx):
                    m = _OPT.match(lines[i])
                    lines[i] = m.group(1) + ("❯" if n == new else " ") + lines[i][m.end(2):]
                t.screens[target] = "\n".join(lines)
            elif k == "Enter":
                t.screens[target] = after
    return on_keys


def tgt(name):
    """The tmux target the daemon derives for an enrolled session."""
    return "=hc-%s:" % name


def enroll(hub, name, tool="claude", secret=None, sock="hc", path=None):
    """What hc-run does: put the secret into the (fake) tmux session's environment, then enroll. Returns the secret."""
    secret = secret or ("sec-" + name + "-0123456789abcdef")[:48]
    hub.tmux.envs["=hc-" + name] = {"HC_SECRET": secret}
    if path:
        hub.tmux.paths["=hc-" + name] = path
    hub.enroll({"type": "enroll", "session": name, "tool": tool, "sock": sock, "secret": secret})
    return secret


class FakeTmux:
    """Stands in for `tmux`: panes hold a screen text; send-keys can change it."""

    def __init__(self, screens=None):
        self.screens = dict(screens or {})   # target -> text
        self.sent = []                       # list of (target, [keys])
        self.pasted = []                     # list of (target, text)
        self.on_keys = None                  # callable(target, keys) -> None, may change self.screens
        self.buffers = {}
        self.missing = set()
        self.envs = {}                       # "=hc-name" -> {VAR: value}   (sessions that exist)
        self.paths = {}                      # "=hc-name" -> the session's start folder (#{session_path})
        self.socks = []                      # the -L label of every call
        self.dead_socks = set()              # tmux servers whose sessions are gone (has-session fails there)
        self.panes = {}                      # target -> "<pane_dead> <pane_pid>" (default: a live pane of this very process)

    def __call__(self, args, input=None, timeout=5):
        args = list(args)
        self.socks.append(args[1] if args[:1] == ["-L"] else None)
        if args[:1] == ["-L"]:
            args = args[2:]
        cmd = args[0]
        t = args[args.index("-t") + 1] if "-t" in args else None
        if t in self.missing:
            return 1, ""
        if cmd == "has-session":
            return (0, "") if t in self.envs and self.socks[-1] not in self.dead_socks else (1, "")
        if cmd == "show-environment":
            v = self.envs.get(t, {}).get(args[-1])
            return (0, "%s=%s\n" % (args[-1], v)) if v is not None else (1, "")
        if cmd == "display-message" and "#{pane_dead}" in args[-1]:
            return 0, self.panes.get(t, "0 %d" % os.getpid()) + "\n"
        if cmd == "display-message":
            # like real tmux: only a target with a window part (=hc-x:) knows the session path, "=hc-x" answers an empty line
            return (0, self.paths.get(t[:-1], "") + "\n") if t.endswith(":") and t[:-1] in self.envs else (0, "\n")
        if cmd == "list-sessions":
            return 0, "".join(k[1:] + "\n" for k in self.envs)
        if cmd == "capture-pane":
            return 0, self.screens.get(t, "")
        if cmd == "send-keys":
            keys = args[args.index("-t") + 2:]
            self.sent.append((t, keys))
            if self.on_keys:
                self.on_keys(t, keys)
            return 0, ""
        if cmd == "load-buffer":
            self.buffers[args[args.index("-b") + 1]] = input
            return 0, ""
        if cmd == "paste-buffer":
            self.pasted.append((t, self.buffers.pop(args[args.index("-b") + 1])))
            return 0, ""
        return 1, ""
