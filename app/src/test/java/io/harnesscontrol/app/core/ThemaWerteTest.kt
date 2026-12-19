package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Die benannten Werte (Schritt 1: gleich den alten Festwerten; Schritt 2: Ruhe, Radien und Deckkraft). */
class ThemaWerteTest {
    @Test fun farben() {
        assertEquals(0xFFD49F37.toInt(), ThemaWerte.GOLD); assertEquals(0xFFEBBE6B.toInt(), ThemaWerte.GOLD_HELL); assertEquals(0xFF8E6924.toInt(), ThemaWerte.GOLD_DUNKEL)
        assertEquals(listOf(0xFF16181C, 0xFFE6E6E6, 0xFF9CC4FF, 0xFF5C8140).map { it.toInt() }, listOf(ThemaWerte.TERMINAL_GRUND, ThemaWerte.TERMINAL_TEXT, ThemaWerte.TERMINAL_LINK, ThemaWerte.OK_GRUEN))
    }

    @Test fun radien() {
        // Meter 2, Mini/Checkbox 7, Taste 8, Zitat 7, Code/Vorschaubild 14, Chip 14, Banner 16, Karte 24, Feld 16, gross 16, Blase 22, Dialog 28, Schwebeknopf 28, Eingabe 26
        assertEquals(listOf(2, 7, 8, 7, 14, 14, 16, 24, 16, 16, 22, 28, 28, 26),
            listOf(ThemaWerte.ECKE_METER, ThemaWerte.ECKE_MINI, ThemaWerte.ECKE_TASTE, ThemaWerte.ECKE_ZITAT, ThemaWerte.ECKE_CODE, ThemaWerte.ECKE_CHIP, ThemaWerte.ECKE_BANNER, ThemaWerte.ECKE_KARTE, ThemaWerte.ECKE_FELD, ThemaWerte.ECKE_GROSS, ThemaWerte.ECKE_BLASE, ThemaWerte.ECKE_SEITE, ThemaWerte.ECKE_SCHWEBEKNOPF, ThemaWerte.ECKE_EINGABE))
    }

    @Test fun deckkraftUndUhr() {
        // Blasen und Karten decken ganz, die Uhr steht im leeren Chat bei 80 %, mit Nachrichten bei 30 %, hinter dem Text liegt ein Schleier von 77 %
        assertEquals(listOf(1f, 0.8f, 0.21f, 0.77f), listOf(ThemaWerte.BLASE_DECKKRAFT, ThemaWerte.UHR_VOLL, ThemaWerte.UHR_RUHIG, ThemaWerte.TEXT_SCHLEIER))
    }

    @Test fun altNamenZeigenAufDieselbenWerte() {
        assertEquals(ThemaWerte.GOLD, ClockModel.GOLD); assertEquals(ThemaWerte.BLASE_DECKKRAFT, ChatBg.BUBBLE_ALPHA)
    }

    @Test fun bewegungswerteDerEntwurfstabelle() {
        // Druecken 0,97 in 120 ms, Seitenwechsel 250 (vorher 400), Checkbox 140/120, Senden 160 und 0,92, Karte 240 und 12 dp, Band 200/300, Punkte 1200, Zustand 180
        assertEquals(listOf(0.97f, 0.92f), listOf(ThemaWerte.DRUECK_SKALA, ThemaWerte.SENDEN_SKALA))
        assertEquals(listOf(120, 250, 140, 120, 160, 240, 12, 200, 300, 1200, 180), listOf(ThemaWerte.DRUECK_MS, ThemaWerte.SEITE_MS, ThemaWerte.CHECK_FUELL_MS, ThemaWerte.CHECK_HAKEN_MS, ThemaWerte.SENDEN_MS, ThemaWerte.KARTE_MS, ThemaWerte.KARTE_VERSATZ_DP, ThemaWerte.BAND_EIN_MS, ThemaWerte.BAND_AUS_MS, ThemaWerte.PUNKTE_MS, ThemaWerte.ZUSTAND_MS))
    }

    @Test fun seitenwechselIstUeberallDerselbeWert() {
        val nav = java.io.File("src/main/java/io/harnesscontrol/app/ui/NavMotion.kt").readText()
        val hold = java.io.File("src/main/java/io/harnesscontrol/app/chat/EventHold.kt").readText()
        assertTrue(nav.contains("const val NAV_MS = ${ThemaWerte.SEITE_MS}"))
        assertTrue(hold.contains("const val PAGE_MS = ${ThemaWerte.SEITE_MS}L"))
    }

    @Test fun punkteLaufenReihumUndStehenOhneBewegung() {
        assertEquals("ohne Bewegung alle gleich", listOf(0.7f, 0.7f, 0.7f), (0..2).map { ThemaWerte.punktDeckkraft(it, -1f) })
        val a = (0..2).map { ThemaWerte.punktDeckkraft(it, 0f) }
        val b = (0..2).map { ThemaWerte.punktDeckkraft(it, 1f / 3f) }
        assertEquals("der erste Punkt ist am hellsten", 0, a.indices.maxByOrNull { a[it] })
        assertEquals("ein Drittel spaeter der zweite", 1, b.indices.maxByOrNull { b[it] })
        assertTrue("jeder Punkt wird nie unsichtbar", (0..30).all { p -> (0..2).all { ThemaWerte.punktDeckkraft(it, p / 30f) >= 0.35f } })
    }
}
