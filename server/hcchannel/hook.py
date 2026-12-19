"""hc-hook <tool>: map a tool's native hook/notify payload to the generic hook event and send it.

claude  : stdin JSON (PreToolUse / Stop / UserPromptSubmit / Notification / StopFailure / SessionStart / SessionEnd / SubagentStart/Stop hooks; Interrupt from v2.1.335)
codex   : lifecycle hooks on stdin (UserPromptSubmit, Stop, Interrupt, SessionStart/End, PostToolUse, SubagentStart/Stop,
          PermissionRequest = the only one that waits: the app answers), or the old notify: last argv is a JSON string
          (notify = ["hc-hook", "codex"], only agent-turn-complete). https://learn.chatgpt.com/docs/hooks
gemini  : stdin JSON (AfterAgent / BeforeAgent / Notification / SessionStart / SessionEnd hooks); must print {} on stdout
qwen    : stdin JSON, hooks of the Claude Code family (UserPromptSubmit / Stop / SessionStart / SessionEnd / SubagentStart/Stop)
aider   : no payload (--notifications-command "hc-hook aider"); fires when it waits for input
Never fails the calling tool: errors go to stderr, exit code is always 0.
`hc-hook install <tool>` writes the hook entries into the tool's own settings file (setup.py).
"""
import json
import os
import re
import sys
from urllib.parse import urlsplit

from . import client, procs

MAX_TEXT = 20000          # an answer is shown whole in the app; the service takes up to protocol.MAX_TEXT
PERMISSION_WAIT = 115     # seconds hc-hook waits for the app (the service gives up after config hook_wait, the tool's hook timeout is 120)
STDIN_TOOLS = ("claude", "codex", "gemini", "qwen")
TARGET_MAX = 80           # what the app shows next to a tool name ("Edit  app.py"): one short line
_FILE_TOOLS = ("Read", "Edit", "Write", "MultiEdit", "NotebookEdit")
_CTRL = re.compile(r"[\x00-\x1f\x7f-\x9f]+")


def _line(v):
    return _CTRL.sub(" ", v).strip()[:TARGET_MAX] if isinstance(v, str) else ""


def tool_target(name, tin):
    """What may be said about a tool call (W1, "what the agent does right now"): a file NAME (no folder), the description Claude wrote for a
    shell command, else only the PROGRAM of the command (its arguments can hold passwords), the host of a web address, a file pattern, a task
    title. Never file contents, never command arguments. Everything else: nothing but the tool's name."""
    if not isinstance(tin, dict):
        return ""
    if name in _FILE_TOOLS:
        return _line(os.path.basename(str(tin.get("file_path") or tin.get("notebook_path") or "")))
    if name == "Bash":
        d = _line(tin.get("description"))
        if d:
            return d
        parts = str(tin.get("command") or "").split()
        return _line(os.path.basename(parts[0])) if parts else ""
    if name == "WebFetch":
        try:
            return _line(urlsplit(str(tin.get("url") or "")).hostname or "")
        except ValueError:
            return ""
    if name == "Glob":
        return _line(tin.get("pattern"))
    if name in ("Task", "Agent"):
        return _line(tin.get("description"))
    return ""


def outcome_of(tool, p):
    """How a turn ended when it did not end with Stop: "failed" (StopFailure: API error) or "aborted" (Interrupt); else None.
    Sent next to the event `ready`, so a daemon that does not know the field still sees `ready`."""
    if tool == "claude":
        return {"StopFailure": "failed", "Interrupt": "aborted"}.get(p.get("hook_event_name"))
    return None


def _session_start(p):
    """SessionStart: a new or resumed session is at its prompt. After /compact nothing changes."""
    return ("start", None) if p.get("source") != "compact" else None


