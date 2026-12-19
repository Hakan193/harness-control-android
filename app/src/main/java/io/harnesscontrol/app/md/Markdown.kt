package io.harnesscontrol.app.md

enum class SpanKind { BOLD, ITALIC, CODE, LINK, STRIKE, UNDERLINE, COLOR }

/**
 * The only colours a message may use, written `{rot}text{/rot}`: [tag] is the written name, [dark] and [light] the colour (RGB) on the dark and on the light theme.
 * Dark shades keep 4.5:1 on the translucent bubbles over the lightest and darkest background point; light shades 4.5:1 over the plain page and 3:1 over the darkest clock point, and stay saturated and apart from the text and from each other, see ChatBubbleContrastTest.
 */
enum class MdColor(val tag: String, val dark: Int, val light: Int) {
    ROT("rot", 0xFFBBB3, 0xA00033), GRUEN("gruen", 0x3DF05A, 0x005C1F), GELB("gelb", 0xFFBF7E, 0x952500), BLAU("blau", 0xA6CFFF, 0x003DCD), GOLD("gold", 0xFEC300, 0x644B00)
}

/** [start] until [end] of the shown text has this look; for a LINK, [url] is where it goes; for a COLOR, [color] says which. */
class RichSpan(val start: Int, val end: Int, val kind: SpanKind, val url: String? = null, val color: MdColor? = null)

/** Shown text with its looks. [src] says for every shown character where it stands in the message as it was written (the reading aloud and the tap on a sentence work on that). */
class Rich(val text: String, val spans: List<RichSpan>, val src: IntArray)

sealed interface Block
class Paragraph(val text: Rich) : Block
class Heading(val level: Int, val text: Rich) : Block
class CodeBlock(val lang: String, val code: Rich) : Block
class ListItem(val ordered: Boolean, val number: String, val depth: Int, val text: Rich) : Block
class Quote(val text: Rich) : Block
class Table(val header: List<Rich>, val rows: List<List<Rich>>) : Block
object Rule : Block

/** Only web links are ever opened: http and https, one address without blanks. */
fun safeLink(url: String): Boolean = Regex("^https?://[^\\s<>]+$").matches(url)

private const val MAX_DEPTH = 6
private const val PUNCT = "\\`*_{}[]()#+-.!|<>~\"'&:;,?/=@^%$"

private class Out {
    val sb = StringBuilder()
    val src = ArrayList<Int>()
    val spans = ArrayList<RichSpan>()
    fun add(c: Char, at: Int) { sb.append(c); src.add(at) }
    fun rich() = Rich(sb.toString(), spans, src.toIntArray())
}

/** The end (exclusive) of the code span that starts with a run of [n] backticks at [i], or -1. */
private fun codeEnd(raw: String, i: Int, n: Int, to: Int): Int {
    var j = i + n
    while (j < to) {
        if (raw[j] == '`') { var k = j; while (k < to && raw[k] == '`') k++; if (k - j == n) return j; j = k } else j++
    }
    return -1
}

/** The position of the closing [delim] for a look that starts before [from]; code spans and escaped marks are skipped. */
private fun findClose(raw: String, from: Int, to: Int, delim: String): Int {
    val c = delim[0]
    var j = from
    while (j < to) {
        val ch = raw[j]
        if (ch == '\\' && j + 1 < to) { j += 2; continue }
        if (ch == '`') { var k = j; while (k < to && raw[k] == '`') k++; val e = codeEnd(raw, j, k - j, to); j = if (e >= 0) e + (k - j) else k; continue }
        if (ch == c && raw.startsWith(delim, j)) {
            var run = 0; while (j + run < to && raw[j + run] == c) run++
            if (delim.length == 1) { // a single mark: not part of a longer run, not after a blank, for "_" not inside a word
                if (run == 1 && j > from && !raw[j - 1].isWhitespace() && (c != '_' || j + 1 >= to || !raw[j + 1].isLetterOrDigit())) return j
            } else if (run >= delim.length && j > from && !raw[j - 1].isWhitespace()) return j + run - delim.length // the last marks of a longer run close
            j += run; continue
        }
        j++
    }
    return -1
}

