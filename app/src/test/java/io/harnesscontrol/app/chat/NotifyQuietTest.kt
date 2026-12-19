package io.harnesscontrol.app.chat

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** mute per session, quiet hours, and what the settings say before the user touches anything. */
class NotifyQuietTest {
    private fun at(h: Int, m: Int) = h * 60 + m

    @Test fun quietHoursOverMidnightIncludeTheStartAndExcludeTheEnd() {
        val from = at(22, 0); val to = at(7, 0)
        assertFalse(NotifyRules.inQuiet(at(21, 59), from, to))
        assertTrue(NotifyRules.inQuiet(at(22, 0), from, to))
        assertTrue(NotifyRules.inQuiet(at(23, 59), from, to))
        assertTrue(NotifyRules.inQuiet(at(0, 0), from, to))
        assertTrue(NotifyRules.inQuiet(at(6, 59), from, to))
        assertFalse(NotifyRules.inQuiet(at(7, 0), from, to))
        assertFalse(NotifyRules.inQuiet(at(12, 0), from, to))
    }

    @Test fun quietHoursWithinOneDay() {
        val from = at(13, 0); val to = at(14, 0)
        assertFalse(NotifyRules.inQuiet(at(12, 59), from, to))
        assertTrue(NotifyRules.inQuiet(at(13, 0), from, to))
        assertTrue(NotifyRules.inQuiet(at(13, 59), from, to))
        assertFalse(NotifyRules.inQuiet(at(14, 0), from, to))
    }

    @Test fun anEmptyWindowIsNeverQuiet() {
        for (m in listOf(0, at(7, 0), at(12, 0), at(23, 59))) assertFalse(NotifyRules.inQuiet(m, at(7, 0), at(7, 0)))
    }

    @Test fun theDefaultWindowIsTenAtNightToSevenInTheMorning() {
        assertEquals(at(22, 0), NotifyRules.QUIET_FROM); assertEquals(at(7, 0), NotifyRules.QUIET_TO)
    }

    @Test fun aMutedSessionIsSilentAlwaysAndAnotherOneOnlyInsideTheQuietHours() {
        val muted = setOf("s1|work")
        assertTrue(NotifyRules.silent(muted, "s1|work", false, at(22, 0), at(7, 0), at(12, 0)))
        assertFalse(NotifyRules.silent(muted, "s1|other", false, at(22, 0), at(7, 0), at(23, 0))) // quiet hours off: the window does not count
        assertTrue(NotifyRules.silent(muted, "s1|other", true, at(22, 0), at(7, 0), at(23, 0)))
        assertFalse(NotifyRules.silent(muted, "s1|other", true, at(22, 0), at(7, 0), at(12, 0)))
    }

    @Test fun toggledAddsOrRemovesAndLeavesTheGivenSetAlone() {
        val a = setOf("x"); val b = NotifyRules.toggled(a, "y")
        assertEquals(setOf("x", "y"), b); assertEquals(setOf("x"), a)
        assertEquals(setOf("x"), NotifyRules.toggled(b, "y"))
    }

    @Test fun theClockTextHasTwoDigitsEach() {
        assertEquals("00:00", NotifyRules.clockText(0)); assertEquals("22:00", NotifyRules.clockText(at(22, 0))); assertEquals("07:05", NotifyRules.clockText(at(7, 5)))
    }

    // --- the settings: what they say before the user touched anything
    private class Fake : SharedPreferences {
        val m = mutableMapOf<String, Any?>()
        override fun getAll() = m.toMap()
        override fun getString(k: String, d: String?) = m[k] as? String ?: d
        @Suppress("UNCHECKED_CAST") override fun getStringSet(k: String, d: MutableSet<String>?) = (m[k] as? Set<String>)?.toMutableSet() ?: d
        override fun getInt(k: String, d: Int) = m[k] as? Int ?: d
        override fun getLong(k: String, d: Long) = m[k] as? Long ?: d
        override fun getFloat(k: String, d: Float) = m[k] as? Float ?: d
        override fun getBoolean(k: String, d: Boolean) = m[k] as? Boolean ?: d
        override fun contains(k: String) = k in m
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            fun put(k: String, v: Any?) = apply { m[k] = v }
            override fun putString(k: String, v: String?) = put(k, v)
            override fun putStringSet(k: String, v: MutableSet<String>?) = put(k, v?.toSet())
            override fun putInt(k: String, v: Int) = put(k, v)
            override fun putLong(k: String, v: Long) = put(k, v)
            override fun putFloat(k: String, v: Float) = put(k, v)
            override fun putBoolean(k: String, v: Boolean) = put(k, v)
            override fun remove(k: String) = apply { m.remove(k) }
            override fun clear() = apply { m.clear() }
            override fun commit() = true
            override fun apply() {}
        }
    }

    @Test fun fromTheFactoryContentOnNoQuietHoursNothingMuted() {
        val s = NotifySettings(Fake())
        assertTrue(s.content); assertFalse(s.quietOn)
        assertEquals(NotifyRules.QUIET_FROM, s.quietFrom); assertEquals(NotifyRules.QUIET_TO, s.quietTo)
        assertFalse(s.isMuted("s1", "work")); assertFalse(s.silentNow("s1", "work", at(23, 0)))
    }

    @Test fun muteSurvivesAndIsPerSessionAndPerServer() {
        val s = NotifySettings(Fake())
        assertTrue(s.toggleMuted("s1", "work"))
        assertTrue(s.isMuted("s1", "work")); assertFalse(s.isMuted("s1", "other")); assertFalse(s.isMuted("s2", "work"))
        assertTrue(s.silentNow("s1", "work", at(12, 0)))
        assertFalse(s.toggleMuted("s1", "work")); assertFalse(s.silentNow("s1", "work", at(12, 0)))
    }

    @Test fun theSwitchesAreKeptAndQuietHoursSilenceEverySession() {
        val s = NotifySettings(Fake())
        s.content = false; s.quietOn = true
        assertFalse(s.content); assertTrue(s.silentNow("s1", "any", at(23, 0))); assertFalse(s.silentNow("s1", "any", at(12, 0)))
        s.quietFrom = at(12, 0); s.quietTo = at(13, 0)
        assertTrue(s.silentNow("s1", "any", at(12, 30))); assertFalse(s.silentNow("s1", "any", at(23, 0)))
    }
}
