package io.harnesscontrol.app.overview

import io.harnesscontrol.app.sessions.inSh
import org.json.JSONObject

/**
 * The 5-hour window of a Claude subscription. There is no file in `~/.claude` that holds this and the documented commands (`/usage`, `/status`) only show it inside
 * a running session. The one documented way out: Claude Code hands `rate_limits.five_hour.used_percentage` and `resets_at` to the *status line script* the user
 * configured (docs: "Customize your status line", fields `rate_limits`, since the field exists only for Pro, Max and Ultra and only after the first answer of a session).
 * If the user's own status line script saves that object to [LIMITS_FILE], it is shown here. Otherwise: not available, and nothing is guessed.
 */
data class FiveHour(val usedPercent: Double, val resetsAt: Long)

const val LIMITS_FILE = "\$HOME/.config/harness-control/claude-limits.json"

val LIMITS_COMMAND: String = inSh("cat \"$LIMITS_FILE\" 2>/dev/null; true")

/** [json] is the `rate_limits` object as Claude Code gave it to the script. A window whose reset time has passed is gone (the docs say Claude Code drops it as well). */
fun parseFiveHour(json: String, now: Long): FiveHour? = try {
    val o = JSONObject(json.trim()).let { it.optJSONObject("rate_limits") ?: it }.optJSONObject("five_hour")
    val used = o?.optDouble("used_percentage", Double.NaN) ?: Double.NaN
    val resets = o?.optLong("resets_at", 0L) ?: 0L
    if (used.isNaN() || resets <= now) null else FiveHour(used.coerceIn(0.0, 100.0), resets)
} catch (_: Exception) {
    null
}

/** The status line script to put into `~/.claude/statusline.sh` (documented mechanism): it saves the limits and prints nothing. Shown in the help; the app never edits Claude's settings. */
const val STATUSLINE_SCRIPT = "#!/bin/sh\ninput=\$(cat)\nmkdir -p \"\$HOME/.config/harness-control\"\nprintf '%s' \"\$input\" | jq -c '{rate_limits: .rate_limits}' > \"\$HOME/.config/harness-control/claude-limits.json.tmp\" && mv \"\$HOME/.config/harness-control/claude-limits.json.tmp\" \"\$HOME/.config/harness-control/claude-limits.json\"\necho"
