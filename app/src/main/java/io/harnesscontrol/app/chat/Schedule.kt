package io.harnesscontrol.app.chat

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** W9 (0.9.2): when a planned message may go out; the rules of the time choice as pure functions. */
object Schedule {
    /** Earliest time that counts as "later" (shorter and the user may as well send now), and the furthest plan. */
    const val MIN_AHEAD_MS = 30_000L
    const val MAX_AHEAD_MS = 30L * 24 * 3_600_000

    enum class Why { OK, TOO_SOON, TOO_FAR }

    fun check(dueMs: Long, nowMs: Long): Why = when { dueMs < nowMs + MIN_AHEAD_MS -> Why.TOO_SOON; dueMs > nowMs + MAX_AHEAD_MS -> Why.TOO_FAR; else -> Why.OK }

    enum class Preset { IN_30_MIN, IN_1_HOUR, EVENING, MORNING }

    /** The quick choices: in half an hour, in an hour, today 18:00 (only if still more than 30 minutes away), the next 08:00 (tomorrow if it is less than 30 minutes away). */
    fun presets(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): List<Pair<Preset, Long>> {
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        val morning = now.toLocalDate().atTime(8, 0).atZone(zone).let { if (it.toInstant().toEpochMilli() < nowMs + 30 * 60_000) it.plusDays(1) else it }
        val evening = now.toLocalDate().atTime(18, 0).atZone(zone)
        return listOfNotNull(
            Preset.IN_30_MIN to nowMs + 30 * 60_000, Preset.IN_1_HOUR to nowMs + 60 * 60_000,
            (Preset.EVENING to evening.toInstant().toEpochMilli()).takeIf { it.second >= nowMs + 30 * 60_000 },
            Preset.MORNING to morning.toInstant().toEpochMilli(),
        )
    }

    /** The date picker gives midnight UTC of the chosen day, the time picker hour and minute: both in the zone of the phone. */
    fun combine(dateUtcMs: Long, hour: Int, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
        LocalDate.ofEpochDay(Math.floorDiv(dateUtcMs, 86_400_000L)).atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()
}
