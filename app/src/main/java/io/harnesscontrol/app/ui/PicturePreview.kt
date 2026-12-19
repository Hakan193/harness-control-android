package io.harnesscontrol.app.ui

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.automirrored.rounded.Message
import io.harnesscontrol.app.core.ThemaWerte
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.harnesscontrol.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 0.9.5: the preview before sending. Look "Ruhe" (draft `bild`): a page in the colour of the app (no more black layer with gradients and a blurred copy of the picture):
 * on top the close, the title "N pictures" with "Picture 2 of 3" and the bin; the picture in a rounded frame (swipe sideways between the pictures); the tool row; the text of the shown picture (own field per picture, the keyboard
 * opens only by a tap); the strip of the small pictures with a mark where a text exists; the line "Goes to ..."; and the gold button "N pictures send" over the whole width.
 * [onSend] is asked to send all (it may refuse, e.g. when the guard stops a text; the layer then stays); [onCancel] throws all away. [note] is a line of the screen below that must be read here (a refused text). [target]: the chat it goes to.
 */
@Composable
fun PicturePreview(drafts: PictureDrafts, motion: Boolean, sending: Boolean, note: String?, onAdd: () -> Unit, onSend: () -> Unit, onCancel: () -> Unit, target: String? = null) {
    val items = drafts.items
    val bitmaps = rememberDraftBitmaps(items)
    val pager = rememberPagerState { items.size }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var editAt by remember { mutableStateOf<Int?>(null) }
    var seen by remember { mutableIntStateOf(0) }
    val current = pager.currentPage.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    BackHandler(enabled = editAt == null, onBack = onCancel)
    LaunchedEffect(items.size) { // a picture was added: show it
        if (items.size > seen && seen > 0) { if (motion) pager.animateScrollToPage(items.lastIndex) else pager.scrollToPage(items.lastIndex) }
        seen = items.size
    }
    LaunchedEffect(current) { focus.clearFocus() } // another picture: the keyboard goes; it comes back only by a tap into the field
    Column(Modifier.fillMaxSize().swallowTouches().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding()) {
        PreviewTop(items.size, current, items.isNotEmpty(), onCancel) { if (!drafts.remove(current)) onCancel() }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) { // no plate behind the picture: a wide picture in a tall frame left big dark bars
            if (items.isEmpty()) {
                val text = stringResource(if (drafts.busy > 0) R.string.editor_loading else R.string.editor_failed)
                Column(Modifier.align(Alignment.Center).semantics { contentDescription = text }, horizontalAlignment = Alignment.CenterHorizontally) {
                    if (drafts.busy > 0) CircularProgressIndicator(color = Hc.gold)
                    Text(text, Modifier.padding(top = 12.dp), color = Hc.text2)
                }
            } else HorizontalPager(pager, Modifier.fillMaxSize(), key = { items.getOrNull(it)?.id ?: it }) { page ->
                val b = items.getOrNull(page)?.let { bitmaps[it.uri.toString()] }
                if (b != null) Box(Modifier.fillMaxSize(), Alignment.Center) { // the rounded frame is exactly the picture, whatever its shape
                    Image(b, stringResource(R.string.fs_c_viewer_page, page + 1, items.size), Modifier.aspectRatio(b.width.toFloat() / b.height).clip(RoundedCornerShape(ThemaWerte.ECKE_BILD.dp)), contentScale = ContentScale.Fit)
                }
                else Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Hc.gold) }
            }
        }
        if (items.isNotEmpty()) ToolRow { editAt = current }
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            note?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            val d = items.getOrNull(current)
            if (d != null) {
                Text(stringResource(R.string.pp_caption_kicker, current + 1).uppercase(), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = TextUnit(ThemaWerte.KICKER_LAUFWEITE_EM, TextUnitType.Em)), color = Hc.text3)
                androidx.compose.runtime.key(d.id) { CaptionField(d.caption, Modifier.fillMaxWidth()) }
            }
            if (items.isNotEmpty() && (items.size > 1 || PictureRules.room(items.size) > 0)) Strip(items, bitmaps, current, onPick = { scope.launch { pager.animateScrollToPage(it) } }, onAdd = if (PictureRules.room(items.size + drafts.busy) > 0) onAdd else null)
            if (target != null) Text(stringResource(R.string.pp_goes_to, target), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge, color = Hc.text2, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SendButton(items.size, enabled = items.isNotEmpty() && drafts.busy == 0 && !sending, onSend)
        }
        editAt?.let { i ->
            items.getOrNull(i)?.let { d ->
                ImageEditor(d.uri, onSend = { out -> drafts.replace(i, out); editAt = null }, onCancel = { editAt = null })
            }
        }
    }
}

/** Close on the left, the title and "Picture i of n" in the middle, the bin on the right (every control 48 dp). */
@Composable
private fun PreviewTop(n: Int, current: Int, any: Boolean, onCancel: () -> Unit, onRemove: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
        HcIconButton(Icons.Rounded.Close, stringResource(R.string.pp_discard), onCancel, Modifier.align(Alignment.CenterStart))
        if (any) Column(Modifier.padding(horizontal = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(pluralStringResource(R.plurals.pp_title_n, n, n), style = MaterialTheme.typography.titleMedium, maxLines = 1)
            if (n > 1) Text(stringResource(R.string.pp_sub, current + 1, n), style = MaterialTheme.typography.bodyMedium, color = Hc.text2, maxLines = 1)
        }
        if (any) HcIconButton(Icons.Rounded.Delete, stringResource(R.string.pp_remove), onRemove, Modifier.align(Alignment.CenterEnd))
    }
}

