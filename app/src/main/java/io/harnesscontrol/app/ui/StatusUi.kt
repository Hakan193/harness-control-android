package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.Traffic
import io.harnesscontrol.app.chat.Why

val CardSign = Color(ThemaWerte.KARTENZEICHEN) // the open-card sign

@Composable
fun trafficText(t: Traffic, estimate: Boolean = true): String {
    val at = t.atMs?.let { io.harnesscontrol.app.core.TimeFormat.hm(it) } // 0.9.5: the last proof of the link, or the end of the session: "disconnected, last state 23:03"
    val res = when (t.why) {
        Why.WORKING -> R.string.status_working
        Why.WAITS_FOR_YOU -> R.string.status_waits_you
        Why.WAITS_FOR_SUBAGENTS -> R.string.status_waits_sub
        Why.DISCONNECTED -> if (at != null) R.string.status_disconnected_since else R.string.status_disconnected
        Why.UNCHECKED -> if (at != null) R.string.status_unchecked_since else R.string.status_unchecked
        Why.ENDED -> if (at != null) R.string.status_ended_at else R.string.status_ended
        Why.UNKNOWN -> R.string.status_unknown
    }
    val base = if (at != null) stringResource(res, at) else stringResource(res)
    return if (t.estimated && estimate) base + " " + stringResource(R.string.status_estimated) else base
}

/**
 * The status sign (look "Ruhe": states differ by sign and text, not by hue): working = three dots, waits for you = a gold dot (gold means "you can or must act"), waits for subagents = a gold ring, ended = a tick,
 * disconnected = a circle struck through, not checked / unknown = an empty ring. An open card is a small gold dot at the top right, separate from the state (0.9.2).
 */
@Composable
fun StatusDot(t: Traffic, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    val text = trafficText(t) + if (t.openCard) ", " + stringResource(R.string.status_open_card) else ""
    val gold = MaterialTheme.colorScheme.primary
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val ring = MaterialTheme.colorScheme.surface
    val phase = if (t.why == Why.WORKING) punktPhase() else null // 0.9.5: the three dots run in turn (1 200 ms), still without effects
    Canvas(modifier.size(size).semantics { contentDescription = text }) {
        val w = this.size.minDimension; val line = w * 0.14f
        when (t.why) {
            Why.WORKING -> listOf(0.18f, 0.5f, 0.82f).forEachIndexed { i, x -> drawCircle(soft, w * 0.12f, Offset(w * x, w / 2), alpha = punktDeckkraft(i, phase?.value ?: -1f)) }
            Why.WAITS_FOR_YOU -> drawCircle(gold, w * 0.36f, Offset(w / 2, w / 2))
            Why.WAITS_FOR_SUBAGENTS -> drawCircle(gold, w / 2 - line / 2, style = Stroke(line))
            Why.ENDED -> {
                drawLine(soft, Offset(w * 0.18f, w * 0.54f), Offset(w * 0.42f, w * 0.76f), line * 1.2f, StrokeCap.Round)
                drawLine(soft, Offset(w * 0.42f, w * 0.76f), Offset(w * 0.84f, w * 0.26f), line * 1.2f, StrokeCap.Round)
            }
            Why.DISCONNECTED -> {
                drawCircle(soft, w / 2 - line / 2, style = Stroke(line))
                drawLine(soft, Offset(w * 0.22f, w * 0.78f), Offset(w * 0.78f, w * 0.22f), line, StrokeCap.Round)
            }
            Why.UNCHECKED, Why.UNKNOWN -> drawCircle(soft, w / 2 - line / 2, style = Stroke(line * 0.8f))
        }
        if (t.openCard) { // the open card: gold dot with a ring in the background colour, so it reads on any colour
            val r = w * 0.27f; val c = Offset(w - r, r)
            drawCircle(ring, r + w * 0.07f, c); drawCircle(CardSign, r, c)
        }
    }
}
