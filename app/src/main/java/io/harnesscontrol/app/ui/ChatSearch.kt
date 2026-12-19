package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.TextItem
import java.text.Normalizer

/** Feinschliff 6: search in one chat. Case and accents do not matter; every place of the folded text is the same place in the original, so the hit can be marked there. */
class Hit(val itemId: String, val range: IntRange)

private fun fold(c: Char): Char {
    val l = c.lowercaseChar()
    val s = Normalizer.normalize(l.toString(), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
    return if (s.length == 1) s[0] else l
}

fun foldText(s: String): String = String(CharArray(s.length) { fold(s[it]) })

/** The places of [query] (trimmed, as a whole phrase) in [text]; hits do not overlap. */
fun matchRanges(text: String, query: String): List<IntRange> {
    val q = foldText(query.trim()); if (q.isEmpty()) return emptyList()
    val t = foldText(text); val out = ArrayList<IntRange>()
    var at = t.indexOf(q)
    while (at >= 0) { out += at until at + q.length; at = t.indexOf(q, at + q.length) }
    return out
}

/** All hits of the written messages (not pictures and files, not cards), oldest first. */
fun searchHits(items: List<Item>, query: String): List<Hit> =
    items.filterIsInstance<TextItem>().filter { it.attachment == null }.flatMap { m -> matchRanges(m.text, query).map { Hit(m.id, it) } }

/** The hit after a press on the arrow: [older] goes up the chat; the first press (no current hit) lands on the newest; both ends wrap around. -1 without hits. */
fun stepHit(current: Int, count: Int, older: Boolean): Int = when {
    count <= 0 -> -1
    current !in 0 until count -> if (older) count - 1 else 0
    older -> (current - 1 + count) % count
    else -> (current + 1) % count
}

/** The ranges moved by [by] to the left (the quote at the start of a message is not part of the shown text) and cut to [0, len); ranges that fall outside are dropped. */
fun shiftRanges(ranges: List<IntRange>, by: Int, len: Int): List<IntRange> =
    ranges.mapNotNull { r -> val a = (r.first - by).coerceAtLeast(0); val b = minOf(r.last - by, len - 1); if (b >= a) a..b else null }
