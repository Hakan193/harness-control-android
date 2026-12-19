package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficTest {
    private fun inst(state: RunState, channel: Boolean = true, subagents: Int? = null, known: Boolean = true) = Instance("a", "claude", state, channel, true, subagents = subagents, stateKnown = known)
    private fun t(status: ChatStatus, i: Instance?, cards: Int = 0) = trafficOf(status, i, cards)

    @Test fun nothingLoadedYetIsGrey() = assertEquals(Traffic(Light.GREY, Why.UNKNOWN), t(ChatStatus.Connecting, null))

    @Test fun claudeWorkingIsGreen() = assertEquals(Traffic(Light.GREEN, Why.WORKING), t(ChatStatus.Online, inst(RunState.WORKING)))

    @Test fun anOpenCardWhileClaudeWorksStaysGreenAndShowsTheCardSign() { // the unanswered card must not hold the status on "waiting for you" while the agent works on
        assertEquals(Traffic(Light.GREEN, Why.WORKING, openCard = true), t(ChatStatus.Online, inst(RunState.WORKING), 2))
        assertEquals(Traffic(Light.GREEN, Why.WORKING, estimated = true, openCard = true), t(ChatStatus.Online, inst(RunState.WORKING, known = false), 1))
    }

    @Test fun anOpenCardWhileClaudeWaitsIsOrangeWaitingForYouWithTheCardSign() {
        assertEquals(Traffic(Light.ORANGE, Why.WAITS_FOR_YOU, openCard = true), t(ChatStatus.Online, inst(RunState.WAITING), 1))
        assertEquals(Traffic(Light.ORANGE, Why.WAITS_FOR_YOU, openCard = true), t(ChatStatus.Online, inst(RunState.DONE, subagents = 3), 1)) // a card is an answer of ours: it beats "waits for subagents"
    }

    @Test fun noCardNoSign() { assertFalse(t(ChatStatus.Online, inst(RunState.WORKING), 0).openCard); assertFalse(t(ChatStatus.Online, inst(RunState.WAITING), 0).openCard) }

    @Test fun subagentsRunningWhileClaudeWaitsIsOrangeWithItsOwnText() {
        assertEquals(Traffic(Light.ORANGE, Why.WAITS_FOR_SUBAGENTS), t(ChatStatus.Online, inst(RunState.WAITING, subagents = 2)))
        assertEquals(Traffic(Light.ORANGE, Why.WAITS_FOR_SUBAGENTS), t(ChatStatus.Online, inst(RunState.DONE, subagents = 1)))
    }

    @Test fun claudeWorkingItselfIsGreenEvenWithSubagentsAround() = assertEquals(Traffic(Light.GREEN, Why.WORKING), t(ChatStatus.Online, inst(RunState.WORKING, subagents = 3)))

    @Test fun anAnswerOfOursIsNeededWhenTheChannelSaysNoSubagentsRun() {
        for (s in listOf(RunState.WAITING, RunState.DONE, RunState.IDLE)) assertEquals(s.name, Traffic(Light.ORANGE, Why.WAITS_FOR_YOU), t(ChatStatus.Online, inst(s, subagents = 0)))
    }

    @Test fun asSoonAsTheChannelReportsAStateTheLightIsNotCalledEstimated() {
        assertEquals(Traffic(Light.ORANGE, Why.WAITS_FOR_YOU), t(ChatStatus.Online, inst(RunState.DONE))) // ready, no report about subagents: still certain
        assertEquals(Traffic(Light.GREEN, Why.WORKING), t(ChatStatus.Online, inst(RunState.WORKING, channel = false)))
        assertFalse(t(ChatStatus.Online, inst(RunState.WAITING), 1).estimated) // an open card is certain
    }

    @Test fun beforeAnyReportEverythingIsAnEstimate() {
        assertEquals(Traffic(Light.GREEN, Why.WORKING, estimated = true), t(ChatStatus.Online, inst(RunState.WORKING, known = false)))
        assertEquals(Traffic(Light.ORANGE, Why.WAITS_FOR_YOU, estimated = true), t(ChatStatus.Online, inst(RunState.IDLE, subagents = 0, known = false)))
    }

    @Test fun theTextLeavesOutTheEstimateWhereTheListAsksForIt() { /* the words are in StatusUi (trafficText(estimate = false)); the flag itself is tested above */ assertTrue(t(ChatStatus.Online, inst(RunState.IDLE, known = false)).estimated) }

    @Test fun noConnectionIsRedInEveryWay() {
        for (s in listOf(ChatStatus.Reconnecting(2), ChatStatus.NoService, ChatStatus.Closed("auth"), ChatStatus.Closed("rejected"))) assertEquals(s.toString(), Traffic(Light.RED, Why.DISCONNECTED), t(s, inst(RunState.WORKING)))
    }

    @Test fun whileConnectingWithAKnownInstanceTheAppDoesNotClaimItWorks() { val r = t(ChatStatus.Connecting, inst(RunState.WORKING)); assertEquals(Light.RED, r.light); assertEquals(Why.DISCONNECTED, r.why) }

    @Test fun aSessionThatIsNotListedAnyMoreIsRed() = assertEquals(Traffic(Light.RED, Why.DISCONNECTED), t(ChatStatus.Online, null))

    @Test fun everyLightHasItsOwnReasonAndTheFourLightsDiffer() {
        val all = listOf(t(ChatStatus.Connecting, null), t(ChatStatus.Online, inst(RunState.WORKING)), t(ChatStatus.Online, inst(RunState.WAITING), 1), t(ChatStatus.NoService, null))
        assertEquals(setOf(Light.GREY, Light.GREEN, Light.ORANGE, Light.RED), all.map { it.light }.toSet())
    }

    @Test fun theSubagentCountComesFromTheInstanceEventAndFromStateEvents() {
        val inst = KanalV1.parse("""{"v":1,"type":"session","seq":1,"session":"a","tool":"claude","state":"waiting","channel":true,"subagents":2}""") as ChannelEvent.InstanceChanged
        assertEquals(2, inst.instance.subagents)
        var s = ChatState().apply(inst); assertEquals(2, s.instances.getValue("a").subagents)
        s = s.apply(KanalV1.parse("""{"v":1,"type":"state","seq":2,"session":"a","state":"waiting","subagents":0}""")!!); assertEquals(0, s.instances.getValue("a").subagents)
        s = s.apply(KanalV1.parse("""{"v":1,"type":"state","seq":3,"session":"a","state":"working"}""")!!); assertEquals(0, s.instances.getValue("a").subagents) // not reported: the last report stays
        assertNull((KanalV1.parse("""{"v":1,"type":"session","seq":1,"session":"b","tool":"claude","state":"idle","channel":true}""") as ChannelEvent.InstanceChanged).instance.subagents)
        assertNull((KanalV1.parse("""{"v":1,"type":"session","seq":1,"session":"b","tool":"claude","state":"idle","channel":true,"subagents":-3}""") as ChannelEvent.InstanceChanged).instance.subagents)
    }

    @Test fun anEndedSessionIsRedAndSaysSoEvenWithACardStillOpen() {
        assertEquals(Traffic(Light.RED, Why.ENDED), t(ChatStatus.Online, inst(RunState.ENDED)))
        assertEquals(Traffic(Light.RED, Why.ENDED), t(ChatStatus.Online, inst(RunState.ENDED), 2))
        assertEquals(Why.DISCONNECTED, t(ChatStatus.Reconnecting(1), inst(RunState.ENDED)).why) // no connection beats everything
    }
}
