"""Stand-in for the Codex CLI TUI, run inside a hc-run tmux session by test_b_e2e.py (nothing here was recorded from a real Codex).

Shows an input line with a placeholder, takes bracketed paste + Enter like a TUI, and reports through `hc-hook codex` with the lifecycle hooks of
https://learn.chatgpt.com/docs/hooks: SessionStart at start, UserPromptSubmit, PermissionRequest (text RISKY), Stop with last_assistant_message.
"""
import json
import os
import re
import subprocess
import sys
import termios
import tty


def out(s):
    sys.stdout.write(s)
    sys.stdout.flush()


def hook(ev, **kw):
    p = {"hook_event_name": ev, "session_id": "fake", "cwd": os.getcwd(), "model": "fake", "permission_mode": "default",
         "transcript_path": None, **kw}
    return subprocess.run([sys.executable, "-m", "hcchannel.hook", "codex"], input=json.dumps(p), capture_output=True, text=True,
                          env=os.environ).stdout


def prompt():
    out("\r\n▌ Ask Codex to do anything\r\n\r\n  ⏎ send   ⌃J newline   ⌃C quit\r\n")


def submit(text):
    hook("UserPromptSubmit", turn_id="t1", prompt=text)
    out("\r\nWorking...\r\n")
    if text.strip() == "RISKY":
        res = hook("PermissionRequest", turn_id="t1", tool_name="Bash", tool_input={"command": "rm -rf build", "description": None})
        reply = "allowed" if '"allow"' in res else "not allowed"
    else:
        reply = "Echo: " + text
    out(reply.replace("\n", "\r\n") + "\r\n")
    hook("Stop", turn_id="t1", stop_hook_active=False, last_assistant_message=reply)
    prompt()


fd = sys.stdin.fileno()
old = termios.tcgetattr(fd)
tty.setraw(fd)
try:
    out("\x1b[?2004h\x1b[2J\x1b[H>_ OpenAI Codex (fake)\r\n")
    prompt()
    hook("SessionStart", source="startup")
    buf, paste = "", False
    while True:
        data = os.read(fd, 65536).decode("utf-8", "replace")
        if not data:
            break
        for tok in re.split(r"(\x1b\[200~|\x1b\[201~|\r)", data):
            if tok == "\x1b[200~":
                paste = True
            elif tok == "\x1b[201~":
                paste = False
            elif tok == "\r" and not paste:
                text, buf = buf, ""
                if text == "QUIT":
                    sys.exit(0)
                submit(text)
            else:
                buf += tok.replace("\r", "\n") if paste else tok
finally:
    termios.tcsetattr(fd, termios.TCSADRAIN, old)
