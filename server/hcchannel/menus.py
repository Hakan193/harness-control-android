"""Detect terminal selection menus of coding agents in a tmux pane and answer them.

detect()  : screen text + profile -> Menu | None            (pure, tested with saved screens)
select()  : re-capture, check the menu is still the same, send keys, verify it is gone
Profiles are data files (profiles/<tool>.json), see PROTOKOLL.md section "Profiles".
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import uuid
from dataclasses import dataclass, field

from .protocol import SOCK_RE

PROFILE_DIRS = [os.path.join(os.path.expanduser(os.environ.get("HC_CONFIG_DIR", "~/.config/harness-control")),
                             "profiles"),
                os.path.join(os.path.dirname(__file__), "profiles")]
_BOX = "│┃║"
_BORDER = re.compile(r"^[╭╮╰╯┌┐└┘├┤─━═\-+ ]*$")


class TmuxError(Exception):
    pass


@dataclass
class Option:
    id: str
    label: str
    role: str = ""          # "allow" | "deny" | "" (from profile roles)
    checked: bool = False   # multi menus
    keys: list = field(default_factory=list)  # yes/no menus: keys that answer this option


@dataclass
class Menu:
    kind: str
    title: str
    context: list
    options: list
    pointer: int            # index of the highlighted option; -1 for yes/no prompts
    multi: bool
    mode: str               # "arrows" | "yesno"
    fingerprint: str
    custom_option: str = ""  # option id that lets the user type a free answer (profile custom_option)
    snapshot: str = ""       # the screen from the question down, pointer/check marks and timers left out

    def to_card(self):
        return {"kind": self.kind, "title": self.title, "context": self.context, "multi": self.multi,
                "options": [{"id": o.id, "label": o.label, "role": o.role, "checked": o.checked}
                            for o in self.options],
                "custom_option": self.custom_option}


@dataclass
class Result:
    ok: bool
    reason: str = ""
    keys: list = field(default_factory=list)


# ---------------------------------------------------------------- profiles
_cache = {}


def load_profile(name):
    if name in _cache:
        return _cache[name]
    for d in PROFILE_DIRS:
        p = os.path.join(d, name + ".json")
        if os.path.isfile(p):
            with open(p, encoding="utf-8") as f:
                prof = json.load(f)
            break
    else:
        with open(os.path.join(PROFILE_DIRS[-1], "default.json"), encoding="utf-8") as f:
            prof = json.load(f)
    _cache[name] = prof
    return prof


# ---------------------------------------------------------------- detection
def _clean(line):
    s = re.sub(r"^[\s" + _BOX + r"]+", "", line.rstrip())
    return re.sub(r"[\s" + _BOX + r"]+$", "", s)


def _kind(text, prof):
    for k in prof.get("kinds", []):
        if any(re.search(p, text) for p in k["match"]):
            return k["kind"]
    return "choice"


def _role(label, prof):
    for role, rx in prof.get("roles", {}).items():
        if re.search(rx, label):
            return role
    return ""


_VOLATILE = re.compile(r"(?i)esc to interrupt|\(\d+s\b|tokens")


def _snapshot(raw, start, prof):
    """Screen text from line `start` down, as it must look byte for byte when we press Enter. The pointer, the check
    marks and volatile lines (timers) are left out: they may legitimately change while we navigate."""
    out = []
    for l in raw[start:]:
        if _VOLATILE.search(l):  # fixed in code: a profile cannot blank the snapshot out
            continue
        l = re.sub(r"^([\s" + _BOX + r"]*)[" + re.escape(prof.get("pointer", "❯›>")) + r"●](?=\s*\d+[.)]\s)", r"\1 ", l)
        out.append(re.sub(r"\[[xX✓✔]\]|☑", lambda m: "☐" if m[0] == "☑" else "[ ]", l).rstrip())
    return "\n".join(out).rstrip()


def _finish(prof, title, context, opts, pointer, multi, mode, snapshot=""):
    vol = re.compile(prof.get("volatile", r"(?i)esc to interrupt|\(\d+s\b"))
    ctx = [c for c in context if not vol.search(c)]
    kind = _kind("\n".join(ctx + [title] + [o.label for o in opts]), prof)
    custom = ""
    if prof.get("custom_option"):
        for o in opts:
            if re.search(prof["custom_option"], o.label):
                custom = o.id
    fp = hashlib.sha1("\x00".join([kind, title, *ctx, *[o.label for o in opts]]).encode()).hexdigest()[:16]
    return Menu(kind, title, ctx, opts, pointer, multi, mode, fp, custom, snapshot)


def _is_border(s):
    return len(s) >= 3 and bool(_BORDER.match(s))


def _in_input_box(lines, i):
    """A single line between two border lines is the user's input box, not a menu."""
    return 0 < i < len(lines) - 1 and _is_border(lines[i - 1]) and _is_border(lines[i + 1])


