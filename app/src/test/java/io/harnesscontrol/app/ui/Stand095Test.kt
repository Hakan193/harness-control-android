package io.harnesscontrol.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 0.9.5 (drafts `getrennt` and `beendet`): the block of a lost link and of an ended session; what its buttons do stays what it was. Reads the source (as `Verbinden094Test` does), the screen itself needs the device. */
class Stand095Test {
    private fun src(p: String) = File("src/main/java/io/harnesscontrol/app/$p").readText()
    private fun res(p: String) = File("src/main/res/$p").readText()
    private fun str(lang: String, name: String) = Regex("""<string name="$name">(.*?)</string>""").find(res("$lang/strings_095g.xml") + res("$lang/strings.xml") + res("$lang/strings_095r.xml"))?.groupValues?.get(1)

    @Test fun aLostLinkIsABlockWhoseButtonConnectsAtOnceLikeTheBannerDoes() {
        val s = src("ui/ChatScreens.kt")
        val block = s.substringAfter("if (linkLost) {").substringBefore("if (showLinkBanner) Surface(")
        assertTrue(block.contains("StandBlock("))
        assertTrue("the button asks for the attempt now", block.contains("vm.reconnectChats(server)"))
        assertTrue("and notes when it was tapped, to tell honestly how it went", block.contains("tappedAt = System.currentTimeMillis()"))
        assertTrue("running and failed are shown", block.contains("Retry.RUNNING") && block.contains("Retry.FAILED"))
    }

    @Test fun theEndedBlockKeepsItsFunction() {
        val s = src("ui/ChatScreens.kt")
        assertTrue(s.contains("if (online && !guest && ended) StandBlock("))
        val block = s.substringAfter("if (online && !guest && ended) StandBlock(").substringBefore("if (noChannelBannerShown(")
        assertTrue(block.contains("R.string.chat_restart") && block.contains("{ restart() }"))
        assertTrue("restart() is still the end-and-start-again of the session", s.contains("else vm.restartWithChannel(ref) }"))
    }

    @Test fun theButtonTextsSayWhatTheyDo() {
        assertEquals("Erneut verbinden", str("values-de", "link_retry")); assertEquals("Sitzung neu starten", str("values-de", "chat_restart"))
        assertEquals("Connect again", str("values", "link_retry")); assertEquals("Restart session", str("values", "chat_restart"))
        assertTrue("the sentence says that the history stays and the folder is the same", str("values-de", "chat_ended_sub")!!.let { it.contains("selben Ordner") && it.contains("Verlauf") })
        for (n in listOf("link_lost_title", "link_lost_sub", "link_lost_sub_nolast", "link_retry", "link_retrying", "link_retry_failed")) assertTrue("$n in both languages", str("values-de", n) != null && str("values", n) != null)
        assertEquals(setOf("%1\$s", "%2\$s"), Regex("%\\d\\$" + "s").findAll(str("values-de", "link_lost_sub")!!).map { it.value }.toSet())
        assertEquals(setOf("%1\$s", "%2\$s"), Regex("%\\d\\$" + "s").findAll(str("values", "link_lost_sub")!!).map { it.value }.toSet())
    }
}