private fun inline(raw: String, from: Int, to: Int, out: Out, depth: Int = 0) {
    var i = from
    while (i < to) {
        val c = raw[i]
        when {
            c == '\\' && i + 1 < to && raw[i + 1] in PUNCT -> { out.add(raw[i + 1], i + 1); i += 2 }
            c == '`' -> {
                var k = i; while (k < to && raw[k] == '`') k++
                val n = k - i; val e = codeEnd(raw, i, n, to)
                if (e < 0) { for (x in i until k) out.add('`', x); i = k } else {
                    val s0 = out.sb.length
                    for (x in k until e) out.add(raw[x], x)
                    if (out.sb.length > s0) out.spans.add(RichSpan(s0, out.sb.length, SpanKind.CODE))
                    i = e + n
                }
            }
            (c == '*' || c == '_') && depth < MAX_DEPTH -> { val e = look(raw, i, to, out, depth); if (e >= 0) i = e else { out.add(c, i); i++ } }
            (c == '~' || c == '+') && depth < MAX_DEPTH -> { val e = doubled(raw, i, to, out, depth); if (e >= 0) i = e else { out.add(c, i); i++ } }
            c == '{' && depth < MAX_DEPTH -> { val e = colour(raw, i, to, out, depth); if (e >= 0) i = e else { out.add(c, i); i++ } }
            c == '[' && depth < MAX_DEPTH -> { val e = link(raw, i, to, out, depth); if (e >= 0) i = e else { out.add(c, i); i++ } }
            (c == 'h') && (raw.startsWith("http://", i) || raw.startsWith("https://", i)) && (i == from || !raw[i - 1].isLetterOrDigit()) -> {
                var e = i; while (e < to && !raw[e].isWhitespace() && raw[e] != '<' && raw[e] != '>') e++
                while (e > i && raw[e - 1] in ".,;:!?)\"'") e--
                val url = raw.substring(i, e)
                if (!safeLink(url)) { out.add(c, i); i++ } else {
                    val s0 = out.sb.length; for (x in i until e) out.add(raw[x], x)
                    out.spans.add(RichSpan(s0, out.sb.length, SpanKind.LINK, url)); i = e
                }
            }
            else -> { out.add(c, i); i++ }
        }
    }
}

/** Bold, italic or both starting at [i]; writes them out and returns the position after them, or -1 if [i] opens nothing. */
private fun look(raw: String, i: Int, to: Int, out: Out, depth: Int): Int {
    val c = raw[i]
    fun emit(open: Int, close: Int, kinds: List<SpanKind>, end: Int): Int {
        val s0 = out.sb.length
        inline(raw, open, close, out, depth + 1)
        if (out.sb.length > s0) for (k in kinds) out.spans.add(RichSpan(s0, out.sb.length, k))
        return end
    }
    if (c == '*' && raw.startsWith("**", i) && i + 2 < to && !raw[i + 2].isWhitespace()) {
        val e = findClose(raw, i + 2, to, "**")
        if (e > i + 2) return emit(i + 2, e, listOf(SpanKind.BOLD), e + 2)
    }
    if (i + 1 < to && !raw[i + 1].isWhitespace() && raw[i + 1] != c && (c == '*' || i == 0 || !raw[i - 1].isLetterOrDigit())) {
        val e = findClose(raw, i + 1, to, c.toString())
        if (e > i + 1) return emit(i + 1, e, listOf(SpanKind.ITALIC), e + 1)
    }
    return -1
}

/** The shown text of [open] until [close] of [raw] with one more look ([kind], for a COLOR the [color]) over all of it. */
private fun wrapped(raw: String, open: Int, close: Int, kind: SpanKind, color: MdColor?, out: Out, depth: Int) {
    val s0 = out.sb.length
    inline(raw, open, close, out, depth + 1)
    if (out.sb.length > s0) out.spans.add(RichSpan(s0, out.sb.length, kind, null, color))
}

/** "~~struck~~" or "++underlined++" at [i]: the opening marks need a character that is no blank behind them, "++" also none of letter, digit or "+" before it (so "C++ und C++" and "i++" stay as written). Returns the position after it, or -1. */
private fun doubled(raw: String, i: Int, to: Int, out: Out, depth: Int): Int {
    val c = raw[i]
    if (!raw.startsWith("$c$c", i) || i + 2 >= to || raw[i + 2].isWhitespace() || raw[i + 2] == c) return -1
    if (i > 0 && (raw[i - 1] == c || (c == '+' && raw[i - 1].isLetterOrDigit()))) return -1
    val e = findClose(raw, i + 2, to, "$c$c")
    if (e <= i + 2) return -1
    wrapped(raw, i + 2, e, if (c == '~') SpanKind.STRIKE else SpanKind.UNDERLINE, null, out, depth)
    return e + 2
}

/** "{rot}text{/rot}" at [i] with a name of the palette (any other name is just text); code spans and escaped marks are skipped on the way to the closing tag. Returns the position after it, or -1. */
private fun colour(raw: String, i: Int, to: Int, out: Out, depth: Int): Int {
    val col = MdColor.values().firstOrNull { raw.startsWith("{${it.tag}}", i) } ?: return -1
    val open = i + col.tag.length + 2; val closing = "{/${col.tag}}"
    var j = open
    while (j < to && !raw.startsWith(closing, j)) {
        if (raw[j] == '\\') j += 2
        else if (raw[j] == '`') { var k = j; while (k < to && raw[k] == '`') k++; val e = codeEnd(raw, j, k - j, to); j = if (e >= 0) e + (k - j) else k }
        else j++
    }
    if (j >= to || raw.substring(open, j).isBlank()) return -1
    wrapped(raw, open, j, SpanKind.COLOR, col, out, depth)
    return j + closing.length
}

