package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatRef

/** Feinschliff 29: on a wide window (tablet, landscape) the chat list stands on the left and the chosen chat on the right. */
enum class PaneLayout { ONE, TWO }
class PaneWidths(val list: Int, val detail: Int)

const val TWO_PANE_MIN_DP = 840
const val LIST_PANE_DP = 360

fun layoutFor(widthDp: Int): PaneLayout = if (widthDp >= TWO_PANE_MIN_DP) PaneLayout.TWO else PaneLayout.ONE
fun paneWidths(widthDp: Int): PaneWidths = if (layoutFor(widthDp) == PaneLayout.TWO) PaneWidths(LIST_PANE_DP, widthDp - LIST_PANE_DP) else PaneWidths(widthDp, 0)

/** The width the chat has to itself, for the width of the bubbles; null: the whole window (one column). */
val LocalChatWidthDp = compositionLocalOf<Int?> { null }

@Composable
fun wideWindow(): Boolean = layoutFor(LocalConfiguration.current.screenWidthDp) == PaneLayout.TWO

/** The list on the left (the open chat marked), the chat on the right; [ref] null: nothing chosen, a friendly hint instead. The state stays in the view model (vm.screen). */
@Composable
fun ChatPanes(vm: AppViewModel, ref: ChatRef?, onHelp: (Int) -> Unit) {
    val w = paneWidths(LocalConfiguration.current.screenWidthDp)
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.width(w.list.dp).fillMaxHeight()) { ChatsScreen(vm, { onHelp(R.string.help_chats) }, active = ref) }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (ref == null) Text(
                stringResource(R.string.fs_t_pick_chat), Modifier.align(Alignment.Center).safeDrawingPadding(),
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            ) else key(ref) { CompositionLocalProvider(LocalChatWidthDp provides w.detail) { ChatScreen(vm, ref) { onHelp(R.string.help_chat) } } }
        }
    }
}
