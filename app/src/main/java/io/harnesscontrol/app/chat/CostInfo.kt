package io.harnesscontrol.app.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.util.Locale

/** W8 (0.9.2): what a session has cost so far (an estimate of Claude Code at list price, it may differ from the bill) and how long it has been running; each may be unknown. */
class SessionCost(val usd: Double?, val durationMs: Long?)

/**
 * Reads `cost.total_cost_usd` and `cost.total_duration_ms` out of the status line JSON that `hc-statusline` keeps on the server (the same file the limits come from;
 * https://code.claude.com/docs/en/statusline, table "Available data"). Null if the file has neither.
 */
fun parseCost(json: String): SessionCost? = try {
    val c = JSONObject(json.trim()).optJSONObject("cost")
    val usd = c?.optDouble("total_cost_usd", Double.NaN)?.takeIf { !it.isNaN() && it >= 0 }
    val ms = c?.optLong("total_duration_ms", -1L)?.takeIf { it >= 0 }
    if (usd == null && ms == null) null else SessionCost(usd, ms)
} catch (_: Exception) {
    null
}

object CostFormat {
    /** "<1 min", "12 min", "1 h 05 min". */
    fun duration(ms: Long): String {
        val min = ms / 60_000
        return when { min < 1 -> "<1 min"; min < 60 -> "$min min"; else -> "${min / 60} h ${"%02d".format(min % 60)} min" }
    }

    /** "$1.23" with the decimal sign of [locale]; under a cent: "<$0.01". */
    fun usd(v: Double, locale: Locale = Locale.getDefault()): String = if (v > 0 && v < 0.01) "<\$0.01" else "\$" + String.format(locale, "%.2f", v)

    /** The duration to show: the one the status line reports, else (without it) the time since the first message of the chat; [fromChat] says which one it was. */
    fun durationOf(c: SessionCost?, firstMessageSec: Double?, nowMs: Long): Pair<Long, Boolean>? =
        c?.durationMs?.let { it to false } ?: firstMessageSec?.takeIf { it > 0 }?.let { (nowMs - (it * 1000).toLong()).coerceAtLeast(0) to true }
}

/** The costs read last, by "server/session" (see [AppViewModel.refreshUsage]). */
object CostStore {
    var map by mutableStateOf<Map<String, SessionCost?>>(emptyMap())
        private set

    fun put(key: String, cost: SessionCost?) { map = map + (key to cost) }
}