def map_payload(tool, p):
    """(event, text) or None. Pure function, tested with stored payloads."""
    ev = p.get("hook_event_name")
    if ev in ("SubagentStart", "SubagentStop") and tool in ("claude", "codex", "qwen"):
        return ("subagent_start" if ev == "SubagentStart" else "subagent_stop"), None
    if tool == "claude":
        if ev == "PreToolUse":   # W1: the app shows what the agent is doing (async hook, see examples/claude-settings.json)
            return "tool", tool_target(p.get("tool_name"), p.get("tool_input"))
        if ev == "Stop":
            if p.get("stop_hook_active"):   # Claude Code continues because of a stop hook: a soft signal, state unchanged
                return None
            return "done", p.get("last_assistant_message")
        if ev in ("Interrupt", "StopFailure"):   # the turn ended without Stop: Claude waits for input again (Interrupt: v2.1.335+)
            return "ready", None
        if ev == "SessionEnd":   # /exit, logout, ...; /clear and /resume go on in the same process
            return (None if p.get("reason") in ("clear", "resume") else ("ended", None))
        if ev == "UserPromptSubmit":
            return "working", None
        if ev == "SessionStart":
            return _session_start(p)
        if ev == "Notification":
            nt = p.get("notification_type")
            if nt == "idle_prompt":   # may belong to an older turn: "idle" never overrides "working"
                return "idle", None
            if nt in ("permission_prompt", "agent_needs_input"):
                return "approval", None
    elif tool in ("codex", "qwen"):
        if tool == "codex" and p.get("type") == "agent-turn-complete":   # the old notify
            return "done", p.get("last-assistant-message")
        if ev == "UserPromptSubmit":
            return "working", None
        if ev == "Stop":
            return None if p.get("stop_hook_active") else ("done", p.get("last_assistant_message"))
        if ev == "SessionStart":
            return _session_start(p)
        if ev == "SessionEnd":
            return "ended", None
        if tool == "codex" and ev == "Interrupt":
            return "ready", None
        if tool == "codex" and ev == "PostToolUse":   # the tool ran: whatever was asked in the app (or at the keyboard) is answered
            return "working", None
    elif tool == "gemini":
        if ev == "SessionStart":
            return _session_start(p)
        if ev == "SessionEnd":
            return None if p.get("reason") == "clear" else ("ended", None)
        if ev == "AfterAgent":
            return "done", p.get("prompt_response")
        if ev == "BeforeAgent":
            return "working", None
        if ev == "Notification":
            return "waiting", None
    elif tool == "aider":
        return "done", None
    return None


def permission(tool, payload, name, secret):
    """PermissionRequest of Codex: ask the app and wait. The tool's hook JSON answer, or None (no decision: the tool asks in its own
    terminal dialog as usual)."""
    r = client.post("/v1/hook/permission", {"type": "hook_permission", "tool": tool, "session": name, "reg": secret,
                                            "payload": payload}, timeout=PERMISSION_WAIT)
    d = r.get("decision") if r.get("ok") else None
    return d if isinstance(d, dict) and d else None


def main(argv=None):
    argv = sys.argv[1:] if argv is None else argv
    if argv[:1] == ["install"]:
        from . import setup
        return setup.main(argv[1:])
    tool = argv[0] if argv else ""
    payload = {}
    try:
        raw = argv[-1] if len(argv) > 1 and argv[-1].lstrip().startswith("{") else \
            (sys.stdin.read() if not sys.stdin.isatty() and tool in STDIN_TOOLS else "")
        payload = json.loads(raw) if raw.strip() else {}
        name, secret = client.whoami()
        if tool == "codex" and payload.get("hook_event_name") == "PermissionRequest":
            if secret:
                d = permission(tool, payload, name, secret)
                if d:
                    print(json.dumps(d, ensure_ascii=False))
            else:
                print("hc-hook: not started via hc-run (HC_SECRET missing), ignored", file=sys.stderr)
            return 0
        mapped = map_payload(tool, payload)
        if mapped:
            if secret:
                text = (mapped[1] or "")[:MAX_TEXT] or None
                msg = {"type": "hook", "tool": tool, "event": mapped[0], "session": name, "reg": secret, "text": text}
                if mapped[0].startswith("subagent_") and payload.get("agent_id"):
                    msg["agent"] = str(payload["agent_id"])
                if mapped[0] == "tool":
                    msg["tool_name"] = _line(payload.get("tool_name"))[:100]
                if tool == "claude":   # the process of Claude Code (a restarted Claude names itself again); other tools: not sure how to find them, nothing is said
                    msg.update(procs.fields())
                if outcome_of(tool, payload):
                    msg["outcome"] = outcome_of(tool, payload)
                client.post("/v1/hook", msg, timeout=3)
                if tool == "claude" and payload.get("hook_event_name") == "Stop" and isinstance(payload.get("transcript_path"), str):
                    try: # the context fill from the transcript, for sessions without a status line (after the post: never delays the turn end)
                        from . import context
                        context.write(name, payload["transcript_path"], context.USAGE_DIR)
                    except Exception:  # noqa: BLE001
                        pass
            else:
                print("hc-hook: not started via hc-run (HC_SECRET missing), ignored", file=sys.stderr)
    except Exception as e:  # a hook must never break the tool it hangs on
        print("hc-hook:", e, file=sys.stderr)
    if tool == "gemini":
        print("{}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
