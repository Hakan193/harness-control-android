package io.harnesscontrol.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.quick.COMPACT
import io.harnesscontrol.app.sessions.UsageSource
import org.json.JSONObject

/** How full the context window of a session is. [estimated]: worked out by the server from the transcript, not reported by Claude Code. */
data class ContextUsage(val percent: Int, val estimated: Boolean)

enum class ContextLevel { OK, WARN, FULL }

/** Orange from 80 %, red from 90 %. */
fun contextLevel(percent: Int) = when { percent >= 90 -> ContextLevel.FULL; percent >= 80 -> ContextLevel.WARN; else -> ContextLevel.OK }

private fun pct(d: Double) = Math.round(d.coerceIn(0.0, 100.0)).toInt()

/**
 * The usage file of a session. First `context_window` of Claude Code's status line JSON (https://code.claude.com/docs/en/statusline: `used_percentage`, else
 * `total_input_tokens` of `context_window_size`; both empty early in the session and after /compact), then the server's `kontext` (hcchannel/context.py, may be marked `geschaetzt`).
 */
fun parseContext(json: String): ContextUsage? = try {
    val root = JSONObject(json.trim())
    val cw = root.optJSONObject("context_window")
    val used = cw?.takeIf { !it.isNull("used_percentage") }?.optDouble("used_percentage", Double.NaN)?.takeIf { !it.isNaN() }
    val tokens = cw?.optDouble("total_input_tokens", 0.0) ?: 0.0
    val size = cw?.optDouble("context_window_size", 0.0) ?: 0.0
    val k = root.optJSONObject("kontext")?.optDouble("prozent", Double.NaN)?.takeIf { !it.isNaN() }
    when {
        used != null -> ContextUsage(pct(used), false)
        tokens > 0 && size > 0 -> ContextUsage(pct(tokens * 100 / size), false)
        k != null -> ContextUsage(pct(k), root.optJSONObject("kontext")?.optBoolean("geschaetzt", true) ?: true)
        else -> null
    }
} catch (_: Exception) {
    null
}

@Composable
fun contextColor(level: ContextLevel): Color = when (level) { ContextLevel.OK -> Color.Unspecified; ContextLevel.WARN -> Hc.gold; ContextLevel.FULL -> MaterialTheme.colorScheme.error }

/** "Context 63 %" next to the limit line (nothing for an agent that does not report it: [UsageSource.STATUSLINE] only). A tap: hint and the button "/compact senden". */
@Composable
fun ContextChip(vm: AppViewModel, ref: ChatRef) {
    if (vm.profileOfSession(ref).usage != UsageSource.STATUSLINE) return
    val c = vm.contextOf(ref) ?: return
    val level = contextLevel(c.percent)
    val color = contextColor(level).let { if (it == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else it }
    var open by remember { mutableStateOf(false) }
    Text(stringResource(if (c.estimated) R.string.context_label_est else R.string.context_label, c.percent), Modifier.heightIn(min = 32.dp).clickable { open = true }.wrapContentHeight(androidx.compose.ui.Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium, color = color)
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.context_title)) },
        text = {
            val hint = when (level) { ContextLevel.OK -> ""; ContextLevel.WARN -> "\n\n" + stringResource(R.string.context_hint_warn); ContextLevel.FULL -> "\n\n" + stringResource(R.string.context_hint_full) }
            Text(stringResource(if (c.estimated) R.string.context_text_est else R.string.context_text, c.percent) + hint)
        },
        confirmButton = { Button(onClick = { open = false; vm.sendQuick(ref, COMPACT) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.context_compact)) } },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.close)) } },
    )
}
