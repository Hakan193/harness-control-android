"""Codex CLI PermissionRequest hook (command hook): the approval card and the hook's JSON answer.

Input (stdin of the hook, https://learn.chatgpt.com/docs/hooks): hook_event_name "PermissionRequest", tool_name, tool_input
(`command`, `description` may be null), turn_id, session_id, cwd. Output: {"hookSpecificOutput": {"hookEventName": "PermissionRequest",
"decision": {"behavior": "allow"}}} or {"behavior": "deny", "message": ...}. `updatedInput`, `updatedPermissions` and `interrupt` fail closed
in Codex, so they are never sent. No output at all = the normal approval dialog in the terminal.
"""
import json
import shlex

DENIED = "The request was denied in the Harness Control app"


def build(p):
    """(tool_name, preview JSON text, description) or None for anything that is not a PermissionRequest of the documented shape."""
    if not isinstance(p, dict) or p.get("hook_event_name") != "PermissionRequest":
        return None
    name, tin = p.get("tool_name"), p.get("tool_input")
    if not isinstance(name, str) or not name.strip() or not isinstance(tin, dict):
        return None
    tin = dict(tin)
    cmd = tin.get("command")
    if isinstance(cmd, list) and all(isinstance(c, str) for c in cmd):
        tin["command"] = " ".join(shlex.quote(c) for c in cmd)   # argv form: one readable line
    desc = tin.get("description")
    return name[:200], json.dumps(tin, ensure_ascii=False)[:8000], desc if isinstance(desc, str) else ""


def decide(selected, custom):
    """The hook's answer for the app's choice: option 1 = allow, anything else = deny (with the user's own words if there are any)."""
    d = {"behavior": "allow"} if selected == ["1"] and not custom else {"behavior": "deny", "message": custom or DENIED}
    return {"hookSpecificOutput": {"hookEventName": "PermissionRequest", "decision": d}}
