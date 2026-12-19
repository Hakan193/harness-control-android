package io.harnesscontrol.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceBasicsTest {
    @Test fun offlineIsOnlyPromisedWhereTheSystemSaysSo() {
        assertEquals(OfflineSupport.UNKNOWABLE_OLD_ANDROID, offlineSupport(30, true)) // before Android 12 there is no way to ask
        assertEquals(OfflineSupport.UNKNOWABLE_OLD_ANDROID, offlineSupport(26, false))
        assertEquals(OfflineSupport.ON_DEVICE, offlineSupport(31, true)); assertEquals(OfflineSupport.ON_DEVICE, offlineSupport(35, true))
        assertEquals(OfflineSupport.NOT_AVAILABLE, offlineSupport(31, false)); assertEquals(OfflineSupport.NOT_AVAILABLE, offlineSupport(35, false))
    }

    @Test fun languagesComeFromTheirTagAndTheDevice() {
        assertEquals(VoiceLang.DE, VoiceLang.ofTag("de-DE")); assertEquals(VoiceLang.EN, VoiceLang.ofTag("en-US")); assertNull(VoiceLang.ofTag("fr-FR")); assertNull(VoiceLang.ofTag(null))
        assertEquals(VoiceLang.DE, VoiceLang.forDevice("de")); assertEquals(VoiceLang.EN, VoiceLang.forDevice("en")); assertEquals(VoiceLang.EN, VoiceLang.forDevice("tr"))
    }

    @Test fun theTagsAreWhatTheSystemTakes() { assertEquals("de", VoiceLang.DE.locale.language); assertEquals("US", VoiceLang.EN.locale.country) }
}
