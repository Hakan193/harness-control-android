package io.harnesscontrol.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.RemovePlan
import io.harnesscontrol.app.chat.swipeRevealed
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The bar while chats are chosen: cancel, the number, pin, delete. [canDelete] is false when every chosen chat is still running. */
@Composable
fun ChatSelectBar(count: Int, canDelete: Boolean, onClose: () -> Unit, onPin: () -> Unit, onDelete: () -> Unit, extra: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        HcIconButton(Icons.Rounded.Close, stringResource(R.string.cancel), onClose)
        Text(stringResource(R.string.chats_selected, count), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
        extra() // 0.9.2 C: W3, archive and mark as unread
        HcIconButton(Icons.Rounded.PushPin, stringResource(R.string.chats_pin), onPin)
        HcIconButton(Icons.Rounded.Delete, stringResource(R.string.chats_delete), onDelete, enabled = canDelete, tint = if (canDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val SWIPE_ACTION = 96.dp

/**
 * A row that is pulled to the left and shows a red "Delete" area; a tap on it calls [onRemove]. For a chat that is still running ([removable] false) the area is grey,
 * says so and does nothing. [revealed] is kept by the list (one row open at a time); [onReveal] reports a change.
 */
@Composable
fun SwipeRemoveRow(revealed: Boolean, enabled: Boolean, removable: Boolean, onReveal: (Boolean) -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val actionPx = with(LocalDensity.current) { SWIPE_ACTION.toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(revealed) { offset.animateTo(if (revealed) -actionPx else 0f) }
    Box(modifier) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Box(
                Modifier.width(SWIPE_ACTION).fillMaxHeight().background(if (removable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(enabled = revealed && removable, onClick = onRemove).padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(if (removable) R.string.chats_delete else R.string.chats_still_running), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                    color = if (removable) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box(
            Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }.background(MaterialTheme.colorScheme.background).draggable(
                rememberDraggableState { d -> scope.launch { offset.snapTo((offset.value + d).coerceIn(-actionPx, 0f)) } }, Orientation.Horizontal, enabled = enabled,
                onDragStopped = { val open = swipeRevealed(offset.value, actionPx); scope.launch { offset.animateTo(if (open) -actionPx else 0f) }; onReveal(open) },
            ),
        ) { content() }
    }
}

/** The question before removing: the number, and how many of the chosen ones are still running and stay. Nothing to remove = no button. */
@Composable
fun RemoveChatsDialog(plan: RemovePlan, onYes: () -> Unit, onNo: () -> Unit) {
    val res = LocalContext.current.resources
    val total = plan.go.size + plan.stay.size
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(res.getQuantityString(R.plurals.chats_remove_ask, plan.go.size, plan.go.size)) },
        text = {
            val stay = if (plan.stay.isEmpty()) "" else res.getQuantityString(R.plurals.chats_remove_stay, plan.stay.size, plan.stay.size, total) + "\n\n"
            Text(stay + stringResource(R.string.chats_remove_text))
        },
        confirmButton = { TextButton(onClick = onYes, enabled = plan.go.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.chats_delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onNo, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The snackbar "Removed - Undo" for the chats just removed; when it goes away (or the list is left) the removal is final and their history is deleted. */
@Composable
fun RemovedUndoEffect(vm: AppViewModel, snack: SnackbarHostState) {
    val gone = vm.removing
    val msg = stringResource(R.string.chats_removed_snack)
    val undo = stringResource(R.string.undo)
    LaunchedEffect(gone) {
        if (gone != null && snack.showSnackbar(msg, actionLabel = undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) vm.undoRemoveChats() else if (gone != null) vm.commitRemoveChats()
    }
    DisposableEffect(Unit) { onDispose { vm.commitRemoveChats() } }
}
