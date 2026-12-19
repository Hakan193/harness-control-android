package io.harnesscontrol.app.ui

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.harnesscontrol.app.chat.Guard
import io.harnesscontrol.app.chat.Verdict
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop

/** The text of the chat field as a String; a write from outside (dictation, send, a reply) puts the cursor at its end, so that the field scrolls along; typing keeps the cursor where it is. */
class InputText(private val state: TextFieldState) {
    operator fun getValue(thisRef: Any?, p: kotlin.reflect.KProperty<*>): String = state.text.toString()
    operator fun setValue(thisRef: Any?, p: kotlin.reflect.KProperty<*>, v: String) { state.edit { replace(0, length, v); placeCursorAtEnd() } }
}

/**
 * Saves the draft of the chat 300 ms after the last letter and once more when the chat is left. It reads the text in an effect, not in the composition of the screen: a letter composes nothing but the field (0.9.5, Tippen).
 * Like the effect it replaces, it saves the text once after the opening, too.
 */
@Composable
fun DraftSaver(state: TextFieldState, save: (String) -> Unit) {
    val latest by rememberUpdatedState(save)
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collectLatest { delay(300); latest(it) } }
    DisposableEffect(state) { onDispose { latest(state.text.toString()) } }
}

/**
 * The input field of the chat, state based: only such a field takes a picture (paste in the context menu, keyboard "commitContent", drag and drop; `contentReceiver` is not read by the value based TextField).
 * [state] holds the text; a picture goes to [onImage] (null: not taken); [guardFlow] looks at every paste: a key or a dangerous command is taken out of the field again and the question comes first.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatInputField(
    state: TextFieldState, guardFlow: GuardFlow, enabled: Boolean, readOnly: Boolean, placeholder: String,
    onImage: ((Uri) -> Unit)?, onEnter: () -> Unit, onEdited: () -> Unit, modifier: Modifier = Modifier,
) {
    val edited by rememberUpdatedState(onEdited)
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.drop(1).collect { edited() } }
    val guardPaste = remember(state, guardFlow) {
        InputTransformation {
            val after = asCharSequence().toString()
            val pasted = Guard.pasted(originalText.toString(), after)
            if (pasted != null && Guard.check(pasted) !is Verdict.Fine) {
                revertAllChanges() // the key never shows in the field
                guardFlow.submit(pasted) { r -> state.edit { replace(0, length, after.replaceFirst(pasted, r)); placeCursorAtEnd() } }
            }
        }
    }
    androidx.compose.material3.TextField(
        state, modifier.hardwareEnter(onEnter).receiveImage(onImage != null) { u -> onImage?.invoke(u) },
        enabled = enabled, readOnly = readOnly, inputTransformation = guardPaste, lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
        placeholder = { Text(placeholder) },
        colors = androidx.compose.material3.TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent),
    )
}
