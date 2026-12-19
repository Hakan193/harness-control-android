package io.harnesscontrol.app.chat

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 0.9.5, the outbox and the repeat memory of the service: a message that waits for the connection gets its id when it is lined up, and sends with that id on every try (after the
 * reconnect, after a restart of the app, after a lost answer), so the service can tell a repeat and nothing arrives twice. Entries of an older app have no id yet: they stay readable and
 * get one, kept from then on.
 */
class Postausgang095Test {
    @get:Rule val tmp = TemporaryFolder()

    private fun q(id: String, text: String = "t-$id", cid: String? = null) = Queued(id, "k1", text, Wait.OFFLINE, 1000L, cid = cid)

    @Test fun aMessageGetsItsIdWhenItIsLinedUpAndTheIdIsAValidOneForTheService() {
        val o = Outbox(File(tmp.root, "o.json")); o.add(q("a"))
        val cid = o.of("k1").single().cid
        assertNotNull(cid); assertTrue("id $cid", DeviceId.FORMAT.matches(cid!!))
    }

    @Test fun theIdSurvivesARestartOfTheApp() {
        val f = File(tmp.root, "o.json"); Outbox(f).add(q("a"))
        val first = Outbox(f).of("k1").single().cid
        assertEquals(first, Outbox(f).of("k1").single().cid)
        assertEquals("every round of the runner reads the same entry", first, Outbox(f).also { it.of("k1") }.of("k1").single().cid)
    }

    @Test fun anIdGivenByTheCallerIsKeptAndTwoMessagesOfTheSameTextGetTwoIds() {
        val f = File(tmp.root, "o.json"); val o = Outbox(f)
        o.add(q("a", "same", cid = "given-1")); o.add(q("b", "same")); o.add(q("c", "same"))
        val ids = o.of("k1").map { it.cid }
        assertEquals("given-1", ids[0]); assertNotEquals(ids[1], ids[2]); assertNotEquals(ids[0], ids[1])
        assertEquals(ids, Outbox(f).of("k1").map { it.cid })
    }

    @Test fun entriesOfAnOlderAppWithoutAnIdStayReadableAndGetOneThatStays() {
        val f = File(tmp.root, "o.json")
        f.writeText(JSONArray().put(JSONObject().put("id", "old1").put("key", "k1").put("text", "älter 😀").put("wait", "OFFLINE").put("at", 5)).put(JSONObject().put("id", "old2").put("key", "k2").put("text", "x").put("wait", "SCHEDULED").put("at", 6).put("due", 99)).toString())
        val a = Outbox(f)
        assertEquals(listOf("old1"), a.of("k1").map { it.id }); assertEquals("älter 😀", a.of("k1").single().text); assertEquals(99L, a.of("k2").single().due)
        val ids = a.all().map { it.cid }
        assertTrue(ids.all { it != null && DeviceId.FORMAT.matches(it) }); assertNotEquals(ids[0], ids[1])
        assertEquals("kept from then on (a restart before the first send must not make another one)", ids, Outbox(f).all().map { it.cid })
    }

    @Test fun aDamagedOrMissingFileStillMeansNothingWaits() {
        File(tmp.root, "x.json").writeText("{kaputt"); assertEquals(0, Outbox(File(tmp.root, "x.json")).all().size); assertEquals(0, Outbox(File(tmp.root, "none.json")).all().size)
    }

    @Test fun theRunnerSendsWithTheIdOfTheEntryAndTheShareHandsItsIdOn() {
        val root = File("src/main/java/io/harnesscontrol/app")
        val runner = File(root, "chat/OutboxRunner.kt").readText()
        assertTrue("the runner sends with the stored id", runner.contains("chat.sendText(session, next.text, next.cid)"))
        assertTrue("the id is made when lining up", runner.contains("fun add(ctx: Context, key: String, text: String, wait: Wait, due: Long = 0L, cid: String? = null)"))
        val share = File(root, "ui/ShareFlowUi.kt").readText()
        assertEquals("both ways of the share into the outbox hand its id on", 2, Regex("""OutboxRunner\.add\(appCtx, key, body, [\w.]+, cid = cid\)""").findAll(share).count())
    }
}
