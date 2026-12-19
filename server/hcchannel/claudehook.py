"""Claude Code dialogs that are no plain allow/deny, taken from a PermissionRequest hook of type http.

AskUserQuestion: tool_input.questions[] (question, header, options[label, description], multiSelect); the hook answers with
decision.behavior "allow" and updatedInput = the original input plus `answers` {question: label}, several labels joined by commas.
ExitPlanMode: tool_input.plan / planFilePath; allow (updatedInput = the original input) or deny with a message.
Reference: https://code.claude.com/docs/en/hooks (PermissionRequest, AskUserQuestion, ExitPlanMode, HTTP hook fields).
Allow/deny of tool use is NOT here: that is the channel's permission relay
(https://code.claude.com/docs/en/channels-reference#relay-permission-prompts, Claude Code >= 2.1.234).
"""


def _plan_context(tin):
    """The whole plan, in pieces the card format takes (20 lines of 2000). Never cut silently: a plan that does not fit
    ends with a marker that says so and where to read the rest."""
    plan, path = str(tin.get("plan", "")), str(tin.get("planFilePath", ""))
    chunks = [plan[i:i + 2000] for i in range(0, len(plan), 2000)] or [""]
    room = 18 if path else 19
    if len(chunks) > room:
        shown = room * 2000
        chunks = chunks[:room - 1] + ["[plan shortened: %d of %d characters shown, read the whole plan in the terminal]"
                                      % (shown - 2000, len(plan))]
    return chunks + (["Plan file: " + path[:500]] if path else [])


def build_ask(p):
    """Card specs (one per question; one for the plan) or None for anything that is not ours or not in the documented form
    (then the terminal dialog stays)."""
    if not isinstance(p, dict) or p.get("hook_event_name") != "PermissionRequest":
        return None
    tin = p.get("tool_input")
    if not isinstance(tin, dict):
        return None
    if p.get("tool_name") == "ExitPlanMode":
        return [{"kind": "plan", "title": "Approve the plan?", "context": _plan_context(tin),
                 "options": [{"label": "Yes, proceed", "role": "allow"}, {"label": "No, keep planning", "role": "deny"}],
                 "multi": False, "allow_custom": True}]
    if p.get("tool_name") != "AskUserQuestion":
        return None
    questions = tin.get("questions")
    if not isinstance(questions, list) or not questions or not all(isinstance(q, dict) for q in questions):
        return None
    titles = [q.get("question") for q in questions]
    if not all(isinstance(t, str) and t for t in titles) or len(set(titles)) != len(titles):
        return None  # answers are keyed by the question text: two equal questions cannot be told apart
    specs = []
    for q in questions:
        raw = q.get("options")
        if not isinstance(raw, list) or not raw or not all(isinstance(o, dict) and isinstance(o.get("label"), str) and o["label"]
                                                          for o in raw):
            return None
        labels = [o["label"] for o in raw]
        if len(set(labels)) != len(labels) or (q.get("multiSelect") and any("," in l for l in labels)):
            return None  # several answers are joined with commas: equal or comma-bearing labels would be ambiguous
        opts = [{"label": o["label"][:200], **({"hint": str(o["description"])[:500]} if o.get("description") else {})}
                for o in raw]
        specs.append({"kind": "choice", "title": q["question"][:500],
                      "context": [str(q["header"])[:200]] if q.get("header") else [], "options": opts,
                      "multi": bool(q.get("multiSelect")), "allow_custom": True})
    return specs


def _given(labels, custom):
    """Several answers are joined with commas for Claude Code (build_ask refuses labels with commas); own text after them, nothing is dropped."""
    return (",".join(labels) + " — " + custom if labels else custom) if custom else ",".join(labels)


def decide(p, specs, answers):
    """The hook's JSON answer. `answers` = [(selected option ids, custom text or None)] per spec."""
    tin = p["tool_input"]
    if p["tool_name"] == "ExitPlanMode":
        (sel, custom), = answers
        d = {"behavior": "allow", "updatedInput": tin} if sel == ["1"] and not custom else \
            {"behavior": "deny", "message": custom or "The plan was not approved in the Harness Control app"}
    else:
        given = {q["question"]: _given([q["options"][int(i) - 1]["label"] for i in sel], c) for q, (sel, c) in zip(tin["questions"], answers)}
        d = {"behavior": "allow", "updatedInput": {**tin, "answers": given}}
    return {"hookSpecificOutput": {"hookEventName": "PermissionRequest", "decision": d}}