def _has_input_box(lines, start):
    """Border / one line / border below `start`: the idle prompt of the harness. A real menu replaces it."""
    return any(not _is_border(lines[i]) and lines[i] and _in_input_box(lines, i) for i in range(max(start, 1), len(lines) - 1))


_EMPTY_INPUT = re.compile(r"^(?:aider)?[>›▌❯$#]$")   # an input line with nothing typed
# the user's own input line below a menu: prompt glyph followed by anything (a draft, a placeholder)
_INPUT_LINE = re.compile(r"^[>›▌❯]\s*\S")


def _real_menu(lines, block):
    """Model output that looks like a menu sits above the user's input. A real menu has no input box (border / line /
    border) and no input line with content below it. Enter into such an input would send the draft."""
    last = block[-1][0]
    return not _has_input_box(lines, last + 1) and not any(_INPUT_LINE.match(lines[i]) for i in range(last + 1, len(lines)))


def _detect_numbered(lines, prof, raw=None):
    raw = raw or lines
    ptrs = prof.get("pointer", "❯›>")
    opt_re = re.compile(r"^(?P<ptr>[" + re.escape(ptrs) + r"])?\s*(?P<num>\d+)[.)]\s+(?P<label>\S.*)$")
    max_gap = prof.get("max_gap", 2)
    max_trail = prof.get("max_trailing_lines", 6)
    cand = []
    for i, ln in enumerate(lines):
        m = opt_re.match(ln)
        if m and not _in_input_box(lines, i):
            cand.append((i, int(m["num"]), bool(m["ptr"]), m["label"].strip()))
    for end in range(len(cand) - 1, max(len(cand) - 6, -1), -1):
        block = [cand[end]]
        j = end
        while block[0][1] > 1 and j > 0 and cand[j - 1][1] == block[0][1] - 1 \
                and block[0][0] - cand[j - 1][0] <= max_gap + 1:
            j -= 1
            block.insert(0, cand[j])
        if block[0][1] != 1 or len(block) < 2:
            continue
        if sum(1 for b in block if b[2]) != 1:
            continue
        if sum(1 for ln in lines[block[-1][0] + 1:] if ln) > max_trail:
            continue  # stale menu somewhere in the scrollback
        if not _real_menu(lines, block):
            continue  # model output that looks like a menu: better no card than a wrong one
        first = block[0][0]
        k = first - 1
        while k >= 0 and (not lines[k] or _BORDER.match(lines[k])):
            k -= 1
        above = [(n, lines[n]) for n in range(k, max(-1, k - 12), -1) if lines[n] and not _is_border(lines[n])]
        # the question is the nearest line ending in "?" or ":" (up to 4 lines up), else the nearest line
        tn, title = next(((n, l) for n, l in above[:4] if l.endswith(("?", ":"))), above[0] if above else (k, ""))
        ctx = [l for l in lines[max(0, tn - 14):tn] if l and not _is_border(l)]
        opts, multi = [], True
        for _, num, _, label in block:
            label = re.sub(r"\s{2,}", " — ", label)
            cb = re.match(r"^(?:\[(?P<x>[ xX✓✔])\]|(?P<b>[☐☑]))\s*(?P<l>.*)$", label)
            if cb:
                checked = (cb["x"] or "").strip() != "" or cb["b"] == "☑"
                opts.append(Option(str(num), cb["l"], _role(cb["l"], prof), checked))
            else:
                multi = False
                opts.append(Option(str(num), label, _role(label, prof)))
        return _finish(prof, title, ctx, opts, [b[2] for b in block].index(True), multi, "arrows",
                       _snapshot(raw, tn, prof))
    return None


