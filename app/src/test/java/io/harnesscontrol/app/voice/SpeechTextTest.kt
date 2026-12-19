package io.harnesscontrol.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {
    private fun segs(t: String, l: VoiceLang = VoiceLang.DE) = speechSegments(t, l)
    private fun spoken(t: String, l: VoiceLang = VoiceLang.DE) = segs(t, l).map { it.spoken }

    @Test fun sentencesAreSeparateSegmentsWithTheirPlaceInTheText() {
        val t = "Das ist eins. Das ist zwei! Und drei?"
        val s = segs(t)
        assertEquals(listOf("Das ist eins.", "Das ist zwei!", "Und drei?"), s.map { it.spoken })
        assertEquals(listOf("Das ist eins.", "Das ist zwei!", "Und drei?"), s.map { t.substring(it.start, it.end) })
    }

    @Test fun everyLineIsItsOwnSegmentAndEmptyOnesAreSkipped() {
        assertEquals(listOf("Zeile eins", "Zeile zwei"), spoken("Zeile eins\n\n  \nZeile zwei\n"))
    }

    @Test fun aCodeBlockIsReplacedByItsLineCount() {
        val t = "Vorher.\n```kotlin\nval a = 1\nval b = 2\nval c = 3\n```\nNachher."
        val s = segs(t)
        assertEquals(listOf("Vorher.", "Codeblock mit 3 Zeilen", "Nachher."), s.map { it.spoken })
        assertTrue(t.substring(s[1].start, s[1].end).startsWith("```kotlin") && t.substring(s[1].start, s[1].end).endsWith("```"))
        assertEquals(listOf("Code block with 1 line"), spoken("```\nx\n```", VoiceLang.EN)); assertEquals(listOf("Codeblock mit einer Zeile"), spoken("```\nx\n```"))
    }

    @Test fun twelveLinesAreAnnouncedAsTwelve() = assertEquals(listOf("Codeblock mit 12 Zeilen"), spoken("```\n" + (1..12).joinToString("\n") { "l$it" } + "\n```"))

    @Test fun anUnclosedCodeBlockRunsToTheEnd() = assertEquals(listOf("Text.", "Codeblock mit 2 Zeilen"), spoken("Text.\n```\na\nb"))

    @Test fun codeInsideABlockIsNeverRead() { for (s in segs("```\nrm -rf /\npassword=x\n```")) assertTrue(s.spoken, !s.spoken.contains("rm") && !s.spoken.contains("password")) }

    @Test fun longPathsAreSummarisedShortOnesAreRead() {
        assertEquals(listOf("Ich habe Pfad zu Quick.kt geändert."), spoken("Ich habe /home/dev/project/app/src/Quick.kt geändert."))
        assertEquals(listOf("Öffne src/main."), spoken("Öffne src/main.")); assertEquals(listOf("Öffne Pfad zu io."), spoken("Öffne src/main/java/io."))
        assertEquals(listOf("See path to b.txt."), spoken("See ~/work/some/deep/folder/a/b.txt.", VoiceLang.EN))
    }

    @Test fun aLongPathWithFewSlashesIsSummarisedToo() = assertEquals(listOf("Siehe Pfad zu sehr-langer-ordnername-hier."), spoken("Siehe /srv/sehr-langer-ordnername-hier."))

    @Test fun linksAreSummarisedByTheirHost() {
        assertEquals(listOf("Siehe Link zu example.org für mehr."), spoken("Siehe https://example.org/a/b?c=d für mehr."))
        assertEquals(listOf("Go to link to example.org."), spoken("Go to http://example.org.", VoiceLang.EN))
    }

    @Test fun markdownMarksAreNotSpoken() {
        assertEquals(listOf("Titel"), spoken("## Titel")); assertEquals(listOf("Ein wichtiger Punkt"), spoken("- Ein **wichtiger** Punkt"))
        assertEquals(listOf("Nutze den Befehl ls -la hier."), spoken("Nutze den Befehl `ls -la` hier."))
    }

    @Test fun numbersAndAbbreviationsDoNotEndASentence() {
        assertEquals(listOf("Version 3.5 ist da.", "Ja, z.B. heute."), spoken("Version 3.5 ist da. Ja, z.B. heute."))
        assertEquals(listOf("1. Erster Punkt"), spoken("1. Erster Punkt"))
    }

    @Test fun aSegmentIsNeverLongerThanTheSpeechEngineTakes() {
        val long = "abcdefgh ".repeat(2_000)
        val s = segs(long); assertTrue(s.size > 1); for (x in s) assertTrue(x.spoken.length <= 1_000)
        assertEquals(long.trim().split(" ").size, s.sumOf { it.spoken.split(" ").size })
    }

    @Test fun segmentAtFindsTheTappedSentence() {
        val t = "Eins. Zwei. Drei."; val s = segs(t)
        assertEquals(0, segmentAt(s, 0)); assertEquals(0, segmentAt(s, 4)); assertEquals(1, segmentAt(s, t.indexOf("Zwei") + 2)); assertEquals(2, segmentAt(s, t.length - 1))
        assertEquals(1, segmentAt(s, 5)) // the blank between two sentences belongs to the next one
        assertEquals(2, segmentAt(s, 999)); assertEquals(0, segmentAt(s, -5)); assertEquals(-1, segmentAt(emptyList(), 3))
    }

    @Test fun nothingToReadGivesNoSegments() { assertEquals(0, segs("").size); assertEquals(0, segs(" \n ---\n").size) }
}
