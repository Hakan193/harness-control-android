package io.harnesscontrol.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ("the voice is very artificial"): the app picks the best voice of the reading language itself instead of leaving it to the engine's first voice. */
class VoicePickTest {
    private fun v(name: String, tag: String, q: Int, net: Boolean = false, installed: Boolean = true) = TtsVoice(name, tag, q, net, installed)
    private val all = listOf(
        v("de-de-x-low-local", "de-DE", 200),
        v("de-de-x-nfh-network", "de-DE", 400, net = true),
        v("de-de-x-deb-local", "de-DE", 300),
        v("de-at-x-network", "de-AT", 500, net = true),
        v("en-us-x-sfg-network", "en-US", 500, net = true),
        v("de-de-x-gone-local", "de-DE", 500, installed = false),
    )

    @Test fun theHighestQualityOfTheLanguageWinsWhenOnline() = assertEquals("de-de-x-nfh-network", pickVoice(all, VoiceLang.DE, true, null)?.name)
    @Test fun theCountryOfTheLanguageComesBeforeQuality() = assertEquals("de-DE", pickVoice(all, VoiceLang.DE, true, null)?.tag) // the Austrian one has 500, the German one 400
    @Test fun offlineOnlyThePhonesOwnVoicesCount() = assertEquals("de-de-x-deb-local", pickVoice(all, VoiceLang.DE, false, null)?.name)
    @Test fun aVoiceThatIsNotDownloadedIsNeverPicked() { assertEquals("de-de-x-deb-local", pickVoice(all, VoiceLang.DE, false, null)?.name); assertEquals(false, candidates(all, VoiceLang.DE, true).any { it.name == "de-de-x-gone-local" }) }
    @Test fun otherLanguagesAreLeftOut() = assertEquals(listOf("en-us-x-sfg-network"), candidates(all, VoiceLang.EN, true).map { it.name })
    @Test fun theUsersChoiceWinsWhileItIsUsable() = assertEquals("de-de-x-low-local", pickVoice(all, VoiceLang.DE, true, "de-de-x-low-local")?.name)
    @Test fun aChosenNetworkVoiceGivesWayToTheBestLocalOneOffline() = assertEquals("de-de-x-deb-local", pickVoice(all, VoiceLang.DE, false, "de-de-x-nfh-network")?.name)
    @Test fun aChosenVoiceThatIsGoneOrOfAnotherLanguageIsIgnored() { assertEquals("de-de-x-nfh-network", pickVoice(all, VoiceLang.DE, true, "no-such-voice")?.name); assertEquals("de-de-x-nfh-network", pickVoice(all, VoiceLang.DE, true, "en-us-x-sfg-network")?.name) }
    @Test fun withoutAMatchingVoiceNothingIsPickedAndTheEngineKeepsItsOwn() { assertNull(pickVoice(all, VoiceLang.EN, false, null)); assertNull(pickVoice(emptyList(), VoiceLang.DE, true, null)) }
    @Test fun equalQualityTakesTheLocalVoiceThenTheName() = assertEquals("b-local", pickVoice(listOf(v("a-net", "de-DE", 400, net = true), v("c-local", "de-DE", 400), v("b-local", "de-DE", 400)), VoiceLang.DE, true, null)?.name)
    @Test fun theQualityNamesAreTheAndroidSteps() { assertEquals(listOf(1, 2, 3, 4, 5), listOf(100, 200, 300, 400, 500).map { qualityStep(it) }); assertEquals(1, qualityStep(0)); assertEquals(5, qualityStep(999)) }
}
