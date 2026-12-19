package io.harnesscontrol.app.sessions

import org.json.JSONObject

/** One usage window of a subscription: how much is used ([percent] 0..100) and when it starts over ([resetsAt], Unix seconds, null = not known). */
data class UsageWindow(val percent: Double, val resetsAt: Long?)

/** The limits of a session: the 5 hour window and the week. [estimated]: the numbers were not reported by the agent but worked out (the screen says "estimated"). */
data class SessionUsage(val fiveHour: UsageWindow?, val week: UsageWindow?, val estimated: Boolean = false) {
    val worst get() = listOfNotNull(fiveHour, week).maxOfOrNull { it.percent }
}

enum class UsageLevel { OK, HIGH, FULL }

/** Green up to 60 %, amber up to 85 %, red above. */
fun usageLevel(percent: Double) = when { percent < 60 -> UsageLevel.OK; percent < 85 -> UsageLevel.HIGH; else -> UsageLevel.FULL }

private fun window(o: JSONObject?, now: Long): UsageWindow? {
    val used = o?.optDouble("used_percentage", Double.NaN) ?: return null
    if (used.isNaN()) return null
    val resets = o.optLong("resets_at", 0L).takeIf { it > 0 }
    return if (resets != null && resets <= now) null else UsageWindow(used.coerceIn(0.0, 100.0), resets) // a window that has started over is gone
}

/** Codex' `RateLimitSnapshot` (`primary`/`secondary` with `usedPercent`, `windowDurationMins`, `resetsAt`): up to 6 hours is the 5 hour window, longer the week. */
private fun codexWindows(root: JSONObject, now: Long): Pair<UsageWindow?, UsageWindow?> {
    var five: UsageWindow? = null; var week: UsageWindow? = null
    for (k in listOf("primary", "secondary")) {
        val o = root.optJSONObject(k) ?: continue
        val used = o.optDouble("usedPercent", Double.NaN); if (used.isNaN()) continue
        val resets = o.optLong("resetsAt", 0L).takeIf { it > 0 }; if (resets != null && resets <= now) continue
        val w = UsageWindow(used.coerceIn(0.0, 100.0), resets)
        if (o.optLong("windowDurationMins", 0L) in 1..360) five = w else week = w
    }
    return five to week
}

/**
 * Reads what Claude Code's status line gave out (`rate_limits.five_hour` and `rate_limits.seven_day`, each with `used_percentage` and `resets_at`) or the same object alone; an
 * `"estimated": true` next to it (written by a server part that only works the numbers out) is carried on. Null if there is nothing usable (no subscription, nothing answered yet).
 */
fun parseUsage(json: String, now: Long): SessionUsage? = try {
    val root = JSONObject(json.trim())
    val rl = root.optJSONObject("rate_limits") ?: root
    val cx = if (rl.has("primary") || rl.has("secondary")) codexWindows(rl, now) else null
    val u = SessionUsage(cx?.first ?: window(rl.optJSONObject("five_hour"), now), cx?.second ?: window(rl.optJSONObject("seven_day"), now), root.optBoolean("estimated", false))
    if (u.fiveHour == null && u.week == null) null else u
} catch (_: Exception) {
    null
}

/** When a window starts over, for the usage line: "HH:mm" if that is today (in [zone]), else the weekday and "HH:mm". Null if the agent gave no time. */
fun resetLabel(resetsAt: Long?, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault(), locale: java.util.Locale = java.util.Locale.getDefault()): String? {
    if (resetsAt == null) return null
    val t = java.time.Instant.ofEpochSecond(resetsAt).atZone(zone)
    val same = t.toLocalDate() == java.time.Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
    return java.time.format.DateTimeFormatter.ofPattern(if (same) "HH:mm" else "EEE HH:mm", locale).format(t)
}

/**
 * True if the usage file holds nothing but the server's own `kontext` (written by hc-hook after an answer): the session answered, but its status line does not hand the JSON
 * (and with it `rate_limits`) to `hc-statusline`, so no limits will ever come. Not true for an empty or unreadable file (nothing answered yet).
 */
fun statusLineMissing(json: String): Boolean = try {
    val o = JSONObject(json.trim()); o.length() > 0 && o.keys().asSequence().all { it == "kontext" }
} catch (_: Exception) {
    false
}

/** Reads the file the status line of the bot folder wrote ([USAGE_STATUSLINE_COMMAND]) for [session]; null for a name that is not a session name. */
fun usageReadCommand(session: String): String? = if (validSessionName(session)) inSh("cat \"$USAGE_DIR/$session.json\" 2>/dev/null; true") else null