def _detect_yesno(lines, prof):
    """(Y)es/(N)o question as the LAST line of the screen (the harness waits there), letters only from the profile."""
    rx = prof.get("yesno")
    tail = [l for l in lines if l][-3:]
    if not rx or not tail or not re.search(rx, tail[-1]) or not re.search(r"[:?]\s*$", tail[-1]):
        return None
    line = tail[-1]
    opts = [Option(m[1].lower(), m[1] + m[2], "allow" if m[1].lower() == "y" else
                   "deny" if m[1].lower() == "n" else "", keys=[m[1].lower(), "Enter"])
            for m in re.finditer(r"\(([A-Za-z])\)([A-Za-z']*)", line)]
    if len(opts) < 2 or any(o.id not in prof.get("yesno_keys", "ynasdqj") for o in opts):
        return None
    return _finish(prof, line, tail[:-1], opts, -1, False, "yesno", "\n".join(l.rstrip() for l in tail))


# What the screen path may ever show as a card: menus that are no tool call, identified ONLY by their exact option
# names (in order) from recorded fixtures. The kind never comes from words in the command, a description or the title.
# This lock is code, not profile data. Name = option text up to the first "  " / " · " / " — " and without the ✔ mark.
KNOWN_MENUS = (
    ("limit", ("Stop and wait for limit to reset", "Add funds to continue with extra usage", "Upgrade your plan")),
    ("limit", ("Wait and continue automatically when the limit resets", "Stop")),
    ("model", ("Default (recommended)", "Sonnet", "Haiku")),
    ("login", ("Claude account with subscription", "Anthropic Console account", "3rd-party platform")),
)
# structure of a tool approval / plan / trust dialog: such a screen is closed for the screen path, even if options match
_TOOL_DIALOG = re.compile(r"^(?:Do you want to|Would you like to (?:proceed|run|make|create)|Do you trust)\b"
                          r"|^[" + re.escape("❯›>●") + r"]?\s*\d+[.)]\s+(?:Yes|No|Type something|Chat about this)\b"
                          r"|^Enter to select\b.*navigate", re.I)   # approval options, AskUserQuestion's own lines and footer


def _name(label):
    return re.split(r"\s{2,}| · | — ", label.replace("✔", " "), maxsplit=1)[0].strip()


def tool_dialog(screen):
    """True if the screen has the structure of a tool approval (Do you want to ... / options starting Yes, No)."""
    return any(_TOOL_DIALOG.match(_clean(l)) for l in screen.splitlines())


def detect(screen, prof, unlocked=False):
    """Return the Menu shown at the bottom of `screen`, or None. Profiles without recorded real screens
    ("cards": false: codex, gemini, default, aider) show no cards; the user sees the terminal instead.
    Locked (default): only KNOWN_MENUS, never on a screen with tool-approval structure. `unlocked` is for tests and
    the debug tool: the daemon never passes it."""
    if prof.get("cards") is not True:   # fails closed: a profile has to switch cards on explicitly
        return None
    raw = screen.splitlines()
    lines = [_clean(l) for l in raw]
    m = _detect_numbered(lines, prof, raw) or _detect_yesno(lines, prof)
    if m is None or unlocked:
        return m
    names = tuple(_name(o.label) for o in m.options)
    kind = next((k for k, opts in KNOWN_MENUS if opts == names), None)
    if kind is None or tool_dialog(screen):
        return None
    m.kind = kind
    return m


