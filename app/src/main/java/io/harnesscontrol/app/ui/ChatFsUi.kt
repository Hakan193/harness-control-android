package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatRef

/** Small pieces of the chat screen of Feinschliff block C (ChatScreens.kt is too big to hold them): the draft place, the "N new" button, the search bar, the menu of a message, the arrow of the swipe, the loading hint. */

/** The drafts of the chats, kept in the phone's preferences (their own file, nothing of the history). */
object ChatDrafts {
    private var store: DraftStore? = null
    fun of(ctx: Context): DraftStore = store ?: synchronized(this) {
        store ?: DraftStore(PrefsKv(ctx.applicationContext.getSharedPreferences("hc_drafts", Context.MODE_PRIVATE))).also { store = it }
    }
    fun keyOf(ref: ChatRef) = ref.serverId + "|" + ref.session
}

private class PrefsKv(private val p: SharedPreferences) : DraftKv {
    override fun get(key: String): String? = p.getString(key, null)
    override fun put(key: String, value: String?) { p.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply() }
}

/** "Down" with the number of entries that came while reading above ("3 new"). */
@Composable
fun ScrollDownButton(below: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val desc = stringResource(R.string.fs_c_to_bottom)
    Surface(onClick, modifier.heightIn(min = 48.dp).semantics { contentDescription = desc }, shape = RoundedCornerShape(ThemaWerte.ECKE_SCHWEBEKNOPF.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (below > 0) { Text(stringResource(R.string.fs_c_new_below, below), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(4.dp)) }
            HcIcon(Icons.Rounded.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** The search bar of the chat: the field, "2 of 5", up (older) and down (newer), close. */
@Composable
fun ChatSearchBar(query: String, onQuery: (String) -> Unit, count: Int, current: Int, onOlder: () -> Unit, onNewer: () -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Surface(Modifier.fillMaxWidth().padding(vertical = 2.dp), shape = RoundedCornerShape(ThemaWerte.ECKE_EINGABE.dp), color = MaterialTheme.colorScheme.surface) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(
                query, onQuery, placeholder = { Text(stringResource(R.string.fs_c_search_hint)) }, singleLine = true, modifier = Modifier.weight(1f).focusRequester(focus),
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            )
            if (query.isNotBlank()) Text(if (count == 0) stringResource(R.string.fs_c_search_none) else stringResource(R.string.fs_c_search_count, current + 1, count), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HcIconButton(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.fs_c_search_older), onOlder, enabled = count > 0)
            HcIconButton(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.fs_c_search_newer), onNewer, enabled = count > 0)
            HcIconButton(Icons.Rounded.Close, stringResource(R.string.fs_c_search_close), onClose)
        }
    }
}

/** The menu of a long press on a message. */
@Composable
fun MessageMenu(expanded: Boolean, actions: List<MsgAction>, onDismiss: () -> Unit, pinned: Boolean = false, onPick: (MsgAction) -> Unit) {
    DropdownMenu(expanded, onDismiss) {
        actions.forEach { a ->
            val (icon, label) = when (a) {
                MsgAction.COPY -> Icons.Rounded.ContentCopy to R.string.fs_c_msg_copy
                MsgAction.REPLY -> Icons.AutoMirrored.Rounded.Reply to R.string.fs_c_msg_reply
                MsgAction.FORWARD -> Icons.Rounded.Share to R.string.fs_c_msg_forward
                MsgAction.READ_FROM -> Icons.AutoMirrored.Rounded.VolumeUp to R.string.fs_c_msg_read_from
                MsgAction.MARK -> Icons.Rounded.SelectAll to R.string.fs_c_msg_mark
                MsgAction.PIN -> Icons.Rounded.PushPin to (if (pinned) R.string.a92_unpin else R.string.a92_pin)
            }
            DropdownMenuItem(text = { Text(stringResource(label)) }, leadingIcon = { HcIcon(icon, null) }, onClick = { onPick(a) })
        }
    }
}

/** Text that can be marked with the finger only after "Mark text" (otherwise the long press belongs to the menu). */
@Composable
fun MaybeSelectable(on: Boolean, content: @Composable () -> Unit) { if (on) SelectionContainer(content = content) else content() }

/** The arrow that comes out at the left edge while a message is pulled to the right: grows with the pull, accent coloured once the reply is armed. */
@Composable
fun ReplyArrow(drag: Float, modifier: Modifier = Modifier) {
    val progress = (drag / REPLY_DRAG).coerceIn(0f, 1f)
    if (progress <= 0f) return
    val armed = replyArmed(drag)
    Box(
        modifier.padding(start = 4.dp).size(32.dp).graphicsLayer { alpha = progress; scaleX = 0.6f + 0.4f * progress; scaleY = 0.6f + 0.4f * progress }
            .background(if (armed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = ThemaWerte.TOENUNG_12), CircleShape),
        contentAlignment = Alignment.Center,
    ) { HcIcon(Icons.AutoMirrored.Rounded.Reply, stringResource(R.string.fs_c_swipe_reply), tint = if (armed) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, size = ICON_SMALL) }
}

/** What the empty list says while the connection is built or the entries have not arrived. */
@Composable
fun ChatLoadingHint() {
    val text = stringResource(R.string.fs_c_loading)
    val breath = atmen() // 0.9.5: it breathes quietly instead of a turning ring
    Row(Modifier.padding(vertical = 16.dp).graphicsLayer { alpha = breath.value }.semantics { contentDescription = text }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, color = Hc.text2, style = MaterialTheme.typography.bodyLarge)
    }
}

/** What the chat screen hands to a bubble besides the message itself: its widest size, the hits of the search in it, who wrote it (null: me), what the menu may do. */
class BubbleExtra(
    val maxWidth: androidx.compose.ui.unit.Dp, val hits: List<IntRange>, val current: IntRange?, val canWrite: Boolean, val who: String?, val onForward: () -> Unit,
    /** a tap on the quote at the start (its text) takes the list to the message it quotes; null = switched off. */
    val onQuote: ((String) -> Unit)? = null,
    /** W5: pin / unpin this message; null = no pinning here. [pinned]: it is the pinned one. */
    val onPin: (() -> Unit)? = null, val pinned: Boolean = false,
    /** W5: "Mark text" marks all of the text with handles to narrow it down (a part can be copied). */
    val markable: Boolean = false,
)

/** A card as a message: the text it gives when copied or shared, and what the menu of its long press does. */
class CardShare(val text: String, val canWrite: Boolean, val onCopy: () -> Unit, val onReply: () -> Unit, val onForward: () -> Unit)
