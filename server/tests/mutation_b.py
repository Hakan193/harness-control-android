"""Mutation probe of package B (same machinery as tests/mutation.py): break the new code on purpose in a COPY, the suite must go red every time.

usage: python3 tests/mutation_b.py [numbers...]    (the original tree is never touched; sha256 shown before/after)
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from tests import mutation  # noqa: E402

U = "hcchannel/usage.py"
H, D, M, P, S, MC, CH = ("hcchannel/hook.py", "hcchannel/daemon.py", "hcchannel/menus.py", "hcchannel/protocol.py", "hcchannel/setup.py",
                         "hcchannel/mcp_shim.py", "hcchannel/codexhook.py")
MUTATIONS = [
    (H, 'return None if p.get("stop_hook_active") else ("done", p.get("last_assistant_message"))', 'return ("done", p.get("last_assistant_message"))',
     "Codex/Qwen Stop with stop_hook_active counted as done"),
    (H, "text = (mapped[1] or \"\")[:MAX_TEXT] or None", "text = (mapped[1] or \"\")[:2000] or None", "answer of the tool cut at 2000 characters again"),
    (H, 'return ("subagent_start" if ev == "SubagentStart" else "subagent_stop"), None', 'return ("subagent_stop" if ev == "SubagentStart" else "subagent_start"), None',
     "subagent start and stop swapped"),
    (H, 'if tool == "codex" and payload.get("hook_event_name") == "PermissionRequest":', "if False:", "Codex approval not asked in the app"),
    (H, 'd = r.get("decision") if r.get("ok") else None', 'd = r.get("decision")', "decision of a failed request taken"),
    (H, 'if tool == "codex" and ev == "PostToolUse":', 'if False:', "answered-at-the-keyboard approval never closes"),
    (H, 'return ("start", None) if p.get("source") != "compact" else None', 'return ("start", None)', "SessionStart after /compact resets the counter"),
    (H, 'return None if p.get("reason") == "clear" else ("ended", None)', 'return ("ended", None)', "Gemini /clear ends the session"),
    (D, "while len(run) > SUBAGENT_MAX:", "while False:", "subagent set unbounded"),
    (D, "            else:\n                run.pop(agent, None)\n            self.subagents[name] = run", "            else:\n                pass\n            self.subagents[name] = run",
     "a stopped subagent stays counted"),
    (D, "if now - t < SUBAGENT_TTL}", "if True}", "a subagent that never stopped keeps the light orange forever"),
    (D, 'if not m["agent"]:', "if False:", "subagent event without id counted"),
    (D, '            self.subagents.pop(name, None)\n            self._set_subagents(name, 0)\n        if m["event"] == "working":',
     '        if m["event"] == "working":', "SessionStart does not reset the counter"),
    (D, "        self.subagents.pop(name, None)\n        self._set_subagents(name, 0)\n        with self.lock:", "        with self.lock:", "a ended session keeps its subagents"),
    (D, '        self._upsert(name, approvals="relay")   # the app can answer approvals of this session from now on', "        pass", "approvals stay 'terminal' although the app answers"),
    (CH, 'd = {"behavior": "allow"} if selected == ["1"] and not custom else', 'd = {"behavior": "allow"} if True else', "everything is allowed"),
    (CH, '"message": custom or DENIED}', '"message": ""}', "deny reason of the user lost"),
    (CH, "tin[\"command\"] = \" \".join(shlex.quote(c) for c in cmd)", "tin[\"command\"] = cmd", "argv-form command not readable"),
    (D, "if full == wd or not files.inside(full, wd):", "if False:", "secret target outside the working folder"),
    (D, "or not SECRET_FILE.match(rel[-1]):", "or False:", "secret written to any file name"),
    (D, "if os.path.islink(final) or", "if False or", "secret target may be a link"),
    (D, 'for p in rel[:-1]) or not SECRET_FILE', 'for p in []) or not SECRET_FILE', "secret target inside .ssh allowed"),
    (D, 'if not card.get("secret") or card["secret"]["phase"] != "approved":', 'if not card.get("secret"):', "outcome accepted without approval"),
    (D, '            card["secret"]["phase"] = "done"   # once only', "            pass", "outcome accepted twice"),
    (D, "if open_now >= SECRET_OPEN_MAX:", "if False:", "unlimited open secret requests"),
    (D, 'elif s["phase"] == "approved" and now > s["deadline"]:', "elif False:", "no timeout after the approval"),
    (D, 'if c["status"] == "open" and now - s["born"] > self.cfg["secret_ask_wait"]:', "if False:", "no timeout of an unanswered request"),
    (D, 'self.log("secret_request", session=name)', 'self.log("secret_request", session=name, name=m["name"])', "variable name in the journal"),
    (D, 'if sel[0] == "deny":', 'if sel[0] == "never":', "deny is taken as allow"),
    (D, 'if not self.agents.get(name):   # the answer travels', "if False:   # the answer travels", "request without stream accepted"),
    (P, "if st not in SECRET_STATUS:", "if False:", "the app may report any status (denied)"),
    (P, 'if not isinstance(msg.get("payload"), dict):', "if False:", "permission hook without payload accepted"),
    (MC, 'for k in ("name", "reason", "target") if isinstance(a.get(k), str)}', 'for k in ("name", "reason", "target", "value") if isinstance(a.get(k), str)}',
     "a value argument is forwarded"),
    (M, "if not tail or not _FOOTER.match(tail[-1]) or _has_input_box(lines, 1):", "if not tail or _has_input_box(lines, 1):", "any last line counts as footer"),
    (M, "or _has_input_box(lines, 1):\n        return None\n    head = heading(tail[:-1])", ":\n        return None\n    head = heading(tail[:-1])", "idle prompt counts as dialog"),
    (M, "return next((l for l in cands if any(re.search(p, l) for p in pats)), None)", "return next((l for l in cands), None)", "any dialog is a first-start dialog"),
    (M, "        return not dialog_open(screen, prof)", "        return True", "Codex text pasted into a dialog"),
    (M, "m.title, m.kind = head, \"first_start\"", "m.title, m.kind = head, m.kind", "first-start card without its kind"),
    (D, "menu = menus.detect(scr, prof) or menus.detect_first_start(scr, prof)", "menu = menus.detect(scr, prof)", "first-start dialog not shown"),
    (D, 'hooked = s["tool"] == "claude" or bool(prof.get("hook_ready"))', 'hooked = s["tool"] == "claude"', "Codex text without the hook state"),
    (D, 'prof.get("submit_delay", 0.2))', "0.2)", "Enter right after the paste"),
    (S, 'if any(isinstance(h, dict) and h.get("command") == cmd for g in groups for h in g.get("hooks", [])):\n            continue',
     "if False:\n            continue", "hooks added twice"),
    (S, 'not os.path.exists(path + ".hc-bak")', "True", "backup overwritten"),
    (S, 'if not isinstance(doc, dict) or not isinstance(doc.get("hooks", {}), dict):', "if False:", "a foreign file shape is overwritten"),
    (S, 'return os.path.join(os.environ["CODEX_HOME"], "hooks.json")', 'return os.path.expanduser("~/.codex/hooks.json")', "CODEX_HOME ignored"),
    (D, '            self.last_done.pop(name, None)   # a new turn: its answer', '            pass   # a new turn: its answer', "answer of a quick second turn dropped as duplicate"),
    (D, '        self.last_done.pop(name, None)   # the text starts a new turn', '        pass   # the text starts a new turn', "text from the app does not start a new turn"),
    (D, "if st.st_size != offset:", "if False:", "resume at a wrong offset accepted"),
    (D, "if h.hexdigest() != sha:", "if False:", "upload not checked against its SHA-256"),
    (D, "flags = os.O_WRONLY | os.O_CREAT | os.O_TRUNC | os.O_NOFOLLOW", "flags = os.O_WRONLY | os.O_CREAT | os.O_NOFOLLOW", "a new start keeps the old part"),
    (D, "if (session, uid) in self.uploading:", "if False:", "the same upload twice at once"),
    (D, "if start >= size or end < start:", "if False:", "unsatisfiable range answered with something"),
    (D, 'self.send_header("X-HC-SHA256", h.hexdigest())', 'self.send_header("X-HC-SHA256", hashlib.sha256(b"").hexdigest())', "wrong checksum header"),
    (D, 'now - PART_TTL if n.startswith(".part-") else limit', "limit", "unfinished uploads kept as long as files"),
    (U, "math.isfinite(v) and 0 <= v <= 100", "math.isfinite(v)", "a percentage above 100 taken"),
    (U, "os.chmod(tmp, 0o600)", "os.chmod(tmp, 0o644)", "usage file readable by everybody"),
    (U, "if not isinstance(session, str) or not SESSION_RE.match(session) or session in (\".\", \"..\"):", "if False:", "any session name becomes a path"),
    (D, "        self.refresh_usage(name)   # a turn used up some of the limit", "        pass", "limits not refreshed after a turn"),
    (D, "now - self.usage_at.get(fn, -1e18) < gap", "False", "limits asked at every turn"),
    (U, "if used is None or which is None:", "if which is None:", "agy row without a percentage taken"),
]

if __name__ == "__main__":
    mutation.MUTATIONS = MUTATIONS
    sys.exit(mutation.main())