_FOOTER = re.compile(r"(?i)^(press )?(enter|return|esc|any key)\b.*\b(continue|confirm|close|dismiss|cancel|proceed)\b")


def detect_first_start(screen, prof):
    """The first-start dialog of a tool (development channels, autocompact notice, Code Mode, folder trust) as a DISPLAY-ONLY card, or None.
    Profile key `first_start`: regexes for the dialog's own words (an entry `[regex, "Title"]` gives the card that title where the dialog has no question line of its own). It needs the structure of a waiting dialog at the bottom of the screen
    (a numbered list with exactly one pointer, or a footer line like "Enter to continue" as the last line, and no input box): words the
    model wrote, or a dialog long gone from the scrollback, never match. The service never sends a key for such a card."""
    pats = prof.get("first_start")
    if not pats:
        return None
    raw = screen.splitlines()
    lines = [_clean(l) for l in raw]

    rxs = [(p, None) if isinstance(p, str) else (p[0], p[1]) for p in pats]

    def heading(cands):   # (line, title): the first line with the dialog's words; the title is the line itself unless the profile names one
        for l in cands:
            for rx, title in rxs:
                if re.search(rx, l):
                    return l, title or l
        return None, None
    m = _detect_numbered(lines, prof, raw)
    if m:
        head, title = heading(m.context + [m.title] + [o.label for o in m.options])   # Claude 2.1.348: "Yes, switch to ..." is only an option line
        if head is None:
            return None
        frame = max((i for i, c in enumerate(m.context) if c and set(c) <= {"▔"}), default=-1)   # the dialog's frame: what is above it is old output
        m.context = m.context[frame + 1:]
        m.context = [c for c in m.context if c != head] + ([m.title] if m.title != head else []) + ([head] if title != head else [])
        m.title, m.kind = title, "first_start"
        return m
    # no numbers (Claude Code 2.1.346): the pointer is a glyph in front of the option; it is cut off, or moving it would make a new card (a new fingerprint)
    tail = [re.sub(r"^[❯›]\s+", "", l) for l in lines if l and not _is_border(l)][-30:]
    if not tail or not _FOOTER.match(tail[-1]) or _has_input_box(lines, 1):
        return None
    head, title = heading(tail[:-1])
    if head is None:
        return None
    body = tail[tail.index(head) + 1:-1] # what stands above the heading is old output, not part of the dialog
    ctx = body if title == head else [head] + body
    m = _finish(prof, title, ctx, [Option("1", tail[-1])], 0, False, "arrows", "\n".join(tail))
    m.kind = "first_start"
    return m


def dialog_open(screen, prof):
    """Anything on the screen that waits for an answer: a tool approval, a menu, a first-start dialog."""
    return tool_dialog(screen) or detect(screen, {**prof, "cards": True}, unlocked=True) is not None \
        or detect_first_start(screen, prof) is not None


def screen_ready(screen, prof):
    """The screen lock before text is pasted. Default: the profile's idle prompt (`is_idle`). Profile `screen_lock: "no_dialog"` (Codex:
    its input line shows a placeholder that cannot be told from a draft): hooks say ready, the screen only has to show no dialog."""
    if prof.get("screen_lock") == "no_dialog":
        return not dialog_open(screen, prof)
    return is_idle(screen, prof) and detect_first_start(screen, prof) is None


def is_idle(screen, prof):
    """The tool waits for a new prompt: the last line is the profile's idle line (`idle` regex), the input line is there
    and empty, and nowhere on the screen is a menu, a choice list or an approval dialog. Fail closed: anything else is
    "not idle" and nothing is pasted (an old dialog still in view also counts)."""
    lines = [_clean(l) for l in screen.splitlines()]
    idle = prof.get("idle")
    idle = [idle] if isinstance(idle, str) else idle   # one regex or a list (the footer differs by version and mode)
    tail = [l for l in lines if l][-8:]   # blank rows below the prompt (a tall pane) must not hide it
    # THE input line: the middle line of the one-line box (border / line / border); tools without a box: the last line
    box = [lines[i] for i in range(len(lines)) if lines[i] and not _is_border(lines[i]) and _in_input_box(lines, i)]
    inp = (box or tail or [""])[-1]
    return bool(idle and tail and any(re.search(rx, tail[-1]) for rx in idle)) and not tool_dialog(screen) \
        and detect(screen, {**prof, "cards": True}, unlocked=True) is None \
        and not any(_INPUT_LINE.match(l) for l in tail) and bool(_EMPTY_INPUT.match(inp))


