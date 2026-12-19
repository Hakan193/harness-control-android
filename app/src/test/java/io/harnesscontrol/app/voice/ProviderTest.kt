package io.harnesscontrol.app.voice

import io.harnesscontrol.app.keys.MapStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderTest {
    @Test fun httpsIsFineAndPlainHttpOnlyToThisPhone() {
        assertEquals(UrlCheck.OK, checkBaseUrl("https://api.groq.com/openai/v1"))
        assertEquals(UrlCheck.OK, checkBaseUrl("  https://stt.example.org:8443/v1/  "))
        assertEquals(UrlCheck.OK, checkBaseUrl("http://localhost:8000/v1"))
        assertEquals(UrlCheck.OK, checkBaseUrl("http://127.0.0.1:9000"))
        assertEquals(UrlCheck.NOT_HTTPS, checkBaseUrl("http://stt.example.org/v1"))
        assertEquals(UrlCheck.NOT_HTTPS, checkBaseUrl("http://localhost.evil.org/v1"))
        assertEquals(UrlCheck.INVALID, checkBaseUrl("")); assertEquals(UrlCheck.INVALID, checkBaseUrl("api.groq.com")); assertEquals(UrlCheck.INVALID, checkBaseUrl("https://")); assertEquals(UrlCheck.INVALID, checkBaseUrl("ftp://x.org/v1"))
        assertEquals(UrlCheck.INVALID, checkBaseUrl("https://user:pw@x.org/v1"))
    }

    @Test fun thePresetsAreTheKnownServices() {
        val groq = Presets.all.first { it.name == "Groq" }
        assertEquals("https://api.groq.com/openai/v1", groq.baseUrl); assertEquals(ProviderType.OPENAI_COMPAT, groq.type); assertEquals("whisper-large-v3-turbo", groq.dictModel)
        assertEquals("https://api.openai.com/v1", Presets.all.first { it.name == "OpenAI" }.baseUrl)
        val el = Presets.all.first { it.name == "ElevenLabs" }
        assertEquals(ProviderType.ELEVENLABS, el.type); assertEquals("https://api.elevenlabs.io/v1", el.baseUrl)
        assertTrue(Presets.all.all { checkBaseUrl(it.baseUrl) == UrlCheck.OK })
    }

    private fun p(url: String, model: String = "m", type: ProviderType = ProviderType.OPENAI_COMPAT) = Profile("i", "n", type, url, model)

    @Test fun cloudServicesNeedAKeyAnOwnServerDoesNot() {
        assertTrue(needsKey(p("https://api.groq.com/openai/v1"))); assertTrue(needsKey(p("https://api.openai.com/v1"))); assertTrue(needsKey(p("https://api.elevenlabs.io/v1", type = ProviderType.ELEVENLABS)))
        assertFalse(needsKey(p("http://localhost:8000/v1"))); assertFalse(needsKey(p("https://stt.example.org/v1")))
        assertTrue("ElevenLabs always needs one", needsKey(p("https://stt.example.org/v1", type = ProviderType.ELEVENLABS)))
    }

    @Test fun aProfileIsUsableWithAddressModelAndWhereNeededAKey() {
        assertFalse(usable(p("https://api.groq.com/openai/v1"), hasKey = false)); assertTrue(usable(p("https://api.groq.com/openai/v1"), hasKey = true))
        assertTrue(usable(p("http://localhost:8000/v1"), hasKey = false))
        assertFalse(usable(p("https://api.groq.com/openai/v1", model = " "), hasKey = true))
        assertFalse(usable(p("http://stt.example.org/v1"), hasKey = true)); assertFalse(usable(p("nonsense"), hasKey = true))
    }

    @Test fun keyNamesDifferByPurposeAndProfile() {
        assertTrue(keyName(Purpose.DICTATION, "a") != keyName(Purpose.SPEECH, "a")); assertTrue(keyName(Purpose.DICTATION, "a") != keyName(Purpose.DICTATION, "b"))
    }

    private val store = MapStore()
    private val dict = Profiles(store, Purpose.DICTATION)
    private val speech = Profiles(store, Purpose.SPEECH)

    @Test fun profilesAreKeptPerPurposeAndSurviveANewObject() {
        val tricky = Profile("a1", "Mein \"Server\" ä", ProviderType.OPENAI_COMPAT, "https://x.org/v1", "whisper-1")
        dict.save(tricky); speech.save(Profile("b1", "Stimme", ProviderType.ELEVENLABS, "https://api.elevenlabs.io/v1", "eleven_multilingual_v2", "voiceId"))
        assertEquals(listOf(tricky), Profiles(store, Purpose.DICTATION).all())
        assertEquals("voiceId", Profiles(store, Purpose.SPEECH).all().single().voice)
    }

    @Test fun savingAnExistingIdReplacesIt() {
        dict.save(Profile("a", "one", ProviderType.OPENAI_COMPAT, "https://x.org/v1", "m1")); dict.save(Profile("a", "two", ProviderType.OPENAI_COMPAT, "https://x.org/v1", "m2"))
        assertEquals(listOf("two"), dict.all().map { it.name }); assertEquals("m2", dict.all().single().model)
    }

    @Test fun theActiveProfileIsKeptAndRemovingItFallsBackToThePhone() {
        assertNull(dict.active())
        dict.save(Profile("a", "one", ProviderType.OPENAI_COMPAT, "https://x.org/v1", "m")); dict.save(Profile("b", "two", ProviderType.OPENAI_COMPAT, "https://y.org/v1", "m"))
        dict.activeId = "b"; assertEquals("two", Profiles(store, Purpose.DICTATION).active()?.name)
        assertNull("the other purpose is not touched", speech.active())
        dict.remove("a"); assertEquals("b", dict.activeId)
        dict.remove("b"); assertNull(dict.activeId); assertNull(dict.active()); assertTrue(dict.all().isEmpty())
        dict.activeId = "gone"; assertNull("an id without a profile is no profile", dict.active())
        dict.activeId = null; assertNull(dict.activeId)
    }

    @Test fun brokenStoredTextGivesNoProfilesInsteadOfACrash() { store.m.keys.toList().forEach { store.m.remove(it) }; dict.save(Profile("a", "n", ProviderType.OPENAI_COMPAT, "https://x.org/v1", "m")); store.m.keys.forEach { store.m[it] = "{not json" }; assertTrue(Profiles(store, Purpose.DICTATION).all().isEmpty()) }
}
