package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.Cids
import io.harnesscontrol.app.chat.DeviceId
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.9.5 repeat memory, share flow: every (run, chat, item) has one id that stays the same for every try of that thing, so the service can tell a repeat; a second share of the same
 * thing (a new run) is a new message. The second half reads the source: the places that must pass the id on, keep the device id out of backup and logs, and keep the question
 * "maybe arrived" only for a service that cannot tell a repeat.
 */
class Wiederholung095ShareTest {
    private val targets = listOf("srv|a", "srv|b")
    private val items = listOf("p0", "p1", "t")

    @Test fun theSameThingToTheSameChatInTheSameRunHasTheSameIdOnEveryTry() {
        val d = Delivery(targets, items, runId = "r1")
        assertEquals(d.cid("srv|a", "p0"), d.cid("srv|a", "p0"))
        d.markFailed("srv|a", "network"); d.retry()
        assertEquals(Delivery(targets, items, runId = "r1").cid("srv|a", "p0"), d.cid("srv|a", "p0"))
    }

    @Test fun anotherChatPictureOrTextHasAnotherId() {
        val d = Delivery(targets, items, runId = "r1")
        val all = targets.flatMap { t -> items.map { d.cid(t, it) } }
        assertEquals(6, all.toSet().size)
    }

    @Test fun twoPicturesOfTheSameContentAreTwoMessages() { // the id comes from the place in the share, not from the content
        val d = Delivery(targets, listOf("p0", "p1"), runId = "r1")
        assertNotEquals(d.cid("srv|a", "p0"), d.cid("srv|a", "p1"))
    }

    @Test fun theSameShareSentAgainIsANewMessage() {
        val a = Delivery(targets, items)
        val b = Delivery(targets, items)
        assertNotEquals(a.cid("srv|a", "t"), b.cid("srv|a", "t"))
    }

    @Test fun theIdsFitTheServiceAndHideTheirParts() {
        val d = Delivery(targets, items, runId = "r1")
        for (t in targets) for (i in items) { val c = d.cid(t, i); assertTrue(c, DeviceId.FORMAT.matches(c)); assertFalse(c, "srv" in c || "r1" in c) }
        assertTrue(Cids.run().let { DeviceId.FORMAT.matches(it) })
    }

    // --- the source

    private val root: File = System.getProperty("hc.src")?.let { File(it) }
        ?: generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "src/main/java").exists() }.resolve("src")
    private val main = File(root, "main/java")
    private fun src(name: String) = main.walkTopDown().first { it.name == name }.readLines().filter { l -> l.trimStart().let { !it.startsWith("//") && !it.startsWith("*") && !it.startsWith("/*") } }

    @Test fun theShareFlowPassesItsIdOnToTheTextAndTheFile() {
        val ui = src("ShareFlowUi.kt").joinToString("\n")
        assertTrue("cid(" in ui)
        assertTrue(Regex("""vm\.sendText\(ref, body, \w+\)""").containsMatchIn(ui))
        assertTrue(Regex("""uploadOne\(vm, ref, uri, caption, previewed, \w+\)""").containsMatchIn(ui))
        val t = src("ShareTarget.kt").joinToString("\n")
        assertTrue(Regex("""vm\.uploadFile\(ref, uri, caption, previewed, \w+\)""").containsMatchIn(t))
    }

    @Test fun theViewModelPassesTheIdOnAndOnlyAFailureThatIsNotSafeToRepeatIsAMaybe() {
        val vm = src("AppViewModel.kt").joinToString("\n")
        assertTrue("cid" in vm.substringAfter("suspend fun sendText(").substringBefore("suspend fun sendFile("))
        assertTrue("network_safe" in vm)
        assertTrue("network_safe" in src("ShareTarget.kt").joinToString("\n"))
        assertTrue("safeToRepeat" in src("ShareFlowUi.kt").joinToString("\n"))
    }

    @Test fun theChatPassesAGivenIdAndMakesAFreshOneOtherwise() {
        val sc = src("ServerChat.kt").joinToString("\n")
        assertTrue(Regex("""cid \?: (newId\(\)|Cids\.fresh\(\))""").findAll(sc).count() >= 2)
        assertTrue("dev = ChatHub.device" in sc.replace("\n", " "))
    }

    @Test fun theDeviceIdIsNotInTheBackupNorInAnyLog() {
        for (f in listOf("Backup.kt", "BackupExtras.kt", "BackupVault.kt", "AutoBackup.kt", "BackupData.kt").filter { n -> main.walkTopDown().any { it.name == n } }) {
            val s = src(f).joinToString("\n")
            assertFalse("$f", "DeviceId" in s || "device.id" in s || "hc-device" in s || "ChatHub.device" in s)
        }
        for (f in listOf("Repeat.kt", "Channel.kt", "ChatSend.kt")) assertFalse("$f logs", src(f).any { Regex("""\bLog\.|println\(|Timber|logger""").containsMatchIn(it) })
        val manifest = File(root, "main/AndroidManifest.xml").readText()
        assertTrue("android:allowBackup=\"false\"" in manifest)
        val rules = File(root, "main/res/xml/data_extraction_rules.xml").readText()
        assertTrue(rules.split("<cloud-backup>", "<device-transfer>").drop(1).all { "domain=\"file\"" in it })
    }

    @Test fun theDeviceIdFileLiesNextToTheHistoryNotInsideIt() {
        val hub = src("ChatHub.kt").joinToString("\n")
        assertTrue("DeviceId.load(" in hub)
        assertTrue("parentFile" in hub.substringAfter("DeviceId.load("))
    }
}
