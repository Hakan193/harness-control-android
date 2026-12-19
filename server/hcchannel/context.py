"""Context fill of a Claude session for the app: the field `kontext` in ~/.config/harness-control/usage/<session>.json.

Sources, best first:
1. The status line JSON Claude Code hands to the status line command: `context_window.used_percentage` (percent of the auto-compact window,
   from v2.1.336; null early in the session and after /compact), else `total_input_tokens` / `context_window_size`.
   Fields: https://code.claude.com/docs/en/statusline ("context window fields"). Not an estimate.
2. The transcript (JSONL, `transcript_path` of a hook): the `usage` of the last main-chain answer, input + cache_creation + cache_read tokens,
   divided by the window of the model. The window is not in the transcript: 200000 unless the model name says [1m] or the tokens already
   exceed it (then 1000000). Always marked `geschaetzt` (estimated).
The status line command replaces the whole file after each answer, so `kontext` is written again after it (hook, Stop) and is only the fallback
for the app, which reads `context_window` first.
Run by hand: python3 -m hcchannel.context <session> [transcript_path]
"""
import json
import os
import sys

USAGE_DIR = os.path.join(os.path.expanduser("~"), ".config", "harness-control", "usage")
WINDOW_DEFAULT, WINDOW_1M = 200_000, 1_000_000


def _pct(tokens, window):
    return round(min(100.0, tokens * 100.0 / window), 1)


def from_statusline(d):
    """`kontext` dict from the status line JSON, or None (no number yet / after /compact)."""
    cw = d.get("context_window") if isinstance(d, dict) else None
    if not isinstance(cw, dict):
        return None
    used = cw.get("used_percentage")
    if isinstance(used, (int, float)) and not isinstance(used, bool):
        return {"prozent": round(min(100.0, max(0.0, float(used))), 1), "geschaetzt": False, "quelle": "statuszeile"}
    tokens, size = cw.get("total_input_tokens"), cw.get("context_window_size")
    if isinstance(tokens, (int, float)) and isinstance(size, (int, float)) and tokens > 0 and size > 0:
        return {"prozent": _pct(tokens, size), "geschaetzt": False, "quelle": "statuszeile", "tokens": int(tokens), "fenster": int(size)}
    return None


def window_of(model, tokens):
    return WINDOW_1M if "[1m]" in (model or "") or tokens > WINDOW_DEFAULT else WINDOW_DEFAULT


def from_transcript(path):
    """`kontext` dict (always estimated) from the last main-chain `usage` of a transcript, or None."""
    last = None
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            for line in f:
                try:
                    d = json.loads(line)
                except ValueError:
                    continue
                m = d.get("message") if isinstance(d, dict) else None
                u = m.get("usage") if isinstance(m, dict) else None
                if isinstance(u, dict) and not d.get("isSidechain") and d.get("type") == "assistant":
                    last = (m.get("model"), u)
    except OSError:
        return None
    if last is None:
        return None
    model, u = last
    tokens = sum(int(u.get(k) or 0) for k in ("input_tokens", "cache_creation_input_tokens", "cache_read_input_tokens"))
    if tokens <= 0:
        return None
    w = window_of(model, tokens)
    return {"prozent": _pct(tokens, w), "geschaetzt": True, "quelle": "transkript", "tokens": tokens, "fenster": w}


def write(session, transcript=None, usage_dir=USAGE_DIR):
    """Put `kontext` into <usage_dir>/<session>.json (the other fields stay). The status line number wins over the transcript estimate.
    Returns the dict written, or None if there is nothing to say. A session name with a path in it is refused."""
    if not session or session != os.path.basename(session) or session.startswith("."):
        raise ValueError("not a session name: %r" % (session,))
    path = os.path.join(usage_dir, session + ".json")
    try:
        with open(path, encoding="utf-8") as f:
            cur = json.load(f)
        if not isinstance(cur, dict):
            cur = {}
    except (OSError, ValueError):
        cur = {}
    k = from_statusline(cur) or (from_transcript(transcript) if transcript else None)
    if k is None:
        return None
    cur["kontext"] = k
    os.makedirs(usage_dir, exist_ok=True)
    tmp = path + ".ctx.tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(cur, f)
    os.replace(tmp, path)
    return k


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit("usage: python3 -m hcchannel.context <session> [transcript_path]")
    print(json.dumps(write(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else None)))
