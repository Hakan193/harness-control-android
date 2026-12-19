package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 0.9.4: the line "Ungelesene Nachrichten" before the first message that came since the chat was last looked at. Look "Ruhe": a quiet band across the whole width, to the edge of the screen. */
@Composable
fun UnreadDivider(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().layout { m, c -> // runs past the side margin of the list (12 dp) to the edge of the screen
            val extra = 12.dp.roundToPx()
            val p = m.measure(c.copy(minWidth = c.maxWidth + 2 * extra, maxWidth = c.maxWidth + 2 * extra))
            layout(c.maxWidth, p.height) { p.place(-extra, 0) }
        }.background(Hc.field).padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(stringResource(R.string.unread_divider), style = MaterialTheme.typography.labelMedium, color = Hc.text2) }
}

/**
 * Takes the REVERSED chat list ([ChatReverse]: entry 0 = the newest, at the bottom) to the entry at [index] so that it stands at the TOP of the screen and the newer ones, the unread, follow below it. If the unread
 * are fewer than the screen holds, the list stops at its newest entry. Waits for the entry to be laid out (its height decides how far to pull).
 */
suspend fun LazyListState.showFromTop(index: Int) {
    scrollToItem(index)
    val info = snapshotFlow { layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } }.filterNotNull().first()
    val room = layoutInfo.viewportSize.height - layoutInfo.beforeContentPadding - layoutInfo.afterContentPadding - info.size
    if (room > 0) scrollBy(-room.toFloat())
}

/**
 * [showFromTop], and for [settleMs] after it again whenever the height of the list changes while the finger has not touched it: lines above the list (the limits of the session arrive a moment after the chat opened) shrink
 * a list that is anchored at the bottom, and would push the top of the first unread message out of sight.
 */
suspend fun LazyListState.showFromTopSettled(index: Int, settleMs: Long = 3000) {
    showFromTop(index)
    var touched = false
    coroutineScope {
        launch { interactionSource.interactions.collect { if (it is DragInteraction.Start) touched = true } }
        withTimeoutOrNull(settleMs) { snapshotFlow { layoutInfo.viewportSize.height }.drop(1).collect { if (!touched && !isScrollInProgress) showFromTop(index) } }
        coroutineContext.cancelChildren()
    }
}
