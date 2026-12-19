package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import io.harnesscontrol.app.core.Tmux
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.Icons
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import io.harnesscontrol.app.core.TerminalFont
import io.harnesscontrol.app.core.TerminalPaste
import android.content.ClipboardManager
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.LinkState
import kotlinx.coroutines.delay
import org.connectbot.terminal.Terminal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TerminalScreen(live: LiveTerminal, display: DisplaySettings, onBack: () -> Unit, onHelp: () -> Unit, backLabel: Int = R.string.terminal_disconnect, showTmuxList: Boolean = false) {
    val ctx = LocalContext.current
    val kbLabel = stringResource(R.string.keyboard_toggle)
    var keyboardOn by remember { mutableStateOf(true) }
    // Our own input view instead of the library's: see TerminalInputView
    val input = remember { TerminalInputView(ctx) }
    SideEffect {
        input.translator = live.translator
        input.sink = { live.apply(it) }
    }
    val imm = remember { ctx.getSystemService(InputMethodManager::class.java) }
    val imeVisible = WindowInsets.isImeVisible
    var imeSeen by remember { mutableStateOf(false) } // the first report is "not visible yet"; only a hide after a show means the user closed it
    LaunchedEffect(imeVisible) { if (imeVisible) imeSeen = true else if (imeSeen) { keyboardOn = false; imeSeen = false } }
    // leaving this screen must take the keyboard away, or it stays open over the server list
    val host = LocalView.current // the input view is already detached when this runs, its window token is gone
    DisposableEffect(input) { onDispose { imm.hideSoftInputFromWindow(host.windowToken, 0) } }
    LaunchedEffect(input, keyboardOn) {
        delay(200) // the view has to be attached to the window first
        if (keyboardOn) {
            repeat(2) { // seen on the phone: once in a while the first request is lost; the second one costs nothing if the keyboard is already up
                input.requestFocus()
                imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
                delay(500)
            }
        } else {
            imm.hideSoftInputFromWindow(input.windowToken, 0)
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(backLabel))
            }
            Text(
                if (live.ended) stringResource(R.string.terminal_ended) else live.title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                maxLines = 1,
            )
            HcIconButton(Icons.Rounded.Keyboard, kbLabel, { keyboardOn = !keyboardOn })
            // the clipboard is read only now, on this tap (never in the background)
            HcIconButton(Icons.Rounded.ContentPaste, stringResource(R.string.fs_s_paste), { TerminalPaste.prepare(ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx))?.let(live::paste) })
            HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp)
        }
        StateBanner(live)
        NoticeBanner(live)
        if (showTmuxList) TmuxChips(live)
        Box(Modifier.weight(1f).fillMaxWidth().pinchToRememberFont(display)) {
            AndroidView(factory = { input }, modifier = Modifier.size(1.dp)) // needs a size, or Android refuses it the keyboard
            Terminal(
                terminalEmulator = live.emulator,
                modifier = Modifier.fillMaxSize(),
                initialFontSize = display.terminalFont.sp, // the size the user left; terminalSizeFor uses the same
                backgroundColor = TerminalBackground,
                foregroundColor = TerminalForeground,
                keyboardEnabled = false,
                onTerminalTap = { keyboardOn = true; input.requestFocus(); imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) },
            )
        }
        ExtraKeysBar(live)
    }
}

/** Connection state in words, with the next step: reconnecting 2 of 5, or lost with a retry button. */
@Composable
private fun StateBanner(live: LiveTerminal) {
    val s = live.state
    val text = when (s) {
        is LinkState.Reconnecting -> stringResource(R.string.reconnecting, s.attempt, s.of)
        LinkState.Lost -> stringResource(R.string.connection_lost)
        LinkState.Ended -> stringResource(R.string.terminal_ended)
        else -> null
    } ?: return
    var details by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
      Column {
        Row(Modifier.padding(horizontal = ThemaWerte.RAND_BLOCK.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
            if (s != LinkState.Ended && live.detail != null) TextButton(onClick = { details = !details }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.details)) }
            if (s == LinkState.Lost) TextButton(onClick = { live.retry() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.try_again)) }
        }
        if (details || s == LinkState.Ended) live.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(start = ThemaWerte.RAND_BLOCK.dp, end = ThemaWerte.RAND_BLOCK.dp, bottom = 8.dp)) }
      }
    }
}

/** A one-time remark about this session, e.g. tmux missing on the server; the user waves it away. */
@Composable
private fun NoticeBanner(live: LiveTerminal) {
    val n = live.notice ?: return
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = ThemaWerte.RAND_BLOCK.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(n), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
            TextButton(onClick = { live.notice = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) }
        }
    }
}

/**
 * A typing aid above the terminal: the running tmux sessions of the server's own (default) tmux server as chips; a tap types `tmux attach -t NAME` into the shell. Nothing is sent
 * by itself and no Enter: the user sends the line. Nothing is shown while there are none. The bot sessions (their own tmux server "hc") are not in this list, on purpose.
 */
@Composable
private fun TmuxChips(live: LiveTerminal) {
    var names by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(live) {
        while (!live.ended) {
            names = runCatching { Tmux.parseSessionNames(live.exec(Tmux.listCommand())?.output.orEmpty()) }.getOrDefault(names)
            delay(TMUX_LIST_MS)
        }
    }
    if (names.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Text(stringResource(R.string.tmux_running), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        names.forEach { n ->
            androidx.compose.material3.AssistChip(
                onClick = { live.send(Tmux.attachTyped(n)) }, label = { androidx.compose.material3.Text(n, maxLines = 1) },
                leadingIcon = { HcIcon(Icons.Rounded.Terminal, null, size = ICON_SMALL) },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(ThemaWerte.ECKE_GROSS.dp),
            )
        }
    }
}

/** How often the list of tmux sessions is asked for while the terminal is open. */
private const val TMUX_LIST_MS = 20_000L

/**
 * The library's own two-finger zoom is only a picture that goes back to normal at the end. This watches the same fingers (without taking the events: the library still draws its zoom)
 * and, when the pinch ends, makes the size the new one, which is kept ([DisplaySettings.chooseTerminalFont]).
 */
private fun Modifier.pinchToRememberFont(display: DisplaySettings): Modifier = pointerInput(display) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var scale = 1f
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.size > 1) scale *= event.calculateZoom()
        } while (event.changes.any { it.pressed })
        if (scale != 1f) display.chooseTerminalFont(TerminalFont.afterPinch(display.terminalFont, scale))
    }
}
