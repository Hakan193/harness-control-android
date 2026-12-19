package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.TextItem

/** the parts of the chat view of 0.9.2 that draw something (the rules behind them are in ChatA092.kt). */

/** The phone's own "remove animations" (Settings > Accessibility): the animator scale is 0. 1 if it cannot be read. */
fun animatorScale(ctx: Context): Float = runCatching { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)

/**
 * The picture on the clipboard of the phone, or null. An item counts as a picture if the clip says so (an image MIME type) or, because the clipboard tray of Samsung often says nothing there, if the provider of its
 * URI types it as a picture ([android.content.ContentResolver.getType]).
 */
fun clipboardPicture(ctx: Context): Uri? = runCatching {
    val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
    val clip = cm.primaryClip ?: return@runCatching null
    val said = cm.primaryClipDescription?.hasMimeType("image/*") == true
    (0 until clip.itemCount).firstNotNullOfOrNull { i -> clip.getItemAt(i).uri?.takeIf { said || runCatching { ctx.contentResolver.getType(it) }.getOrNull()?.startsWith("image/") == true } }
}.getOrNull()

/** The entry "paste picture from clipboard" of the attach menu: always there; the clipboard is read when it is tapped ([onPicture] with its picture, else [onNone]); [onDone] closes the menu. */
@Composable
fun AttachPasteItem(onPicture: (Uri) -> Unit, onNone: () -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.material3.DropdownMenuItem(
        text = { Text(stringResource(R.string.a92_attach_paste)) }, leadingIcon = { HcIcon(Icons.Rounded.ContentCopy, null) },
        onClick = { onDone(); clipboardPicture(ctx)?.let(onPicture) ?: onNone() }, modifier = modifier,
    )
}

/** The input of the chat in two rows: the field over the whole width (the text is typed as wide as it is sent), under it the tools [tools] on the left and the round [action] button on the right. */
@Composable
fun ChatComposerLayout(field: @Composable () -> Unit, tools: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit, action: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)) {
        Surface(shape = RoundedCornerShape(ThemaWerte.ECKE_EINGABE.dp), color = MaterialTheme.colorScheme.surface, border = androidx.compose.foundation.BorderStroke(1.dp, Hc.line2), modifier = Modifier.fillMaxWidth()) { field() } // look "Ruhe": no shadow, a line round it
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tools(); Spacer(Modifier.weight(1f)); action()
        }
    }
}

/** The picture of [u] with at most [maxPx] on its long side; null if it cannot be read. */
internal fun decodeUri(ctx: Context, u: Uri, maxPx: Int): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
    if (o.outWidth <= 0) return@runCatching null
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / sample > maxPx) sample *= 2
    ctx.contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) }?.asImageBitmap()
}.getOrNull()

/** The bar of the pinned message under the top line: a tap takes the list to it, the cross lets it go. */
@Composable
fun PinBar(item: TextItem, onGo: () -> Unit, onUnpin: () -> Unit) {
    Surface(color = Hc.field, shape = RoundedCornerShape(ThemaWerte.ECKE_BANNER.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.heightIn(min = 48.dp).clickable(onClick = onGo), verticalAlignment = Alignment.CenterVertically) {
            HcIcon(Icons.Rounded.PushPin, null, Modifier.padding(start = 12.dp), tint = MaterialTheme.colorScheme.primary, size = 18.dp)
            Text(ChatMessages.pinLine(item), Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            HcIconButton(Icons.Rounded.Close, stringResource(R.string.a92_unpin), onUnpin)
        }
    }
}

/** The day of the oldest message on the screen, as a pill at the top while the list moves. */
@Composable
fun FloatingDay(day: java.time.LocalDate, modifier: Modifier = Modifier) {
    val today = java.time.LocalDate.now()
    val text = when (io.harnesscontrol.app.chat.dayName(day, today)) {
        io.harnesscontrol.app.chat.DayName.TODAY -> stringResource(R.string.chat_today)
        io.harnesscontrol.app.chat.DayName.YESTERDAY -> stringResource(R.string.chat_yesterday)
        io.harnesscontrol.app.chat.DayName.DATE -> io.harnesscontrol.app.core.TimeFormat.dateLong(day)
    }
    Surface(modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = ThemaWerte.SCHEIBE_DICHT), shape = CircleShape) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** [FloatingDay] for a list: shows while the list moves and 1.2 s after; its own composable, so that the scrolling does not recompose the whole chat. */
@Composable
fun FloatingDayHost(listState: androidx.compose.foundation.lazy.LazyListState, items: List<io.harnesscontrol.app.chat.Item>, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(false) }
    val moving = listState.isScrollInProgress
    androidx.compose.runtime.LaunchedEffect(moving) { if (moving) shown = true else { kotlinx.coroutines.delay(1200); shown = false } }
    val top = if (shown) listState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } else null
    val day = top?.let { ChatMessages.floatingDay(items, ChatReverse.flip(it, items.size)) }
    if (day != null) FloatingDay(day, modifier)
}

/** The text of a message with all of it marked, handles to narrow it down and the "Copy" of the system (W5: copy a part of a bubble). Read only. */
@Composable
fun MarkableText(text: String, style: TextStyle) {
    var v by remember(text) { mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) }
    BasicTextField(v, { v = it.copy(text = text) }, textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface), readOnly = true, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
}

/** The newest message (a card too) comes in from below and fades in (look "Ruhe": 240 ms, 12 dp). */
@Composable
fun Modifier.arrives(): Modifier {
    val a = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { a.animateTo(1f, androidx.compose.animation.core.tween(io.harnesscontrol.app.core.ThemaWerte.KARTE_MS)) }
    return graphicsLayer { alpha = a.value; translationY = (1f - a.value) * io.harnesscontrol.app.core.ThemaWerte.KARTE_VERSATZ_DP.dp.toPx() }
}
