"""hc-hook install <tool> [--file PATH] [--dry-run]: put the hook entries of Harness Control into the tool's own settings file.

Codex  ~/.codex/hooks.json (or $CODEX_HOME)  https://learn.chatgpt.com/docs/hooks  (timeout in seconds; Interrupt/SessionEnd at most 3)
Gemini ~/.gemini/settings.json               https://geminicli.com/docs/hooks/reference/  (timeout in milliseconds)
Qwen   ~/.qwen/settings.json                 https://qwenlm.github.io/qwen-code-docs/en/users/features/hooks/  (seconds)
Only entries with the command `hc-hook <tool>` are added, once; everything else in the file stays. A file that exists is copied to
<file>.hc-bak the first time. A file that is not the expected JSON is refused and never touched. Codex asks once to review and trust
new hooks (`/hooks` in Codex): that cannot be done from here.
"""
import argparse
import json
import os
import sys
import tempfile

# tool -> (settings file, [(event, matcher or None, timeout)])
SPECS = {
    "codex": ("~/.codex/hooks.json", [("SessionStart", None, 10), ("UserPromptSubmit", None, 10), ("PostToolUse", None, 10),
                                       ("PermissionRequest", None, 120), ("Stop", None, 10), ("Interrupt", None, 2),
                                       ("SubagentStart", None, 10), ("SubagentStop", None, 10), ("SessionEnd", None, 2)]),
    "gemini": ("~/.gemini/settings.json", [("SessionStart", "*", 5000), ("BeforeAgent", "*", 5000), ("AfterAgent", "*", 5000),
                                            ("Notification", "*", 5000), ("SessionEnd", "*", 2000)]),
    "qwen": ("~/.qwen/settings.json", [("SessionStart", None, 10), ("UserPromptSubmit", None, 10), ("Stop", None, 10),
                                        ("SubagentStart", None, 10), ("SubagentStop", None, 10), ("SessionEnd", None, 2)]),
}


def default_file(tool):
    if tool == "codex" and os.environ.get("CODEX_HOME"):
        return os.path.join(os.environ["CODEX_HOME"], "hooks.json")
    return os.path.expanduser(SPECS[tool][0])


def build(tool, doc):
    """`doc` with the hook entries of `tool` added (a new object; entries that are there already are not added again).
    ValueError if `doc` does not have the shape {"hooks": {event: [group, ...]}}."""
    cmd = "hc-hook " + tool
    if not isinstance(doc, dict) or not isinstance(doc.get("hooks", {}), dict):
        raise ValueError("the file is not a hooks object")
    out = json.loads(json.dumps(doc))
    hooks = out.setdefault("hooks", {})
    for ev, matcher, timeout in SPECS[tool][1]:
        groups = hooks.setdefault(ev, [])
        if not isinstance(groups, list) or not all(isinstance(g, dict) and isinstance(g.get("hooks", []), list) for g in groups):
            raise ValueError("%s is not a list of hook groups" % ev)
        if any(isinstance(h, dict) and h.get("command") == cmd for g in groups for h in g.get("hooks", [])):
            continue
        groups.append({**({"matcher": matcher} if matcher else {}), "hooks": [{"type": "command", "command": cmd, "timeout": timeout}]})
    return out


def _write(path, text, mode):
    d = os.path.dirname(path)
    os.makedirs(d, exist_ok=True)
    fd, tmp = tempfile.mkstemp(dir=d, prefix=".hc-")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(text)
        os.chmod(tmp, mode)
        os.replace(tmp, path)
    except BaseException:
        os.unlink(tmp)
        raise


def main(argv=None):
    ap = argparse.ArgumentParser(prog="hc-hook install", description=__doc__.split("\n\n")[0])
    ap.add_argument("tool")
    ap.add_argument("--file", help="settings file (default: the tool's own)")
    ap.add_argument("--dry-run", action="store_true", help="show the result, write nothing")
    a = ap.parse_args(argv)
    if a.tool not in SPECS:
        print("hc-hook install: no hook setup for %r (known: %s)" % (a.tool, ", ".join(sorted(SPECS))), file=sys.stderr)
        return 2
    path = a.file or default_file(a.tool)
    old_text = None
    try:
        if os.path.exists(path):
            with open(path, encoding="utf-8") as f:
                old_text = f.read()
        new = build(a.tool, json.loads(old_text) if old_text and old_text.strip() else {})
    except (ValueError, OSError) as e:
        print("hc-hook install: %s: %s (file left alone)" % (path, e), file=sys.stderr)
        return 1
    text = json.dumps(new, indent=2, ensure_ascii=False) + "\n"
    if a.dry_run:
        print(text, end="")
        return 0
    if old_text is not None and json.loads(old_text or "{}") == new:
        print("hc-hook install: %s already has the hooks" % path)
        return 0
    if old_text is not None and not os.path.exists(path + ".hc-bak"):
        _write(path + ".hc-bak", old_text, 0o600)
    _write(path, text, 0o600 if old_text is None else (os.stat(path).st_mode & 0o777))
    print("hc-hook install: hooks written to %s" % path)
    if a.tool == "codex":
        print("Codex asks once to review the new hooks: run /hooks in Codex and trust them.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
