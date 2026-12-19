package io.harnesscontrol.app.voice

/** One piece of a message that is read as a unit: [start] until [end] is its place in the text, [spoken] is what the voice says. */
class Segment(val start: Int, val end: Int, val spoken: String)

/** Longest text handed to the voice at once: far below what Android's speech engine takes (TextToSpeech.getMaxSpeechInputLength). */
const val MAX_SPOKEN = 1_000

/**
 * Cuts a message into what is read one after the other. Code blocks are not read but announced by their number of lines, long paths and links are
 * shortened to their last part or their host, markdown marks are dropped. The place of every segment in the original text is kept, so a tap on
 * the text can start the reading at that sentence and the sentence being read can be marked.
 */
fun speechSegments(text: String, lang: VoiceLang): List<Segment> {
    val out = mutableListOf<Segment>()
    val lines = ArrayList<Pair<Int, String>>() // start of the line in the text, the line
    var p = 0
    for (l in text.split("\n")) { lines += p to l; p += l.length + 1 }
    var i = 0
    while (i < lines.size) {
        val (start, line) = lines[i]
        if (line.trimStart().startsWith("```")) {
            var j = i + 1
            while (j < lines.size && !lines[j].second.trimStart().startsWith("```")) j++
            val last = if (j < lines.size) j else lines.lastIndex
            out += Segment(start, lines[last].first + lines[last].second.length, codeText(j - i - 1, lang))
            i = last + 1
            continue
        }
        sentences(line, start, lang, out)
        i++
    }
    return out
}

private fun codeText(n: Int, lang: VoiceLang) = when (lang) {
    VoiceLang.DE -> if (n == 1) "Codeblock mit einer Zeile" else "Codeblock mit $n Zeilen"
    VoiceLang.EN -> if (n == 1) "Code block with 1 line" else "Code block with $n lines"
}

private val ABBREVIATIONS = setOf("z.b", "d.h", "u.a", "z.t", "bzw", "ca", "vs", "e.g", "i.e", "usw", "evtl", "ggf", "nr", "dr", "etc")

private fun sentences(line: String, offset: Int, lang: VoiceLang, out: MutableList<Segment>) {
    var s = 0
    var i = 0
    while (i < line.length) {
        val c = line[i]
        val endsHere = c in ".!?…" && (i + 1 == line.length || line[i + 1].isWhitespace()) && !(c == '.' && notAnEnd(line, i))
        if (endsHere) { add(line, s, i + 1, offset, lang, out); s = i + 1 }
        i++
    }
    add(line, s, line.length, offset, lang, out)
}

/** A dot after a number ("1. Punkt", "3.") or after an abbreviation does not end a sentence. */
private fun notAnEnd(line: String, dot: Int): Boolean {
    var a = dot
    while (a > 0 && !line[a - 1].isWhitespace()) a--
    val word = line.substring(a, dot)
    return word.isNotEmpty() && (word.all { it.isDigit() } || word.lowercase() in ABBREVIATIONS)
}

private fun add(line: String, from: Int, to: Int, offset: Int, lang: VoiceLang, out: MutableList<Segment>) {
    var a = from; var b = to
    while (a < b && line[a].isWhitespace()) a++
    while (b > a && line[b - 1].isWhitespace()) b--
    if (a >= b) return
    val spoken = clean(line.substring(a, b), lang)
    if (spoken.none { it.isLetterOrDigit() }) return
    // a very long run without a sentence end is cut at blanks
    var pos = 0
    while (pos < spoken.length) {
        var cut = minOf(pos + MAX_SPOKEN, spoken.length)
        if (cut < spoken.length) { val sp = spoken.lastIndexOf(' ', cut); if (sp > pos) cut = sp }
        val piece = spoken.substring(pos, cut).trim()
        if (piece.isNotEmpty()) out += Segment(offset + a, offset + b, piece)
        pos = if (cut < spoken.length && spoken[cut] == ' ') cut + 1 else cut
    }
}

private val LEADING_MARK = Regex("^(#{1,6}\\s+|[-*+•]\\s+|>\\s*)")
private val URL = Regex("^https?://([^/\\s?#]+).*$")

private fun clean(s: String, lang: VoiceLang): String {
    val t = s.replace(LEADING_MARK, "").replace("**", "").replace("`", "")
    return t.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ") { shorten(it, lang) }
}

/** One blank-free token: a link becomes "link to host", a long path "path to name"; the punctuation around it stays. */
private fun shorten(token: String, lang: VoiceLang): String {
    val lead = token.takeWhile { it in "(\"'" }
    val rest = token.substring(lead.length)
    val trail = rest.takeLastWhile { it in ".,;:!?)\"'" }
    val core = rest.dropLast(trail.length)
    val replaced = URL.find(core)?.let { (if (lang == VoiceLang.DE) "Link zu " else "link to ") + it.groupValues[1] }
        ?: if ('/' in core && (core.length >= 25 || core.count { it == '/' } >= 3)) {
            val name = core.trimEnd('/').substringAfterLast('/')
            if (name.isEmpty()) core else (if (lang == VoiceLang.DE) "Pfad zu " else "path to ") + name
        } else core
    return lead + replaced + trail
}

/** The segment that holds [offset] (or the next one after it, or the last); -1 for no segments. */
fun segmentAt(segs: List<Segment>, offset: Int): Int {
    if (segs.isEmpty()) return -1
    val i = segs.indexOfFirst { offset < it.end }
    return if (i < 0) segs.lastIndex else i
}
