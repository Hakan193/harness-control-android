package io.harnesscontrol.app.md

import io.harnesscontrol.app.voice.VoiceLang
import io.harnesscontrol.app.voice.segmentAt
import io.harnesscontrol.app.voice.speechSegments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class MarkdownTest {
    private fun blocks(s: String) = parseMarkdown(s)
    private fun para(s: String): Rich = (blocks(s).single() as Paragraph).text
    private fun kinds(r: Rich) = r.spans.map { Triple(r.text.substring(it.start, it.end), it.kind, it.url) }

    @Test fun plainTextIsOneParagraph() { assertEquals("Hallo Welt", para("Hallo Welt").text); assertTrue(para("Hallo Welt").spans.isEmpty()) }

    @Test fun boldItalicAndCodeAreLooksNotCharacters() {
        val r = para("a **fett** und *kursiv* und `code` und _auch kursiv_")
        assertEquals("a fett und kursiv und code und auch kursiv", r.text)
        assertEquals(listOf(Triple("fett", SpanKind.BOLD, null), Triple("kursiv", SpanKind.ITALIC, null), Triple("code", SpanKind.CODE, null), Triple("auch kursiv", SpanKind.ITALIC, null)), kinds(r))
    }

    @Test fun lookscanNest() {
        val r = para("**fett *und kursiv* hier**")
        assertEquals("fett und kursiv hier", r.text); assertEquals(setOf("fett und kursiv hier" to SpanKind.BOLD, "und kursiv" to SpanKind.ITALIC), kinds(r).map { it.first to it.second }.toSet())
        assertEquals(listOf(Triple("beides", SpanKind.BOLD, null), Triple("beides", SpanKind.ITALIC, null)), kinds(para("***beides***")).sortedBy { it.second })
    }

    @Test fun marksThatAreNotPairedStayAsTheyAre() {
        assertEquals("2 * 3 * 4", para("2 * 3 * 4").text); assertTrue(para("2 * 3 * 4").spans.isEmpty())
        assertEquals("**offen", para("**offen").text); assertEquals("a*b", para("a*b").text)
        assertEquals("snake_case_name", para("snake_case_name").text); assertTrue(para("snake_case_name").spans.isEmpty())
        assertEquals("**", para("**").text); assertEquals("` offen", para("` offen").text)
    }

    @Test fun moreCasesOfMarksThatOpenNothing() {
        assertEquals("** b**", para("** b**").text); assertTrue(para("** b**").spans.isEmpty())
        assertEquals("a_b_ c", para("a_b_ c").text); assertTrue(para("a_b_ c").spans.isEmpty())
    }

    @Test fun aSingleMarkIsNotClosedByTheMiddleOfALongerRun() {
        val r = para("*a**b** c*"); assertEquals("ab c", r.text)
        assertEquals(setOf(Triple("ab c", SpanKind.ITALIC, null), Triple("b", SpanKind.BOLD, null)), kinds(r).toSet())
    }

    @Test fun aLongerBacktickRunDoesNotCloseAShorterCodeSpan() { val r = para("`a ``` b` c"); assertEquals("a ``` b c", r.text); assertEquals(listOf(Triple("a ``` b", SpanKind.CODE, null)), kinds(r)) }

    @Test fun theClosingMarkIsNeverSearchedInsideCode() { val r = para("**fett `**` rest**"); assertEquals("fett ** rest", r.text); assertEquals(setOf(Triple("fett ** rest", SpanKind.BOLD, null), Triple("**", SpanKind.CODE, null)), kinds(r).toSet()) }

    @Test fun windowsLineEndingsWorkInEveryKindOfBlock() {
        val raw = "# Titel\r\n- a\r\n- b\r\n1. c\r\n> q\r\n```kotlin\r\nx\r\ny\r\n```\r\n| h |\r\n|---|\r\n| v |\r\nText\r\nzwei"
        val b = blocks(raw)
        assertEquals(listOf("Heading", "ListItem", "ListItem", "ListItem", "Quote", "CodeBlock", "Table", "Paragraph"), b.map { it::class.simpleName })
        assertEquals("x\ny", (b[5] as CodeBlock).code.text); assertEquals("Text\nzwei", (b[7] as Paragraph).text.text)
        val p = (b[7] as Paragraph).text; assertEquals('\n', raw[p.src[p.text.indexOf('\n')]])
    }

    @Test fun twoMarksAloneAreNoRuleAndAnEscapedBarStaysInItsCell() {
        assertEquals(listOf("ListItem"), blocks("- -").map { it::class.simpleName })
        val t = blocks("| a \\| b | c |\n|---|---|\n| 1 | 2 |").single() as Table
        assertEquals(listOf("a | b", "c"), t.header.map { it.text })
    }

    @Test fun insideCodeNothingIsInterpreted() {
        val r = para("`a*b*c und **x**` danach")
        assertEquals("a*b*c und **x** danach", r.text); assertEquals(listOf(Triple("a*b*c und **x**", SpanKind.CODE, null)), kinds(r))
        val d = para("a ``b ` c`` d") // double backticks hold a single one
        assertEquals("a b ` c d", d.text); assertEquals(listOf(Triple("b ` c", SpanKind.CODE, null)), kinds(d))
    }

    @Test fun aBackslashTakesAwayTheMeaning() { val r = para("\\*kein\\* und \\`x\\`"); assertEquals("*kein* und `x`", r.text); assertTrue(r.spans.isEmpty()) }

    @Test fun aFencedBlockKeepsItsTextAndLanguage() {
        val b = blocks("Vorher\n```kotlin\nval a = 1\n\n  val b = **2**\n```\nNachher")
        assertEquals(3, b.size); val c = b[1] as CodeBlock
        assertEquals("kotlin", c.lang); assertEquals("val a = 1\n\n  val b = **2**", c.code.text); assertTrue(c.code.spans.isEmpty())
        assertEquals("Nachher", (b[2] as Paragraph).text.text)
    }

    @Test fun anUnclosedFenceRunsToTheEnd() { val c = blocks("```\na\nb").single() as CodeBlock; assertEquals("a\nb", c.code.text); assertEquals("", c.lang) }

    @Test fun aLongerFenceIsNotClosedByAShorterOne() { assertEquals("a\n```\nb", (blocks("````\na\n```\nb\n````").single() as CodeBlock).code.text) }

    @Test fun anEmptyFenceIsAnEmptyBlock() { assertEquals("", (blocks("```\n```").single() as CodeBlock).code.text) }

    @Test fun headingsNeedTheBlankAfterTheHashes() {
        val b = blocks("# Eins\n## Zwei ##\n###### Sechs\n#kein\n####### sieben")
        assertEquals(listOf(1 to "Eins", 2 to "Zwei", 6 to "Sechs"), b.filterIsInstance<Heading>().map { it.level to it.text.text })
        assertEquals("#kein\n####### sieben", (b.last() as Paragraph).text.text)
    }

    @Test fun listsKeepKindNumberAndDepth() {
        val l = blocks("- a\n- **b**\n  - c\n* d\n1. x\n2) y").map { it as ListItem }
        assertEquals(listOf("a", "b", "c", "d", "x", "y"), l.map { it.text.text }); assertEquals(listOf(0, 0, 1, 0, 0, 0), l.map { it.depth })
        assertEquals(listOf(false, false, false, false, true, true), l.map { it.ordered }); assertEquals(listOf("1", "2"), l.filter { it.ordered }.map { it.number })
        assertEquals(SpanKind.BOLD, l[1].text.spans.single().kind)
    }

    @Test fun aStarInTheMiddleIsNoListAndATextLineEndsAParagraphBeforeAList() {
        assertEquals(1, blocks("2 * 3 = 6").size)
        val b = blocks("Text:\n- eins\n- zwei"); assertEquals(listOf("Paragraph", "ListItem", "ListItem"), b.map { it::class.simpleName })
    }

    @Test fun quotesAreMergedLines() { assertEquals("eins\nzwei", (blocks("> eins\n> zwei").single() as Quote).text.text) }

    @Test fun ruleLines() { assertEquals(listOf("Paragraph", "Rule", "Paragraph"), blocks("a\n\n---\n\nb").map { it::class.simpleName }); assertEquals(listOf("Rule"), blocks("***").map { it::class.simpleName }) }

    @Test fun aSimpleTable() {
        val t = blocks("| Name | **Wert** |\n|------|:-----:|\n| a | 1 |\n| `b` | 2 |\nDanach").first() as Table
        assertEquals(listOf("Name", "Wert"), t.header.map { it.text }); assertEquals(listOf(listOf("a", "1"), listOf("b", "2")), t.rows.map { r -> r.map { it.text } })
        assertEquals(SpanKind.BOLD, t.header[1].spans.single().kind); assertEquals(SpanKind.CODE, t.rows[1][0].spans.single().kind)
        assertEquals("Danach", (blocks("| a |\n|---|\n| 1 |\nDanach").last() as Paragraph).text.text)
    }

    @Test fun shortRowsArePaddedAndPipesWithoutASeparatorAreText() {
        val t = blocks("a | b | c\n--|--|--\n1 | 2").single() as Table
        assertEquals(listOf("1", "2", ""), t.rows.single().map { it.text })
        assertTrue(blocks("a | b\nc | d").single() is Paragraph)
    }

    @Test fun webLinksAreLinksAndTheirLabelIsShown() {
        val r = para("Siehe [die Seite](https://example.org/a?b=c) und [Wiki](http://x.org/a_(b)).")
        assertEquals("Siehe die Seite und Wiki.", r.text)
        assertEquals(listOf(Triple("die Seite", SpanKind.LINK, "https://example.org/a?b=c"), Triple("Wiki", SpanKind.LINK, "http://x.org/a_(b)")), kinds(r))
    }

    @Test fun aLinkLabelCanCarryLooks() { assertEquals(setOf(SpanKind.LINK, SpanKind.BOLD), para("[**dick**](https://e.org)").spans.map { it.kind }.toSet()) }

    @Test fun otherSchemesAreNeverLinks() {
        for (u in listOf("javascript:alert(1)", "intent://x#Intent;end", "file:///etc/passwd", "content://a/b", "hcshare://join?d=1", "tel:123")) {
            val r = para("[klick]($u) hier"); assertEquals(u, "klick hier", r.text); assertTrue(u, r.spans.none { it.kind == SpanKind.LINK })
        }
        assertTrue(safeLink("https://a.org")); assertTrue(safeLink("http://a.org/x")); assertFalse(safeLink("HTTPS-not://a")); assertFalse(safeLink("ftp://a")); assertFalse(safeLink("https://"))
        assertFalse(safeLink("https://a b")); assertFalse(safeLink(" https://a.org")); assertFalse(safeLink("https://a.org\n"))
    }

    @Test fun aBareAddressIsALinkWithoutTheSentenceEnd() {
        val r = para("Geh zu https://example.org/pfad, oder zu http://a.org.")
        assertEquals(listOf("https://example.org/pfad", "http://a.org"), r.spans.filter { it.kind == SpanKind.LINK }.map { it.url })
        assertEquals("Geh zu https://example.org/pfad, oder zu http://a.org.", r.text)
    }

    @Test fun anAddressInsideCodeIsNoLink() { assertTrue(para("`https://example.org`").spans.none { it.kind == SpanKind.LINK }) }

    @Test fun everyShownCharacterKnowsItsPlaceInTheWrittenText() {
        val raw = "# Titel *x*\nText mit **fett**, `code` und [Link](https://e.org/a) und \\* Stern\n- punkt `c`\n> zitat _kursiv_\n\n| a | b |\n|---|---|\n| **1** | [x](https://y.org) |\n```kotlin\nval z = \"q\"\n```\nEnde https://e.org/x."
        val all = blocks(raw).flatMap { b ->
            when (b) { is Paragraph -> listOf(b.text); is Heading -> listOf(b.text); is CodeBlock -> listOf(b.code); is ListItem -> listOf(b.text); is Quote -> listOf(b.text); is Table -> b.header + b.rows.flatten(); Rule -> emptyList() }
        }
        assertTrue(all.size > 8)
        for (r in all) { assertEquals(r.text.length, r.src.size); for (i in r.text.indices) assertEquals("char $i of <${r.text}>", r.text[i], raw[r.src[i]]) }
    }

    @Test fun theOrderOfPlacesNeverGoesBack() {
        val raw = "**a** `b` [c](https://d.org) *e*\nf"
        val r = para(raw); for (i in 1 until r.src.size) assertTrue(r.src[i] > r.src[i - 1])
    }

    @Test fun aTapOnShownTextFindsTheSentenceThatIsReadAloud() {
        val raw = "Das ist **wichtig**. Zweiter Satz mit `code`. Dritter Satz."
        val r = para(raw); val segs = speechSegments(raw, VoiceLang.DE)
        val second = r.text.indexOf("Zweiter") + 2; val third = r.text.indexOf("Dritter") + 2
        assertEquals(1, segmentAt(segs, r.src[second])); assertEquals(2, segmentAt(segs, r.src[third])); assertEquals(0, segmentAt(segs, r.src[r.text.indexOf("wichtig")]))
    }

    @Test fun theCodeBlockOfAMessageIsMarkedAsOneSegment() {
        val raw = "Vorher.\n```kotlin\nval a = 1\nval b = 2\n```\nNachher."
        val c = blocks(raw)[1] as CodeBlock; val segs = speechSegments(raw, VoiceLang.DE)
        assertEquals(1, segmentAt(segs, c.code.src[3])); assertEquals("Codeblock mit 2 Zeilen", segs[1].spoken)
    }

    @Test fun emptyAndBlankTextGiveNoBlocks() { assertTrue(blocks("").isEmpty()); assertTrue(blocks(" \n\n  \n").isEmpty()) }

    @Test fun windowsLineEndingsAreTheSame() { assertEquals(listOf("a", "b"), blocks("a\r\n\r\nb\r\n").map { (it as Paragraph).text.text }) }

    @Test fun hostileInputIsQuickAndKeepsItsPromise() {
        val bad = listOf("*".repeat(6_000), "[".repeat(3_000), "[a](".repeat(1_000), "`".repeat(3_001), "**".repeat(2_000) + "x", "_*".repeat(2_000), "(".repeat(5_000), "> ".repeat(1_000), "|".repeat(4_000), "- ".repeat(2_000) + "x", "https://".repeat(800), "a\n".repeat(5_000), "***a**b*".repeat(300), "~~".repeat(3_000), "++".repeat(3_000), "{rot}".repeat(1_500), "{rot}{/rot}".repeat(1_000), "{rot}**a ~~b ++c ".repeat(500))
        val t0 = System.nanoTime()
        for (s in bad) check(s)
        val rnd = Random(7); val pieces = listOf("*", "**", "_", "`", "```", "[", "]", "(", ")", "\n", "# ", "- ", "> ", "|", "---", "\\", "a", " ", "https://x.org", "1. ", "~~", "++", "{rot}", "{/rot}", "{gold}", "{")
        repeat(400) { check(buildString { repeat(1 + rnd.nextInt(60)) { append(pieces[rnd.nextInt(pieces.size)]) } }) }
        assertTrue("took too long", (System.nanoTime() - t0) / 1_000_000 < 8_000)
    }

    private fun check(raw: String) {
        for (b in parseMarkdown(raw)) {
            val rs = when (b) { is Paragraph -> listOf(b.text); is Heading -> listOf(b.text); is CodeBlock -> listOf(b.code); is ListItem -> listOf(b.text); is Quote -> listOf(b.text); is Table -> b.header + b.rows.flatten(); Rule -> emptyList() }
            for (r in rs) {
                assertEquals(r.text.length, r.src.size)
                for (i in r.text.indices) assertTrue(r.src[i] in raw.indices)
                for (s in r.spans) { assertTrue(s.start in 0..s.end && s.end <= r.text.length); if (s.kind == SpanKind.LINK) assertTrue(safeLink(s.url!!)) }
            }
        }
    }

    private fun colors(r: Rich) = r.spans.filter { it.kind == SpanKind.COLOR }.map { r.text.substring(it.start, it.end) to it.color }
    private fun spanTexts(r: Rich, k: SpanKind) = r.spans.filter { it.kind == k }.map { r.text.substring(it.start, it.end) }

    @Test fun strikethroughIsALook() {
        val r = para("a ~~weg~~ b"); assertEquals("a weg b", r.text); assertEquals(listOf("weg"), spanTexts(r, SpanKind.STRIKE))
        assertEquals("~weg~", para("~weg~").text); assertEquals("a ~~~ b ~~~", para("a ~~~ b ~~~").text)
    }

    @Test fun underlineIsPlusPlusAndNotC() {
        val r = para("a ++unter++ b"); assertEquals("a unter b", r.text); assertEquals(listOf("unter"), spanTexts(r, SpanKind.UNDERLINE))
        for (t in listOf("C++ und C++", "i++ und j++", "x ++ y ++ z", "a++b++c")) { assertEquals(t, para(t).text); assertTrue(t, para(t).spans.isEmpty()) }
    }

    @Test fun underlineAndStrikeStayTextInsideCode() {
        val r = para("`++a++` und `~~b~~`"); assertEquals("++a++ und ~~b~~", r.text); assertEquals(listOf(SpanKind.CODE, SpanKind.CODE), r.spans.map { it.kind })
        val c = blocks("```\n++a++ {rot}b{/rot}\n```").single() as CodeBlock; assertEquals("++a++ {rot}b{/rot}", c.code.text); assertTrue(c.code.spans.isEmpty())
    }

    @Test fun everyPaletteColourIsAColour() {
        val r = para("{rot}r{/rot} {gruen}g{/gruen} {gelb}y{/gelb} {blau}b{/blau} {gold}o{/gold}")
        assertEquals("r g y b o", r.text); assertEquals(listOf("r" to MdColor.ROT, "g" to MdColor.GRUEN, "y" to MdColor.GELB, "b" to MdColor.BLAU, "o" to MdColor.GOLD), colors(r))
    }

    @Test fun theColourNamesAreTheWrittenOnes() { assertEquals(listOf("rot", "gruen", "gelb", "blau", "gold"), MdColor.values().map { it.tag }) }

    @Test fun aNameOutsideThePaletteStaysText() {
        for (t in listOf("{lila}x{/lila}", "{#ff0000}x{/#ff0000}", "{ROT}x{/ROT}", "{rt}x{/rt}", "{rot}x{/gruen}", "{rot} {/rot}x{rot}")) {
            val r = para(t); assertTrue(t, colors(r).isEmpty())
        }
        assertEquals("{lila}x{/lila}", para("{lila}x{/lila}").text)
    }

    @Test fun looksNestInEachOtherAndInBlocks() {
        val a = para("**{rot}fett rot{/rot}**"); assertEquals("fett rot", a.text); assertEquals(listOf("fett rot"), spanTexts(a, SpanKind.BOLD)); assertEquals(listOf("fett rot" to MdColor.ROT), colors(a))
        val b = para("{blau}a **b** ~~c~~ ++d++ *e*{/blau}"); assertEquals("a b c d e", b.text); assertEquals(listOf("a b c d e" to MdColor.BLAU), colors(b))
        assertEquals(listOf("b"), spanTexts(b, SpanKind.BOLD)); assertEquals(listOf("c"), spanTexts(b, SpanKind.STRIKE)); assertEquals(listOf("d"), spanTexts(b, SpanKind.UNDERLINE))
        val item = blocks("- {gruen}ok{/gruen} ++Punkt++").single() as ListItem; assertEquals(listOf("ok" to MdColor.GRUEN), colors(item.text)); assertEquals(listOf("Punkt"), spanTexts(item.text, SpanKind.UNDERLINE))
        val t = blocks("| a | b |\n|---|---|\n| {rot}x{/rot} | ~~y~~ |").single() as Table
        assertEquals(listOf("x" to MdColor.ROT), colors(t.rows[0][0])); assertEquals(listOf("y"), spanTexts(t.rows[0][1], SpanKind.STRIKE))
        assertEquals(listOf("t" to MdColor.GOLD), colors((blocks("# {gold}t{/gold}").single() as Heading).text))
    }

    @Test fun marksThatAreNotClosedStayTextAndNeverCrash() {
        for (t in listOf("++offen", "{rot}offen", "~~", "~~offen", "++", "{rot}", "{/rot}", "{", "{rot", "{rot}{/rot}", "++ ++", "{rot}a{/ro")) {
            val r = para(t); assertEquals(t, r.text); assertTrue(t, r.spans.isEmpty())
        }
        val half = "{rot}a **b ++c ~~d"; for (n in 0..half.length) check(half.substring(0, n))
    }

    @Test fun aQuoteCarriesTheLooksToo() {
        val q = blocks("> {rot}achtung{/rot} **fett**").single() as Quote; assertEquals("achtung fett", q.text.text); assertEquals(listOf("achtung" to MdColor.ROT), colors(q.text)); assertEquals(listOf("fett"), spanTexts(q.text, SpanKind.BOLD))
        assertEquals(listOf("Quote", "Paragraph"), blocks("> zitat\n\nText").map { it::class.simpleName })
    }

    @Test fun linksAreRecognisedFromTheirPartsNotFromGuessing() { assertNull(para("[a](b)").spans.firstOrNull()?.url) }
}