/** "[label](address)" at [i]: a web address gives a link, any other address only the label. Returns the position after it, or -1. */
private fun link(raw: String, i: Int, to: Int, out: Out, depth: Int): Int {
    var j = i + 1; var level = 0
    while (j < to) {
        val ch = raw[j]
        if (ch == '\\') { j += 2; continue }
        if (ch == '`') { var k = j; while (k < to && raw[k] == '`') k++; val e = codeEnd(raw, j, k - j, to); j = if (e >= 0) e + (k - j) else k; continue }
        if (ch == '[') level++
        if (ch == ']') { if (level == 0) break; level-- }
        j++
    }
    if (j >= to || j + 1 >= to || raw[j + 1] != '(') return -1
    var e = j + 2; var depthParen = 0
    while (e < to) {
        val ch = raw[e]
        if (ch.isWhitespace()) return -1
        if (ch == '(') depthParen++
        if (ch == ')') { if (depthParen == 0) break; depthParen-- }
        e++
    }
    if (e >= to) return -1
    val url = raw.substring(j + 2, e)
    val s0 = out.sb.length
    inline(raw, i + 1, j, out, depth + 1)
    if (safeLink(url) && out.sb.length > s0) out.spans.add(RichSpan(s0, out.sb.length, SpanKind.LINK, url))
    return e + 1
}

private class Line(val start: Int, val end: Int) // [start, end) without the line break and without a closing carriage return

private val FENCE = Regex("^ {0,3}(`{3,}|~{3,})\\s*([A-Za-z0-9_+#.-]*)\\s*$")
private val HEADING = Regex("^ {0,3}(#{1,6})\\s+(.*?)(\\s+#+)?\\s*$")

/** Three or more of the same mark "-", "*" or "_" with only blanks between (no regular expression: a long line must not overflow its stack). */
private fun isRule(t: String): Boolean {
    val s = t.trim()
    if (s.length < 3 || t.length - t.trimStart().length > 3) return false
    val c = s[0]
    if (c != '-' && c != '*' && c != '_') return false
    var n = 0
    for (ch in s) { if (ch == c) n++ else if (!ch.isWhitespace()) return false }
    return n >= 3
}
private val ITEM = Regex("^(\\s*)([-*+]|\\d{1,9}[.)])\\s+(\\S.*)$")
private val QUOTE = Regex("^ {0,3}>\\s?(.*)$")

/** The line under a table header: columns of dashes, with optional colons, between bars. */
private fun isTableSep(t: String): Boolean {
    if (!t.contains('-') || t.any { it !in "|:- \t" }) return false
    return t.trim().trim('|').split('|').all { c -> val x = c.trim().trim(':'); x.isNotEmpty() && x.all { it == '-' } && c.trim().count { it == ':' } <= 2 }
}

/** 0.9.5: the parsed blocks of the last [PARSED_KEPT] messages. A bubble that scrolls out of the list and back in was parsed again on the main thread each time; now it takes the finished blocks (read only, so they can be shared). */
private const val PARSED_KEPT = 64
private val parsed = object : LinkedHashMap<String, List<Block>>(PARSED_KEPT, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Block>>) = size > PARSED_KEPT
}

/** How much of a message the chat shows (the rest is behind "show all"): the text the bubble hands to the markdown view. ui/ChatScreens.kt (SHOWN_CHARS) says the same number; a test keeps them equal. */
const val SHOWN_CHARS_MD = 3_000

fun shownMarkdown(body: String): String = if (body.length > SHOWN_CHARS_MD) body.take(SHOWN_CHARS_MD) + "…" else body

/** 0.9.5: parses the text of an arriving answer ahead of time (called from the stream's thread, never the UI's), so that the bubble finds the blocks in the cache when it is composed. A failure here is not the user's business: the bubble parses itself then. */
fun warmMarkdown(text: String) { try { parseMarkdownCached(shownMarkdown(text)) } catch (_: Exception) { } }

fun cachedMarkdown(raw: String): List<Block>? = synchronized(parsed) { parsed[raw] }

fun parseMarkdownCached(raw: String): List<Block> =
    cachedMarkdown(raw) ?: parseMarkdown(raw).also { b -> synchronized(parsed) { parsed[raw] = b } }