# ---------------------------------------------------------------- tmux
_TARGET_RE = re.compile(r"^=?hc-[A-Za-z0-9_.-]{1,60}(:[A-Za-z0-9_.]*)?\Z")
_NO_TARGET = ("load-buffer", "list-sessions")
_CMDS = ("capture-pane", "send-keys", "load-buffer", "paste-buffer", "has-session", "show-environment",
         "list-sessions", "display-message")


def tmux_run(args, input=None, timeout=5):
    """The only place that starts tmux. Needs `-L <hc socket>` (own tmux server, never the default one) and every
    target must be an hc-* session. TMUX and TMUX_PANE are removed from tmux's environment: tmux would take them as
    the default target."""
    if len(args) < 3 or args[0] != "-L" or not SOCK_RE.match(args[1]) or args[2] not in _CMDS:
        raise TmuxError("refused: tmux only on an own -L hc* server, commands %s: %r" % (_CMDS, args[:3]))
    targets = [args[i + 1] if i + 1 < len(args) else "" for i, a in enumerate(args) if a == "-t"]
    if len(targets) > 1 or (args[2] not in _NO_TARGET and not targets):
        raise TmuxError("refused: exactly one -t target needed, got %d" % len(targets))
    if targets and not _TARGET_RE.match(targets[0]):
        raise TmuxError("refused: target %r is not an hc-* session" % targets[0])
    env = {k: v for k, v in os.environ.items() if k not in ("TMUX", "TMUX_PANE")}
    p = subprocess.run(["tmux", *args], input=input, capture_output=True, text=True, timeout=timeout, env=env)
    return p.returncode, p.stdout


def capture(target, run=tmux_run):
    rc, out = run(["capture-pane", "-p", "-J", "-t", target])
    if rc != 0:
        raise TmuxError("capture failed for " + target)
    return out


def send_keys(target, keys, run=tmux_run):
    rc, _ = run(["send-keys", "-t", target, *keys])
    if rc != 0:
        raise TmuxError("send-keys failed for " + target)


# C0 controls except \n and \t, DEL, C1: ESC [ 2 0 1 ~ would end the bracketed paste and the rest would act as typed keys
_CONTROL = re.compile("[\x00-\x08\x0b-\x1f\x7f-\x9f]")


def send_text(target, text, submit_key="Enter", run=tmux_run, sleep=time.sleep, delay=0.2):
    """Paste text unchanged (umlauts, newlines, long lines) as one paste, then submit after `delay` seconds (profile `submit_delay`)."""
    text = _CONTROL.sub("", text)
    buf = "hc-" + uuid.uuid4().hex[:8]
    if run(["load-buffer", "-b", buf, "-"], input=text)[0] != 0:
        raise TmuxError("load-buffer failed")
    if run(["paste-buffer", "-p", "-d", "-b", buf, "-t", target])[0] != 0:
        raise TmuxError("paste-buffer failed")
    if submit_key:
        sleep(delay)  # let the TUI finish the paste before Enter, otherwise Enter can be swallowed
        send_keys(target, [submit_key], run)


