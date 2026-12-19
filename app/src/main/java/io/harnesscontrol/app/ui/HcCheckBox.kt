package io.harnesscontrol.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.core.FunktionSchalterB
import io.harnesscontrol.app.core.ThemaWerte

/**
 * The tick box of the look "Ruhe" (24 dp, round corners 7): gold fills in 140 ms, the tick comes 120 ms after; without movement it is there at once. The row around it is what is tapped.
 * Not clickable itself.
 */
@Composable
fun HcCheckBox(checked: Boolean, modifier: Modifier = Modifier) {
    val bewegt = rememberBewegung()
    val fill by animateFloatAsState(if (checked) 1f else 0f, tween(if (bewegt) ThemaWerte.CHECK_FUELL_MS else 0), label = "kaestchen")
    val rimAlpha = 1f - fill
    val tick by animateFloatAsState(if (checked) 1f else 0f, tween(if (bewegt) ThemaWerte.CHECK_HAKEN_MS else 0, delayMillis = if (bewegt && checked) ThemaWerte.CHECK_FUELL_MS else 0), label = "haken")
    val feel = rememberTickFeel()
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(checked) { if (first) first = false else feel() } // a light tap when it changes, not when the row only comes into view
    val gold = Hc.gold; val rim = Hc.line2
    val shape = RoundedCornerShape(ThemaWerte.ECKE_MINI.dp)
    Box(
        modifier.size(24.dp).clip(shape).drawBehind { drawRect(gold, alpha = fill) }.border(1.5.dp, rim.copy(alpha = rimAlpha), shape), // the rim goes while the gold comes
        contentAlignment = Alignment.Center,
    ) { HcIcon(Icons.Rounded.Check, null, Modifier.graphicsLayer { alpha = tick; scaleX = 0.6f + 0.4f * tick; scaleY = 0.6f + 0.4f * tick }, tint = Hc.onGold, size = 18.dp) }
}

/** A light tap for ticking a box, only if "Haptic feedback" (settings, functions) is on. */
@Composable
fun rememberTickFeel(): () -> Unit {
    val ctx = LocalContext.current
    val feel: HapticFeedback = LocalHapticFeedback.current
    return { if (FunktionSchalterB.an(ctx, FunktionSchalterB.HAPTIK)) feel.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
}