fun parseMarkdown(raw: String): List<Block> {
    val ls = ArrayList<Line>()
    var p = 0
    while (p <= raw.length) {
        var e = raw.indexOf('\n', p); if (e < 0) e = raw.length
        ls += Line(p, if (e > p && raw[e - 1] == '\r') e - 1 else e)
        p = e + 1
    }
    fun text(i: Int) = raw.substring(ls[i].start, ls[i].end)
    fun trimmed(i: Int): Pair<Int, Int> { var a = ls[i].start; var b = ls[i].end; while (a < b && raw[a].isWhitespace()) a++; while (b > a && raw[b - 1].isWhitespace()) b--; return a to b }
    /** Several stretches of the text as one text, joined by the line breaks that stood between them. */
    fun richLines(parts: List<Pair<Int, Int>>): Rich {
        val o = Out()
        parts.forEachIndexed { k, (a, b) ->
            if (k > 0) o.add('\n', raw.indexOf('\n', parts[k - 1].second))
            inline(raw, a, b, o)
        }
        return o.rich()
    }
    fun cells(i: Int): List<Pair<Int, Int>> {
        var (a, b) = trimmed(i)
        if (a < b && raw[a] == '|') a++
        if (b > a && raw[b - 1] == '|' && (b - 2 < a || raw[b - 2] != '\\')) b--
        val out = ArrayList<Pair<Int, Int>>(); var s = a; var k = a
        while (k <= b) {
            if (k == b || (raw[k] == '|' && (k == a || raw[k - 1] != '\\'))) {
                var x = s; var y = k; while (x < y && raw[x].isWhitespace()) x++; while (y > x && raw[y - 1].isWhitespace()) y--
                out += x to y; s = k + 1
            }
            k++
        }
        return out
    }
    fun isTableStart(i: Int) = text(i).contains('|') && i + 1 < ls.size && isTableSep(text(i + 1)) && (text(i + 1).contains('|') || text(i).contains('|'))
    fun startsBlock(i: Int): Boolean { val t = text(i); return FENCE.matches(t) || HEADING.matches(t) || isRule(t) || ITEM.matches(t) || QUOTE.matches(t) || isTableStart(i) }

    val out = ArrayList<Block>()
    var i = 0
    while (i < ls.size) {
        val t = text(i)
        if (t.isBlank()) { i++; continue }
        val fence = FENCE.find(t)
        if (fence != null) {
            val ch = Regex.escape(fence.groupValues[1][0].toString()); val n = fence.groupValues[1].length
            val closer = Regex("^ {0,3}$ch{$n,}\\s*$")
            var j = i + 1
            while (j < ls.size && !closer.matches(text(j))) j++
            val o = Out()
            if (j > i + 1) for (k in ls[i + 1].start until ls[j - 1].end) if (raw[k] != '\r') o.add(raw[k], k)
            out += CodeBlock(fence.groupValues[2], o.rich())
            i = j + 1; continue
        }
        val h = HEADING.find(t)
        if (h != null) {
            val (a, b) = trimmed(i); var from = a + h.groupValues[1].length; while (from < b && raw[from].isWhitespace()) from++
            out += Heading(h.groupValues[1].length, richLines(listOf(from to (b - h.groupValues[3].length).coerceAtLeast(from)))); i++; continue
        }
        if (isRule(t)) { out += Rule; i++; continue }
        val item = ITEM.find(t)
        if (item != null) {
            val g = item.groups[3]!!; val indent = item.groupValues[1].sumOf { if (it == '\t') 4 else 1 }
            val marker = item.groupValues[2]; val ordered = marker[0].isDigit()
            out += ListItem(ordered, if (ordered) marker.dropLast(1) else "", minOf(indent / 2, 4), richLines(listOf(ls[i].start + g.range.first to trimmed(i).second)))
            i++; continue
        }
        if (QUOTE.matches(t)) {
            val parts = ArrayList<Pair<Int, Int>>(); var j = i
            while (j < ls.size) { val q = QUOTE.find(text(j)) ?: break; parts += ls[j].start + q.groups[1]!!.range.first to trimmed(j).second.coerceAtLeast(ls[j].start + q.groups[1]!!.range.first); j++ }
            out += Quote(richLines(parts)); i = j; continue
        }
        if (isTableStart(i)) {
            val head = cells(i).map { (a, b) -> Out().also { inline(raw, a, b, it) }.rich() }
            val rows = ArrayList<List<Rich>>(); var j = i + 2
            while (j < ls.size && text(j).isNotBlank() && text(j).contains('|')) {
                val c = cells(j)
                rows += List(head.size) { k -> c.getOrNull(k)?.let { (a, b) -> Out().also { o -> inline(raw, a, b, o) }.rich() } ?: Rich("", emptyList(), IntArray(0)) }
                j++
            }
            out += Table(head, rows); i = j; continue
        }
        val para = ArrayList<Pair<Int, Int>>(); para += trimmed(i); var j = i + 1
        while (j < ls.size && text(j).isNotBlank() && !startsBlock(j)) { para += trimmed(j); j++ }
        out += Paragraph(richLines(para)); i = j
    }
    return out
}
