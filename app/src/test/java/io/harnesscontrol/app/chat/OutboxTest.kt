package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OutboxTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun q(id: String, key: String = "k1", wait: Wait = Wait.OFFLINE, text: String = "t-$id") = Queued(id, key, text, wait, 1000L + id.hashCode())

    @Test fun whatIsWaitingSurvivesARestartWithUmlautsAndLineBreaks() {
        val f = File(tmp.root, "outbox.json")
        val text = "Zeile 1 äöü ß 😀\n\"zweite\" \\ Zeile\t" + "x".repeat(81)
        Outbox(f).apply { add(q("a", text = text)); add(q("b", "k2", Wait.BUSY)) }
        val again = Outbox(f)
        assertEquals(listOf("a"), again.of("k1").map { it.id })
        assertEquals(text, again.of("k1").single().text)
        assertEquals(Wait.BUSY, again.of("k2").single().wait)
        assertEquals(2, again.all().size)
    }

    @Test fun removingOneLeavesTheOthersAndAdjacentOrderHolds() {
        val f = File(tmp.root, "o.json")
        val o = Outbox(f); o.add(q("a")); o.add(q("b")); o.add(q("c"))
        o.remove("b")
        assertEquals(listOf("a", "c"), Outbox(f).of("k1").map { it.id })
    }

    @Test fun aDamagedFileIsAnEmptyOutboxNotACrash() {
        val f = File(tmp.root, "bad.json"); f.writeText("{not json")
        assertEquals(0, Outbox(f).all().size)
    }

    @Test fun theSameIdTwiceIsOneEntry() {
        val o = Outbox(File(tmp.root, "d.json")); o.add(q("a")); o.add(q("a"))
        assertEquals(1, o.all().size)
    }

    @Test fun offlineWaitsForTheConnectionAndABusyToolWaitsUntilFree() {
        assertEquals(Wait.OFFLINE, OutboxRule.waitFor(online = false, working = false, selfQueueing = true))
        assertEquals(Wait.OFFLINE, OutboxRule.waitFor(online = false, working = true, selfQueueing = false))
        assertEquals(Wait.BUSY, OutboxRule.waitFor(online = true, working = true, selfQueueing = false))
        assertNull(OutboxRule.waitFor(online = true, working = true, selfQueueing = true)) // Claude with a channel lines the message up itself
        assertNull(OutboxRule.waitFor(online = true, working = false, selfQueueing = false))
    }

    @Test fun theNextOneGoesOnlyWhenItsReasonIsOverAndTheOrderIsKept() {
        val list = listOf(q("a", wait = Wait.OFFLINE), q("b", wait = Wait.BUSY), q("c", wait = Wait.OFFLINE))
        assertNull(OutboxRule.next(list, online = false, working = false))
        assertEquals("a", OutboxRule.next(list, online = true, working = true)!!.id)
        assertEquals("a", OutboxRule.next(list, online = true, working = false)!!.id)
        val busyFirst = listOf(q("b", wait = Wait.BUSY), q("c", wait = Wait.OFFLINE))
        assertNull(OutboxRule.next(busyFirst, online = true, working = true)) // c must not overtake b
        assertEquals("b", OutboxRule.next(busyFirst, online = true, working = false)!!.id)
        assertNull(OutboxRule.next(emptyList(), true, false))
    }
}
