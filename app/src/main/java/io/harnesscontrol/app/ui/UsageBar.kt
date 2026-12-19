package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.sessions.SessionUsage
import io.harnesscontrol.app.sessions.UsageLevel
import io.harnesscontrol.app.sessions.usageLevel
import kotlinx.coroutines.delay

private const val USAGE_REFRESH_MS = 30_000L

/** Gold while there is room (look "Ruhe": the one accent), the error colour when the limit is used up; the number in the text tells the rest. */
@Composable
fun usageColor(level: UsageLevel): Color = if (level == UsageLevel.FULL) MaterialTheme.colorScheme.error else Hc.gold

/**
 * The limits of one session at the top of its chat (0.9.4), each in a line of its own and whole, never cut off: line 1 the cost (and the context, if the switch for the cost is on),
 * line 2 "5 h: 42 % verbraucht · neu 14:30", line 3 "Woche: 52 % verbraucht · neu Fr. 14:30". The numbers are what is USED (the field `used_percentage` of the status line). It reads the file the status line of the bot folder
 * keeps on the server every 30 s while the chat is open. A window the agent does not report has no line (nothing is made up). No data at all (no subscription, nothing answered yet): one grey line.
 */
@Composable
fun SessionUsageBar(vm: AppViewModel, ref: ChatRef) {
    LaunchedEffect(ref) { while (true) { vm.refreshUsage(ref); delay(USAGE_REFRESH_MS) } }
    val u: SessionUsage? = vm.usageOf(ref)
    val costOn = io.harnesscontrol.app.core.FunktionSchalterC.an(androidx.compose.ui.platform.LocalContext.current, io.harnesscontrol.app.core.FunktionSchalterC.W8)
    if (u == null) { UsageNone(stringResource(if (vm.profileOfSession(ref).usage == io.harnesscontrol.app.sessions.UsageSource.NONE) R.string.usage_unknown else if (vm.statusLineMissingOf(ref)) R.string.usage_no_statusline else R.string.usage_none), costOn, { CostChip(vm, ref) /* 0.9.2 C: W8 */ }, { ContextChip(vm, ref) }); return }
    UsageLines(u, System.currentTimeMillis() / 1000, { CostChip(vm, ref) /* 0.9.2 C: W8 */ }, { ContextChip(vm, ref) }, costOn)
}

/** What the lines say when there is no number: the reason in grey, and the chips (cost, context) in a line of their own, as with numbers. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsageNone(reason: String, costOn: Boolean, cost: @Composable () -> Unit, context: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { if (costOn) cost(); context() }
        Text(reason, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The lines of [SessionUsageBar] without the view model. [firstChip] is the cost (with the running time), [secondChip] the context fill; [costOn] is the switch of the cost: off, the line of the cost is not there (the context then
 * hangs on the 5 h line, so that there are two lines). Every text may break into a second line on a narrow screen with large letters, but is never cut with "…"; the bar is under its text, not beside it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UsageLines(u: SessionUsage, now: Long, firstChip: @Composable () -> Unit = {}, secondChip: @Composable () -> Unit = {}, costOn: Boolean = true) {
    val resetFmt = stringResource(R.string.usage_reset, "%1\$s")
    val guess = if (u.estimated) " (" + stringResource(R.string.usage_estimated) + ")" else ""
    val lines = listOfNotNull(
        u.fiveHour?.let { it to stringResource(R.string.usage_five_hour, it.percent.toInt()) },
        u.week?.let { it to stringResource(R.string.usage_week, it.percent.toInt()) },
    )
    if (lines.isEmpty()) { UsageNone(stringResource(R.string.usage_none), costOn, firstChip, secondChip); return }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        if (costOn) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { firstChip(); secondChip() }
        lines.forEachIndexed { i, (w, label) ->
            val color = usageColor(usageLevel(w.percent))
            val reset = io.harnesscontrol.app.sessions.resetLabel(w.resetsAt, now)?.let { " \u00b7 " + resetFmt.replace("%1\$s", it) } ?: ""
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(label + reset + (if (i == 0) guess else ""), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium, color = Hc.text2)
                if (i == 0 && !costOn) secondChip()
            }
            Box(Modifier.padding(top = 2.dp).testTag("usage_bar").fillMaxWidth().height(USAGE_BAR_HEIGHT).clip(RoundedCornerShape(ThemaWerte.ECKE_METER.dp)).background(color.copy(alpha = ThemaWerte.METER_SPUR))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((w.percent / 100).toFloat().coerceIn(0f, 1f)).background(color))
            }
        }
    }
}

val USAGE_BAR_HEIGHT = 3.dp