# ---------------------------------------------------------------- answering
def keys_for(menu, chosen):
    """Key names that make `chosen` (list of option ids) the answer of `menu`."""
    ids = [o.id for o in menu.options]
    if menu.mode == "yesno":
        return list(menu.options[ids.index(chosen[0])].keys)
    want = {ids.index(c) for c in chosen}
    pos, keys = menu.pointer, []

    def move(to):
        nonlocal pos
        keys.extend((["Down"] if to > pos else ["Up"]) * abs(to - pos))
        pos = to
    if not menu.multi:
        move(ids.index(chosen[0]))
    else:
        for i, o in enumerate(menu.options):
            if o.checked != (i in want):
                move(i)
                keys.append("Space")
    return keys + ["Enter"] if menu.mode == "arrows" else keys


def _prompt_there(screen, menu):
    """yes/no prompt: the last non-empty line still starts with the question."""
    lines = [_clean(l) for l in screen.splitlines()]
    last = next((l for l in reversed(lines) if l), "")
    return last.startswith(menu.title.rstrip())


def select(target, menu, chosen, prof, run=tmux_run, sleep=time.sleep, timeout=4.0, unlocked=False):
    """Answer `menu`. Keys go one at a time; after each one the menu must still be there and have moved as expected.
    Anything else (menu gone, did not react, changed) stops BEFORE Enter: Enter must never land in an input line."""
    ids = [o.id for o in menu.options]
    if not chosen or any(c not in ids for c in chosen) or (len(chosen) > 1 and not menu.multi):
        return Result(False, "bad_choice")
    sent = []
    try:
        now = detect(capture(target, run), prof, unlocked)
        if now is None or now.fingerprint != menu.fingerprint or now.snapshot != menu.snapshot:
            return Result(False, "menu_changed")  # Enter only into the very screen the card was made from
        keys = keys_for(now, chosen)
        ptr, checked = now.pointer, [o.checked for o in now.options]
        for k in keys[:-1]:  # everything before the final Enter
            send_keys(target, [k], run)
            sent.append(k)
            sleep(0.2)
            screen = capture(target, run)
            if now.mode == "yesno":
                ok = _prompt_there(screen, menu)
            else:
                ptr += {"Down": 1, "Up": -1}.get(k, 0)
                if k == "Space":
                    checked[ptr] = not checked[ptr]
                cur = detect(screen, prof, unlocked)
                ok = cur is not None and cur.fingerprint == menu.fingerprint and cur.snapshot == menu.snapshot \
                    and cur.pointer == ptr \
                    and [o.checked for o in cur.options] == checked
            if not ok:
                return Result(False, "menu_changed", sent)
        send_keys(target, keys[-1:], run)
        sent.append(keys[-1])
        end = time.time() + timeout
        while time.time() < end:
            sleep(0.25)
            after = detect(capture(target, run), prof, unlocked)
            if after is None or after.fingerprint != menu.fingerprint:
                return Result(True, "", keys)
    except TmuxError as e:
        return Result(False, "tmux_error: " + str(e), sent)
    return Result(False, "menu_still_visible", sent)


def main(argv=None):
    ap = argparse.ArgumentParser(prog="hc-menu", description="Debug helper for menu detection")
    ap.add_argument("what", choices=["detect"])
    ap.add_argument("--profile", default="claude")
    g = ap.add_mutually_exclusive_group(required=True)
    g.add_argument("--file")
    g.add_argument("--session", help="hc-<name> session on the own tmux server (read only: capture-pane)")
    ap.add_argument("--socket", default="hc", help="tmux -L label of the own server (default hc)")
    a = ap.parse_args(argv)
    try:
        screen = open(a.file, encoding="utf-8").read() if a.file else capture(
            "=%s:" % a.session, lambda args, **kw: tmux_run(["-L", a.socket, *args], **kw))
    except TmuxError as e:
        print("hc-menu:", e, file=sys.stderr)
        return 2
    m = detect(screen, {**load_profile(a.profile), "cards": True}, unlocked=True)  # debug tool: show what the machinery sees
    print(json.dumps(m.to_card() | {"pointer": m.pointer, "fingerprint": m.fingerprint} if m else None,
                     ensure_ascii=False, indent=1))
    return 0 if m else 1


if __name__ == "__main__":
    sys.exit(main())
