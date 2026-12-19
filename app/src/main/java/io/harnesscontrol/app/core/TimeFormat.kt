package io.harnesscontrol.app.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The one place where the app turns a time or a date into text: 24 hours, "HH:mm", and German dates ("13. Dezember 2026"), whatever language or 12/24-hour setting the phone has.
 * Nothing else in the app may format a time (RulesTest looks for it).
 */
object TimeFormat {
    private val HM = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN)
    private val LONG = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMAN)
    private val WEEKDAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", Locale.GERMAN)
    private val SHORT = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN)

    fun hm(time: LocalTime): String = HM.format(time)
    fun hm(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String = HM.format(Instant.ofEpochMilli(epochMillis).atZone(zone))

    /** [seconds]: the time of a message (seconds since 1970, with fractions). */
    fun hm(seconds: Double, zone: ZoneId = ZoneId.systemDefault()): String = hm((seconds * 1000).toLong(), zone)

    /** "13.12.2026 20:21". */
    fun dateTime(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String = Instant.ofEpochMilli(epochMillis).atZone(zone).let { SHORT.format(it) + " " + HM.format(it) }

    fun dateLong(day: LocalDate): String = LONG.format(day)
    fun weekdayDate(day: LocalDate): String = WEEKDAY.format(day)
    fun dateShort(day: LocalDate): String = SHORT.format(day)
}
