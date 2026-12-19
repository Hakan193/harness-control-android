package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.md.Block
import io.harnesscontrol.app.md.CodeBlock
import io.harnesscontrol.app.md.Heading
import io.harnesscontrol.app.md.ListItem
import io.harnesscontrol.app.md.Paragraph
import io.harnesscontrol.app.md.Quote
import io.harnesscontrol.app.md.Rich
import io.harnesscontrol.app.md.Rule
import io.harnesscontrol.app.md.SpanKind
import io.harnesscontrol.app.md.Table
import io.harnesscontrol.app.md.parseMarkdownCached
import kotlinx.coroutines.delay

/**
 * A message of the assistant, shown with its looks: code in a box with a copy button, bold, italic, struck-through, underlined and coloured (a small fixed palette) text, inline code, lists, headings, quotes, simple tables, links.
 * Nothing is fetched: no pictures, no HTML. A tap on a link only reports it ([onLink]); the caller asks before anything is opened. A tap on any other place
 * reports where it is in the message as it was written ([onTapAt]), so the reading aloud can go on from that sentence; [marked] is the sentence being read.
 */
@Composable
fun MarkdownText(raw: String, marked: IntRange?, onTapAt: (Int) -> Unit, onLink: (String) -> Unit) {
    val blocks = remember(raw) { parseMarkdownCached(raw) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { b -> BlockView(b, marked, onTapAt, onLink) }
    }
}

@Composable
private fun BlockView(b: Block, marked: IntRange?, onTapAt: (Int) -> Unit, onLink: (String) -> Unit) {
    val body = MaterialTheme.typography.bodyLarge.copy(fontFamily = HcSerif, lineHeight = 28.sp) // the answers of the agent are set like a magazine (Literata, 17/28)
    when (b) {
        is Paragraph -> RichText(b.text, body, marked, onTapAt, onLink)
        is Heading -> RichText(
            b.text,
            when (b.level) { 1 -> MaterialTheme.typography.headlineMedium; 2 -> MaterialTheme.typography.headlineSmall; 3 -> MaterialTheme.typography.titleMedium; else -> body }.copy(fontWeight = FontWeight.SemiBold),
            marked, onTapAt, onLink,
        )
        is CodeBlock -> CodeBox(b, marked, onTapAt)
        is ListItem -> Row(Modifier.padding(start = (b.depth * 16).dp)) {
            if (b.ordered) Text(b.number + ".", Modifier.width(28.dp), style = body)
            else Box(Modifier.width(18.dp).height(with(androidx.compose.ui.platform.LocalDensity.current) { body.lineHeight.toDp().takeIf { it.value > 0 } ?: 20.dp }), contentAlignment = Alignment.CenterStart) { // a bullet drawn as a small disc (filled on the first level, a ring below)
                Text(if (b.depth == 0) "\u2013" else "\u00B7", style = body, color = Hc.text3) // a dash list like in the draft (Gedankenstrich)
            }
            RichText(b.text, body, marked, onTapAt, onLink, Modifier.weight(1f))
        }
        is Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary.copy(alpha = ThemaWerte.ZITATSTRICH)))
            Spacer(Modifier.width(8.dp))
            RichText(b.text, body.copy(fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant), marked, onTapAt, onLink, Modifier.weight(1f))
        }
        is Table -> Column(Modifier.horizontalScroll(rememberScrollState())) {
            val small = MaterialTheme.typography.bodyMedium
            Row { b.header.forEach { c -> Box(Modifier.width(CELL).padding(4.dp)) { RichText(c, small.copy(fontWeight = FontWeight.Bold), marked, onTapAt, onLink) } } }
            HorizontalDivider()
            b.rows.forEach { r -> Row { r.forEach { c -> Box(Modifier.width(CELL).padding(4.dp)) { RichText(c, small, marked, onTapAt, onLink) } } } }
        }
        Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
    }
}

private val CELL = 130.dp

@Composable
private fun CodeBox(b: CodeBlock, marked: IntRange?, onTapAt: (Int) -> Unit) {
    val ctx = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1_500); copied = false } }
    Surface(color = Hc.field, shape = RoundedCornerShape(ThemaWerte.ECKE_CODE.dp), modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.padding(start = 10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(b.lang, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { copy(ctx, b.code.text); copied = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(if (copied) R.string.md_copied else R.string.md_copy)) }
            }
            Box(Modifier.horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
                RichText(b.code, MaterialTheme.typography.bodySmall.copy(fontFamily = HcMono, fontSize = 16.sp, lineHeight = 24.sp), marked, onTapAt, {}, softWrap = false)
            }
        }
    }
}

private fun copy(ctx: Context, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("code", text))
}

@Composable
private fun RichText(r: Rich, style: TextStyle, marked: IntRange?, onTapAt: (Int) -> Unit, onLink: (String) -> Unit, modifier: Modifier = Modifier, softWrap: Boolean = true) {
    val codeBg = Hc.field
    val linkColor = MaterialTheme.colorScheme.primary
    val markColor = MaterialTheme.colorScheme.primary.copy(alpha = ThemaWerte.MARKIERUNG)
    val darkText = MaterialTheme.colorScheme.onSurface.luminance() > 0.5f // light text = the dark theme: the palette has a colour for each
    val styled = remember(r, marked, codeBg, linkColor, markColor, darkText) {
        buildAnnotatedString {
            append(r.text)
            for (s in r.spans) addStyle(
                when (s.kind) {
                    SpanKind.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                    SpanKind.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                    SpanKind.CODE -> SpanStyle(fontFamily = HcMono, fontSize = 15.sp, background = codeBg)
                    SpanKind.LINK -> SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                    SpanKind.STRIKE -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                    SpanKind.UNDERLINE -> SpanStyle(textDecoration = TextDecoration.Underline)
                    SpanKind.COLOR -> SpanStyle(color = Color(ThemaWerte.opak(if (darkText) s.color!!.dark else s.color!!.light)))
                },
                s.start, s.end,
            )
            if (marked != null) { // the sentence being read: every shown character whose place in the written text lies inside it
                var i = 0
                while (i < r.src.size) {
                    if (r.src[i] in marked) { var j = i; while (j < r.src.size && r.src[j] in marked) j++; addStyle(SpanStyle(background = markColor), i, j); i = j } else i++
                }
            }
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        styled, style = style, softWrap = softWrap, onTextLayout = { layout = it },
        modifier = modifier.pointerInput(r) {
            detectTapGestures { pos ->
                val l = layout ?: return@detectTapGestures
                val off = l.getOffsetForPosition(pos).coerceIn(0, (r.text.length - 1).coerceAtLeast(0))
                val link = r.spans.firstOrNull { it.kind == SpanKind.LINK && off >= it.start && off < it.end }
                if (link != null) onLink(link.url!!) else if (off in r.src.indices) onTapAt(r.src[off])
            }
        },
    )
}
