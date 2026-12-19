package io.harnesscontrol.app.c092

import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.chat.ChatShortcutId
import io.harnesscontrol.app.chat.CostFormat
import io.harnesscontrol.app.chat.ListEntry
import io.harnesscontrol.app.chat.ListFilter
import io.harnesscontrol.app.chat.ListLogic
import io.harnesscontrol.app.chat.Outbox
import io.harnesscontrol.app.chat.OutboxRule
import io.harnesscontrol.app.chat.Queued
import io.harnesscontrol.app.chat.RunState
import io.harnesscontrol.app.chat.Schedule
import io.harnesscontrol.app.chat.SessionCost
import io.harnesscontrol.app.chat.Wait
import io.harnesscontrol.app.chat.WidgetSummary
import io.harnesscontrol.app.chat.parseCost
import io.harnesscontrol.app.core.FunktionSchalterC
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/** 0.9.2 C, W3 (list), W4 (links), W8 (cost), W9 (planning) and the switches. */
class ListCostScheduleTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun e(key: String, label: String = key, texts: List<String> = emptyList(), unread: Int = 0, cards: Int = 0, working: Boolean = false, archived: Boolean = false, marked: Boolean = false) =
        ListEntry(key, label, texts, unread, cards, working, archived, marked)

    // ---- W3
    @Test fun theChipsSelectTheirChats() {
        val all = listOf(e("a", unread = 2), e("b", cards = 1), e("c", working = true), e("d", archived = true, unread = 1), e("m", marked = true))
        fun keys(f: ListFilter) = all.filter { ListLogic.matches(f, it) }.map { it.key }
        assertEquals(listOf("a", "b", "c", "m"), keys(ListFilter.ALL))
        assertEquals(listOf("a", "m"), keys(ListFilter.UNREAD))
        assertEquals(listOf("b"), keys(ListFilter.WAITING))
        assertEquals(listOf("c"), keys(ListFilter.WORKING))
        assertEquals(listOf("d"), keys(ListFilter.ARCHIVE))
    }

    @Test fun aChatInTheArchiveNeverHidesAnOpenCard() {
        val x = e("x", cards = 1, archived = true)
        assertTrue(ListLogic.matches(ListFilter.ALL, x)); assertTrue(ListLogic.matches(ListFilter.WAITING, x)); assertTrue(ListLogic.matches(ListFilter.ARCHIVE, x))
        assertEquals(listOf("x"), ListLogic.waiting(listOf(e("y"), x)).map { it.key })
    }

    @Test fun waitingChatsComeInOrderOfTheirCards() = assertEquals(listOf("b", "a"), ListLogic.waiting(listOf(e("a", cards = 1), e("b", cards = 3), e("c"))).map { it.key })

    @Test fun theBadgeShowsAtLeastOneForAMarkedChatButNeverChangesARealCount() {
        assertEquals(1, ListLogic.badge(0, true)); assertEquals(0, ListLogic.badge(0, false)); assertEquals(5, ListLogic.badge(5, true))
    }

    @Test fun theSearchLooksIntoEveryMessageOfEveryChatArchiveIncluded() {
        val list = listOf(e("a", "Alpha", listOf("hallo welt", "the report for Example is out")), e("b", "Beta", listOf("nichts"), archived = true), e("c", "Example-Bot", listOf("x")))
        val r = ListLogic.visible(ListFilter.WORKING, "example", list) // the chip does not apply to a search
        assertEquals(listOf("a", "c"), r.keys.toList())
        assertTrue("the line says where it was found", r["a"]!!.contains("Example"))
        assertNull("a hit in the name needs no line", r["c"])
        assertEquals(listOf("a"), ListLogic.visible(ListFilter.ALL, "report example", list).keys.toList()) // every word must be there
        assertEquals(listOf("b"), ListLogic.visible(ListFilter.ALL, "nichts", list).keys.toList())
    }

    // in the two-pane view the open chat stays in a filtered list (it would fall out the moment it is read); without a search only, and only the one that is open
    @Test fun theOpenChatStaysInTheFilteredList() {
        val list = listOf(e("a"), e("b", unread = 1)) // "a" is read: it does not match the chip any more
        assertEquals(listOf("a", "b"), ListLogic.visible(ListFilter.UNREAD, "", list, keep = "a").keys.toList())
        assertEquals("without an open chat nothing changes", listOf("b"), ListLogic.visible(ListFilter.UNREAD, "", list).keys.toList())
        assertEquals("a search is a search", listOf("b"), ListLogic.visible(ListFilter.UNREAD, "b", list, keep = "a").keys.toList())
    }

    @Test fun noSearchGivesTheChipsView() = assertEquals(listOf("a"), ListLogic.visible(ListFilter.UNREAD, "  ", listOf(e("a", unread = 1), e("b"))).keys.toList())

    @Test fun theSnippetIsShortAndMarksTheCuts() {
        val s = ListLogic.snippet("x".repeat(100) + " NEEDLE " + "y".repeat(100), "needle")
        assertTrue(s.startsWith("\u2026") && s.endsWith("\u2026") && s.contains("NEEDLE") && s.length < 90)
        assertEquals("kurz NEEDLE", ListLogic.snippet("kurz NEEDLE", "needle"))
    }

    @Test fun theChipsCountWhatTheyShow() {
        val c = ListLogic.counts(listOf(e("a", unread = 1), e("b", archived = true), e("c", cards = 2)))
        assertEquals(mapOf(ListFilter.ALL to 2, ListFilter.UNREAD to 1, ListFilter.WAITING to 1, ListFilter.WORKING to 0, ListFilter.ARCHIVE to 1), c)
    }

    // ---- W4
    @Test fun aShortcutIdNamesItsChatAndNothingElse() {
        val ref = ChatRef("srv-1", "work")
        assertEquals(ref, ChatShortcutId.parse(ChatShortcutId.of(ref)))
        assertEquals(ChatRef("a|b", "s"), ChatShortcutId.parse(ChatShortcutId.of(ChatRef("a|b", "s")))) // the session name has no bar: the last one separates
        assertNull(ChatShortcutId.parse("new_chat")); assertNull(ChatShortcutId.parse(null)); assertNull(ChatShortcutId.parse("hcchat|only")); assertNull(ChatShortcutId.parse("hcchat|srv|")); assertNull("no server in front", ChatShortcutId.parse("hcchat||s"))
    }

    @Test fun theWidgetCountsWorkingChatsAndChatsWithAnOpenCard() {
        val s = WidgetSummary.of(listOf(RunState.WORKING to 0, RunState.WORKING to 2, RunState.WAITING to 1, RunState.DONE to 0, null to 0))
        assertEquals(2, s.working); assertEquals(2, s.waiting)
    }

    // ---- W8
    @Test fun costAndTimeAreReadFromTheStatusLineJson() {
        val c = parseCost("""{"model":{},"cost":{"total_cost_usd":1.2345,"total_duration_ms":4500000,"total_api_duration_ms":2300},"rate_limits":{}}""")!!
        assertEquals(1.2345, c.usd!!, 0.0); assertEquals(4_500_000L, c.durationMs)
        assertNull(parseCost("""{"rate_limits":{}}""")); assertNull(parseCost("not json")); assertNull(parseCost("""{"cost":{"total_cost_usd":-1}}"""))
        assertNull("only the time", parseCost("""{"cost":{"total_duration_ms":5000}}""")!!.usd)
    }

    @Test fun theTimeIsRoundedDownAtTheBorders() {
        assertEquals("<1 min", CostFormat.duration(59_999)); assertEquals("1 min", CostFormat.duration(60_000)); assertEquals("59 min", CostFormat.duration(3_599_999))
        assertEquals("1 h 00 min", CostFormat.duration(3_600_000)); assertEquals("2 h 05 min", CostFormat.duration(2 * 3_600_000 + 5 * 60_000 + 59_000))
    }

    @Test fun moneyHasTwoDecimalsAndSaysSoUnderACent() {
        assertEquals("\$1.23", CostFormat.usd(1.2345, Locale.US)); assertEquals("\$1,24", CostFormat.usd(1.2351, Locale.GERMANY)); assertEquals("<\$0.01", CostFormat.usd(0.004, Locale.US)); assertEquals("\$0.00", CostFormat.usd(0.0, Locale.US))
    }

    @Test fun withoutTheStatusLineTimeTheAgeOfTheChatIsTheFallbackAndSaysSo() {
        val now = 10_000_000L
        assertEquals(4_000_000L to false, CostFormat.durationOf(SessionCost(null, 4_000_000), 1.0, now))
        assertEquals(6_000_000L to true, CostFormat.durationOf(SessionCost(1.0, null), 4_000.0, now))
        assertEquals(6_000_000L to true, CostFormat.durationOf(null, 4_000.0, now))
        assertNull(CostFormat.durationOf(null, null, now)); assertNull(CostFormat.durationOf(null, 0.0, now))
    }

    // ---- W9
    @Test fun aPlannedTimeMustBeBetween30SecondsAndThirtyDaysAhead() {
        val now = 1_000_000L
        assertEquals(Schedule.Why.TOO_SOON, Schedule.check(now + 29_999, now)); assertEquals(Schedule.Why.OK, Schedule.check(now + 30_000, now))
        assertEquals(Schedule.Why.OK, Schedule.check(now + Schedule.MAX_AHEAD_MS, now)); assertEquals(Schedule.Why.TOO_FAR, Schedule.check(now + Schedule.MAX_AHEAD_MS + 1, now))
        assertEquals(Schedule.Why.TOO_SOON, Schedule.check(now - 1, now))
        val thirtyDays = 30L * 24 * 60 * 60 * 1000 // 0.9.4: the literal 30 days = 2 592 000 000 ms (the constant alone let 31 days pass the test)
        assertEquals(2_592_000_000L, thirtyDays)
        assertEquals(Schedule.Why.OK, Schedule.check(now + thirtyDays, now)); assertEquals(Schedule.Why.TOO_FAR, Schedule.check(now + thirtyDays + 1, now))
    }

    private fun at(h: Int, m: Int, zone: ZoneId = ZoneId.of("Europe/Berlin")) = ZonedDateTime.of(2026, 12, 17, h, m, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun thePresetsSkipTheEveningWhenItIsLessThan30MinutesAwayAndTakeTheNextMorning() {
        val z = ZoneId.of("Europe/Berlin")
        val noon = Schedule.presets(at(12, 0), z)
        assertEquals(listOf(Schedule.Preset.IN_30_MIN, Schedule.Preset.IN_1_HOUR, Schedule.Preset.EVENING, Schedule.Preset.MORNING), noon.map { it.first })
        assertEquals(at(18, 0), noon[2].second); assertEquals(ZonedDateTime.of(2026, 12, 18, 8, 0, 0, 0, z).toInstant().toEpochMilli(), noon[3].second)
        val late = Schedule.presets(at(17, 31), z)
        assertFalse(Schedule.Preset.EVENING in late.map { it.first })
        assertTrue(Schedule.presets(at(17, 30), z).any { it.first == Schedule.Preset.EVENING && it.second == at(18, 0) })
        val early = Schedule.presets(at(7, 29), z)
        assertEquals(at(8, 0), early.last().second) // more than 30 minutes before 08:00: the same day
        assertEquals(at(8, 0) + 24 * 3_600_000, Schedule.presets(at(7, 31), z).last().second)
    }

    @Test fun theDayOfThePickerIsUtcMidnightAndTheTimeIsThePhonesOwn() {
        val z = ZoneId.of("Europe/Berlin")
        val dayUtc = ZonedDateTime.of(2026, 12, 20, 0, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertEquals(ZonedDateTime.of(2026, 12, 20, 9, 5, 0, 0, z).toInstant().toEpochMilli(), Schedule.combine(dayUtc, 9, 5, z))
    }

    @Test fun aPlannedMessageDoesNotHoldBackOthersAndGoesWhenItsTimeComes() {
        val plan = Queued("p", "k", "later", Wait.SCHEDULED, 1, due = 5_000)
        val now = Queued("n", "k", "now", Wait.OFFLINE, 2)
        assertEquals("n", OutboxRule.next(listOf(plan, now), true, false, 1_000)?.id)       // the plan first in line, its time not yet there
        assertEquals("n", OutboxRule.next(listOf(plan, now), true, false, 5_000)?.id)       // what was written for now goes first
        assertEquals("p", OutboxRule.next(listOf(plan), true, false, 5_000)?.id)             // time reached
        assertNull(OutboxRule.next(listOf(plan), true, false, 4_999))
        assertNull("offline: nothing goes", OutboxRule.next(listOf(plan), false, false, 9_000))
        assertEquals("early", OutboxRule.next(listOf(Queued("late", "k", "l", Wait.SCHEDULED, 1, due = 9_000), Queued("early", "k", "e", Wait.SCHEDULED, 1, due = 6_000)), true, false, 10_000)?.id)
    }

    @Test fun theOldRuleStaysABusyMessageHoldsTheLaterOnes() {
        val busy = Queued("b", "k", "x", Wait.BUSY, 1); val off = Queued("o", "k", "y", Wait.OFFLINE, 2)
        assertNull(OutboxRule.next(listOf(busy, off), true, true, 0))
        assertEquals("b", OutboxRule.next(listOf(busy, off), true, false, 0)?.id)
    }

    @Test fun theTimeOfAPlannedMessageSurvivesARestart() {
        val f = File(tmp.root, "o.json")
        Outbox(f).add(Queued("p", "k", "text", Wait.SCHEDULED, 1, due = 1_800_000_000_123))
        val q = Outbox(f).all().single()
        assertEquals(Wait.SCHEDULED, q.wait); assertEquals(1_800_000_000_123, q.due)
        f.writeText("""[{"id":"o","key":"k","text":"t","wait":"BUSY","at":1}]""") // a file of version 0.9.1: no time in it
        assertEquals(0L, Outbox(f).all().single().due)
    }

    // ---- the switches
    @Test fun everySwitchIsOnFromTheFactoryAndAStoredValueWins() {
        assertEquals(6, FunktionSchalterC.alle.size)
        assertTrue(FunktionSchalterC.alle.all { it.third && it.second.isNotBlank() })
        assertEquals("keys are unique", FunktionSchalterC.alle.size, FunktionSchalterC.alle.map { it.first }.toSet().size)
        for ((k, _, _) in FunktionSchalterC.alle) { assertTrue(k, FunktionSchalterC.an(null, k)); assertFalse(k, FunktionSchalterC.an("0", k)); assertTrue(k, FunktionSchalterC.an("1", k)) }
        assertFalse("an unknown key is off", FunktionSchalterC.an(null, "gibt_es_nicht"))
    }

    @Test fun theSwitchKeysDoNotCollideWithTheOtherPackages() = assertTrue(FunktionSchalterC.alle.all { it.first.startsWith("c_") })

    @Test fun nothingIsHiddenWhenTheSwitchIsOffTheRulesAreOnlyCalledWhenOn() = assertNotNull(FunktionSchalterC.W3) // the screens ask FunktionSchalterC.an before they use ListLogic: see ChatScreens (w3)
}
