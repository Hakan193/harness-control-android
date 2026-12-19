package io.harnesscontrol.app.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

class TimeFormatTest {
    private val saved = Locale.getDefault()
    @After fun restore() = Locale.setDefault(saved)

    private fun epoch(y: Int, mo: Int, d: Int, h: Int, mi: Int) = LocalDate.of(y, mo, d).atTime(h, mi).toEpochSecond(ZoneOffset.UTC).toDouble()

    @Test fun twentyFourHoursWithTwoDigits() {
        assertEquals("00:05", TimeFormat.hm(LocalTime.of(0, 5))); assertEquals("08:21", TimeFormat.hm(LocalTime.of(8, 21))); assertEquals("13:07", TimeFormat.hm(LocalTime.of(13, 7))); assertEquals("23:59", TimeFormat.hm(LocalTime.of(23, 59)))
    }

    @Test fun neverAmOrPmWhateverTheLanguageOfThePhone() {
        for (l in listOf(Locale.US, Locale.UK, Locale.GERMANY, Locale.FRANCE, Locale.JAPAN, Locale.forLanguageTag("ar-EG"), Locale.forLanguageTag("hi-IN"))) {
            Locale.setDefault(l)
            for (h in listOf(0, 1, 11, 12, 13, 20, 23)) {
                val t = TimeFormat.hm(epoch(2026, 12, 13, h, 7), ZoneOffset.UTC)
                assertEquals(String.format(Locale.ROOT, "%02d:07", h), t); assertFalse(t, t.contains("AM", true) || t.contains("PM", true) || t.contains("vorm", true) || t.contains("nachm", true))
            }
        }
    }

    @Test fun theTimeOfAMessageIsShownInTheZoneOfThePhone() {
        val t = epoch(2026, 12, 13, 20, 21); assertEquals("20:21", TimeFormat.hm(t, ZoneOffset.UTC)); assertEquals("21:21", TimeFormat.hm(t, ZoneId.of("Europe/Berlin"))); assertEquals("05:21", TimeFormat.hm(t, ZoneId.of("Asia/Tokyo")))
        assertEquals(TimeFormat.hm(t, ZoneOffset.UTC), TimeFormat.hm((t * 1000).toLong(), ZoneOffset.UTC))
    }

    @Test fun dateAndTimeTogether() { for (l in listOf(Locale.US, Locale.GERMANY)) { Locale.setDefault(l); assertEquals("13.12.2026 20:21", TimeFormat.dateTime(epoch(2026, 12, 13, 20, 21).toLong() * 1000, ZoneOffset.UTC)) } }

    @Test fun datesAreGermanWhateverTheLanguageOfThePhone() {
        val d = LocalDate.of(2026, 12, 13)
        for (l in listOf(Locale.US, Locale.GERMANY, Locale.FRANCE)) {
            Locale.setDefault(l)
            assertEquals("13. Dezember 2026", TimeFormat.dateLong(d)); assertEquals("Sonntag, 13. Dezember 2026", TimeFormat.weekdayDate(d)); assertEquals("13.12.2026", TimeFormat.dateShort(d))
        }
        assertEquals("1. Januar 2027", TimeFormat.dateLong(LocalDate.of(2027, 1, 1))); assertEquals("05.03.2026", TimeFormat.dateShort(LocalDate.of(2026, 3, 5))); assertEquals("1. März 2026", TimeFormat.dateLong(LocalDate.of(2026, 3, 1)))
    }
}