/** The tools of the picture: all of them live in the editor ([ImageEditor]); the row names the way in with the pencil in gold, as the draft shows the active tool. */
@Composable
private fun ToolRow(onEdit: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
        Column(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_CHIP.dp)).clickable(onClick = onEdit).padding(horizontal = 20.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HcIcon(Icons.Rounded.Edit, null, tint = Hc.gold)
            Text(stringResource(R.string.pp_edit), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = Hc.gold)
        }
    }
}

/** The small pictures under the text: a tap shows that one (the shown one has a gold frame, one with a text a small mark); the plus (dashed frame) takes more, until [MAX_PICTURES]. */
@Composable
private fun Strip(items: List<PicDraft>, bitmaps: Map<String, ImageBitmap>, current: Int, onPick: (Int) -> Unit, onAdd: (() -> Unit)?) {
    val add = stringResource(R.string.pp_add)
    val gold = Hc.gold; val dash = Hc.line2
    LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(items, key = { _, d -> d.id }) { i, d ->
            val label = stringResource(R.string.pp_thumb, i + 1, items.size)
            val shape = RoundedCornerShape(ThemaWerte.ECKE_CODE.dp)
            Box(
                Modifier.size(60.dp).clip(shape).background(Hc.field).border(if (i == current) 2.dp else 0.dp, gold, shape)
                    .clickable(onClickLabel = label) { onPick(i) }.semantics { contentDescription = label },
            ) {
                bitmaps[d.uri.toString()]?.let { Image(it, null, Modifier.size(60.dp), contentScale = ContentScale.Crop) }
                if (d.caption.text.isNotEmpty()) Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) { HcIcon(Icons.AutoMirrored.Rounded.Message, null, size = 14.dp, tint = MaterialTheme.colorScheme.onBackground) }
            }
        }
        if (onAdd != null) item(key = "add") {
            Box(
                Modifier.size(60.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_CODE.dp)).background(Hc.field).drawBehind { drawRoundRect(dash, cornerRadius = CornerRadius(ThemaWerte.ECKE_CODE.dp.toPx()), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))) }
                    .clickable(onClickLabel = add, onClick = onAdd).semantics { contentDescription = add }, contentAlignment = Alignment.Center,
            ) { HcIcon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onBackground) }
        }
    }
}

/** The text of one picture: a field in the colour s2 with a line, the message sign at the start; grows to four lines; takes at most [PictureRules.CAPTION_MAX] characters (the service keeps no more); a counter shows near the end. No focus of its own: the keyboard comes only by a tap. */
@Composable
private fun CaptionField(state: TextFieldState, modifier: Modifier) {
    val hint = stringResource(R.string.pp_caption_hint)
    val limit = remember { InputTransformation { if (length > PictureRules.CAPTION_MAX) revertAllChanges() } }
    Column(modifier) {
        val n = state.text.length
        if (PictureRules.showCounter(n)) Text(stringResource(R.string.pp_caption_count, n, PictureRules.CAPTION_MAX), Modifier.align(Alignment.End).padding(end = 12.dp, bottom = 2.dp), color = Hc.text2, style = MaterialTheme.typography.labelSmall)
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_KARTE.dp)).background(Hc.field).border(1.dp, Hc.line2, RoundedCornerShape(ThemaWerte.ECKE_KARTE.dp)).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            HcIcon(Icons.AutoMirrored.Rounded.Message, null, tint = Hc.text3); Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (n == 0) Text(hint, color = Hc.text3, style = TextStyle(fontSize = 16.sp))
                BasicTextField(
                    state, Modifier.fillMaxWidth().testTag("pp_caption").semantics { contentDescription = hint }, inputTransformation = limit,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp), cursorBrush = SolidColor(Hc.gold),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                )
            }
        }
    }
}

/** The send button over the whole width in gold; with more than one picture it says "N pictures send" (and so for TalkBack). */
@Composable
private fun SendButton(count: Int, enabled: Boolean, onClick: () -> Unit) {
    val label = if (count > 1) stringResource(R.string.pp_send_n, count) else stringResource(R.string.pp_send)
    androidx.compose.material3.Button(
        onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics { contentDescription = label }, enabled = enabled, shape = CircleShape,
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Hc.gold, contentColor = Hc.onGold, disabledContainerColor = Hc.field, disabledContentColor = Hc.text3),
    ) { HcIcon(Icons.Rounded.ArrowUpward, null); Spacer(Modifier.width(12.dp)); Text(label, style = MaterialTheme.typography.titleMedium) }
}

/** The pictures of the preview as bitmaps (at most 1280 px on the long side), by the address of the file; what is gone from the preview is let go. */
@Composable
private fun rememberDraftBitmaps(items: List<PicDraft>): Map<String, ImageBitmap> {
    val ctx = LocalContext.current
    val map = remember { mutableStateMapOf<String, ImageBitmap>() }
    val keys = items.map { it.uri.toString() }
    LaunchedEffect(keys) {
        map.keys.filter { it !in keys }.forEach { map.remove(it) }
        for (d in items) { val k = d.uri.toString(); if (k !in map) withContext(Dispatchers.IO) { decodeUri(ctx, d.uri, 1280) }?.let { map[k] = it } }
    }
    return map
}
