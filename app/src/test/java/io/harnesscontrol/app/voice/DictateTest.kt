package io.harnesscontrol.app.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class DictateTest {
    private fun de(existing: String, spoken: String) = applySpoken(existing, spoken, VoiceLang.DE)
    private fun en(existing: String, spoken: String) = applySpoken(existing, spoken, VoiceLang.EN)

    @Test fun spokenPunctuationBecomesMarksWithoutASpaceBeforeThem() {
        assertEquals("Hallo, das ist ein Test.", de("", "Hallo Komma das ist ein Test Punkt"))
        assertEquals("Wie geht es dir?", de("", "wie geht es dir Fragezeichen"))
        assertEquals("Achtung! Bitte lesen: ja; nein", de("", "Achtung Ausrufezeichen bitte lesen Doppelpunkt ja Semikolon nein"))
    }

    @Test fun aNewLineAndANewParagraphAreBreaks() {
        assertEquals("Erste Zeile.\nZweite Zeile.", de("", "Erste Zeile Punkt neue Zeile zweite Zeile Punkt"))
        assertEquals("Eins.\n\nZwei", de("", "eins Punkt neuer Absatz zwei"))
    }

    @Test fun theFirstWordOfASentenceGetsACapitalLetter() {
        assertEquals("Das ist gut. Und weiter", de("", "das ist gut Punkt und weiter"))
        assertEquals("Fertig? Ja!", de("", "fertig Fragezeichen ja Ausrufezeichen"))
        assertEquals("Hallo.\nWelt", de("", "hallo Punkt neue Zeile welt"))
    }

    @Test fun textAlreadyInTheFieldIsContinuedNotReplaced() {
        assertEquals("Hallo Welt", de("Hallo", "Welt"))
        assertEquals("Hallo Welt", de("Hallo ", "Welt"))
        assertEquals("Hallo.", de("Hallo", "Punkt")); assertEquals("Hallo,", de("Hallo ", "Komma"))
        assertEquals("Hallo. Neuer Satz", de("Hallo.", "neuer Satz".replace("neuer Satz", "neuer Satz")))
        assertEquals("Zeile\nNeu", de("Zeile\n", "neu"))
    }

    @Test fun commandsAreCaseInsensitiveAndEnglishHasItsOwnWords() {
        assertEquals("Hello, world. Next line\nDone?", en("", "hello COMMA world period next line new line done question mark"))
        assertEquals("One. Two!", en("", "one full stop two exclamation mark"))
        assertEquals("A\n\nB", en("", "a new paragraph b"))
    }

    @Test fun theWordsOfTheOtherLanguageStayWords() {
        assertEquals("Er sagte period und comma", de("", "er sagte period und comma"))
        assertEquals("Ein Punkt", en("", "ein Punkt"))
    }

    @Test fun aTwoWordCommandIsOnlyOneWhenBothWordsAreThere() {
        assertEquals("Neue", de("", "neue"))
        assertEquals("Das ist eine neue Idee", de("", "das ist eine neue Idee"))
    }

    @Test fun nothingSaidChangesNothing() { assertEquals("abc", de("abc", "  ")); assertEquals("", de("", "")) }

    @Test fun marksTheRecognizerAlreadySetAreKept() = assertEquals("Hallo, Welt. Und du", de("", "Hallo, Welt. und du"))
}
