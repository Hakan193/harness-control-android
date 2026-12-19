package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.harnesscontrol.app.core.BarKey
import io.harnesscontrol.app.core.ModState

private val KEY_HEIGHT = 24.dp

/** The arrows and Enter are drawn as icons (16 dp: the keys are only 24 dp high), all other keys show their name. */
private fun icon(k: BarKey): androidx.compose.ui.graphics.vector.ImageVector? = when (k) {
    BarKey.UP -> Icons.Rounded.KeyboardArrowUp
    BarKey.DOWN -> Icons.Rounded.KeyboardArrowDown
    BarKey.LEFT -> Icons.AutoMirrored.Rounded.KeyboardArrowLeft
    BarKey.RIGHT -> Icons.AutoMirrored.Rounded.KeyboardArrowRight
    BarKey.ENTER -> Icons.AutoMirrored.Rounded.KeyboardReturn
    else -> null
}

private fun label(k: BarKey) = when (k) {
    BarKey.ESC -> "ESC"
    BarKey.SLASH -> "/"
    BarKey.DASH -> "−"
    BarKey.HOME -> "HOME"
    BarKey.UP -> ""
    BarKey.END -> "END"
    BarKey.PGUP -> "PGUP"
    BarKey.TAB -> "TAB"
    BarKey.CTRL -> "CTRL"
    BarKey.ALT -> "ALT"
    BarKey.LEFT -> ""
    BarKey.DOWN -> ""
    BarKey.RIGHT -> ""
    BarKey.PGDN -> "PGDN"
    BarKey.SHIFT -> "SHIFT"
    BarKey.FN -> "FN"
    BarKey.BACKSLASH -> "\\"
    BarKey.PIPE -> "|"
    BarKey.TILDE -> "~"
    BarKey.STAR -> "*"
    BarKey.ENTER -> ""
    BarKey.DEL -> "DEL"
}

/**
 * The extra key row: all 22 keys in 2 rows of 11 (the arrows as an upside-down T), each 24 dp high and 1/11 of the width wide (about 35 dp on a 1080 px phone). CTRL, ALT, SHIFT and FN: tap = next key only,
 * long press = held (filled with a square when held, filled when armed). There is no other long press and no popup. The button that shows or hides the keyboard is in the header, not here.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExtraKeysBar(live: LiveTerminal) {
    live.modTick // read so the row redraws when a modifier changes
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(ThemaWerte.ECKE_TASTE.dp)

    @Composable
    fun RowScope.key(k: BarKey) {
        val state = when (k) { BarKey.CTRL -> live.mods.ctrl; BarKey.ALT -> live.mods.alt; BarKey.SHIFT -> live.mods.shift; BarKey.FN -> live.mods.fn; else -> ModState.OFF }
        val container = when (state) {
            ModState.OFF -> MaterialTheme.colorScheme.surfaceVariant
            ModState.ARMED -> MaterialTheme.colorScheme.primary
            ModState.LOCKED -> MaterialTheme.colorScheme.tertiary
        }
        val content = when (state) { ModState.OFF -> MaterialTheme.colorScheme.onSurfaceVariant; ModState.ARMED -> MaterialTheme.colorScheme.onPrimary; ModState.LOCKED -> MaterialTheme.colorScheme.onTertiary }
        Surface(
            shape = shape,
            color = container,
            contentColor = content,
            modifier = Modifier.weight(1f).height(KEY_HEIGHT).padding(1.dp).combinedClickable(
                role = Role.Button,
                onClick = { live.press(k) },
                onLongClick = if (k.isModifier) ({ haptic.performHapticFeedback(HapticFeedbackType.LongPress); live.hold(k) }) else null,
            ),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val ic = icon(k)
                    if (ic != null) HcIcon(ic, null, size = ICON_SMALL) else Text(label(k), fontSize = 10.sp, fontFamily = HcMono, textAlign = TextAlign.Center, maxLines = 1)
                    if (state == ModState.LOCKED) HcIcon(Icons.Rounded.Lock, null, size = 10.dp)
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        BarKey.ROWS.forEach { row -> Row(Modifier.fillMaxWidth()) { row.forEach { key(it) } } }
    }
}
