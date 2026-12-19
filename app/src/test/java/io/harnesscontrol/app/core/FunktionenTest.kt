package io.harnesscontrol.app.core

import io.harnesscontrol.app.keys.TextStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FunktionenTest {
    private class MapStore(val m: MutableMap<String, String> = mutableMapOf()) : TextStore {
        override fun get(name: String) = m[name]
        override fun put(name: String, value: String) { m[name] = value }
        override fun remove(name: String) { m.remove(name) }
    }
    private val liste = listOf<Funktion>(Triple("x_an", "Eins", true), Triple("x_aus", "Zwei", false))

    @Test fun fromTheFactoryTheListSaysWhatIsOn() { val s = MapStore(); assertTrue(Funktionen.an(s, liste, "x_an")); assertFalse(Funktionen.an(s, liste, "x_aus")) }

    @Test fun whatTheUserSetsHolds() {
        val s = MapStore()
        Funktionen.setze(s, "x_an", false); Funktionen.setze(s, "x_aus", true)
        assertFalse(Funktionen.an(s, liste, "x_an")); assertTrue(Funktionen.an(s, liste, "x_aus"))
        Funktionen.setze(s, "x_an", true); assertTrue(Funktionen.an(s, liste, "x_an"))
    }

    @Test fun anUnknownKeyIsOn() = assertTrue(Funktionen.an(MapStore(), liste, "gibt_es_nicht"))

    @Test fun everySwitchOfPackageBIsOnFromTheFactoryHasATitleAndAnOwnKey() {
        val l = FunktionSchalterB.alle
        assertTrue(l.all { it.third }) // all on from the factory
        assertTrue(l.all { it.second.isNotBlank() && it.first.startsWith("b_") })
        assertEquals(l.size, l.map { it.first }.toSet().size)
        assertEquals(l, Funktionen.alle.take(l.size)) // B comes first; A and C follow (IntegrationTest092)
    }
}

class MotionTest {
    @Test fun motionNeedsTheSwitchOnAndTheSystemNotAskingForLess() { assertTrue(motionOn(true, false)); assertFalse(motionOn(false, false)); assertFalse(motionOn(true, true)); assertFalse(motionOn(false, true)) }
    @Test fun onlyAScaleOfZeroReducesMotion() { assertTrue(motionReduced(0f)); assertFalse(motionReduced(0.5f)); assertFalse(motionReduced(1f)) }
}
