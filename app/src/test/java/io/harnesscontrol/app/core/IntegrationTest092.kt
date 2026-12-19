package io.harnesscontrol.app.core

import android.content.SharedPreferences
import io.harnesscontrol.app.keys.PrefsText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.9.2 integration: the page "Funktionen" shows the lists of A, B and C, and the three packages read and write the same value in the same form. */
class IntegrationTest092 {
    /** Like the real file: reading a text as a Boolean (or the other way) throws. */
    private class Strict : SharedPreferences {
        val m = mutableMapOf<String, Any?>()
        override fun getAll() = m.toMap()
        override fun getString(k: String, d: String?) = if (k in m) m[k] as String? else d
        override fun getStringSet(k: String, d: MutableSet<String>?) = d
        override fun getInt(k: String, d: Int) = if (k in m) m[k] as Int else d
        override fun getLong(k: String, d: Long) = if (k in m) m[k] as Long else d
        override fun getFloat(k: String, d: Float) = if (k in m) m[k] as Float else d
        override fun getBoolean(k: String, d: Boolean) = if (k in m) m[k] as Boolean else d
        override fun contains(k: String) = k in m
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            fun put(k: String, v: Any?) = apply { m[k] = v }
            override fun putString(k: String, v: String?) = put(k, v)
            override fun putStringSet(k: String, v: MutableSet<String>?) = put(k, v)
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

    @Test fun thePageShowsTheSwitchesOfAllThreePackages() {
        val keys = Funktionen.alle.map { it.first }
        assertEquals("keys are unique", keys.size, keys.toSet().size)
        assertEquals(FunktionSchalterA.alle.size + FunktionSchalterB.alle.size + FunktionSchalterC.alle.size, keys.size)
        for (l in listOf(FunktionSchalterA.alle, FunktionSchalterB.alle, FunktionSchalterC.alle)) assertTrue(keys.containsAll(l.map { it.first }))
        assertTrue("all on from the factory", Funktionen.alle.all { it.third })
    }

    @Test fun whatThePageSwitchesOffIsOffForPackagesAAndC() {
        for ((key, _, _) in FunktionSchalterA.alle + FunktionSchalterC.alle) {
            val p = Strict()
            Funktionen.setze(PrefsText(p), key, false)
            assertFalse("A $key", FunktionSchalterA.an(p, key))
            assertFalse("C $key", FunktionSchalterC.an(p, key))
        }
    }

    @Test fun whatThePageSwitchesOnIsOn() {
        val p = Strict(); Funktionen.setze(PrefsText(p), FunktionSchalterA.NACHRICHTEN, false); Funktionen.setze(PrefsText(p), FunktionSchalterA.NACHRICHTEN, true)
        assertTrue(FunktionSchalterA.an(p, FunktionSchalterA.NACHRICHTEN))
    }

    @Test fun fromTheFactoryTheSwitchesOfAAreOn() = assertTrue(FunktionSchalterA.alle.all { FunktionSchalterA.an(Strict(), it.first) })
}
