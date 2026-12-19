package io.harnesscontrol.app.ui

import io.harnesscontrol.app.ui.ShareRoute.Stage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.9.5 Teilen und Weiterleiten: the choice of several chats, the steps (a picture always has the preview), the ledger of what went to whom. */
class Teilen095Test {
    // ---- which file is a picture
    @Test fun aPictureIsToldByItsTypeOrByItsEndingWhenTheProviderSaysNothingUseful() {
        assertTrue(PictureGate.isPicture("image/jpeg")); assertTrue(PictureGate.isPicture("IMAGE/PNG")); assertTrue(PictureGate.isPicture("image/heic; charset=x"))
        assertFalse(PictureGate.isPicture("application/pdf")); assertFalse(PictureGate.isPicture("video/mp4")); assertFalse(PictureGate.isPicture("image/svg+xml")); assertFalse(PictureGate.isPicture(null))
        assertEquals("image/jpeg", PictureGate.mimeOf("application/octet-stream", "IMG_1.JPG")) // a provider that says "octet-stream" must not let a picture slip past the preview
        assertEquals("image/png", PictureGate.mimeOf(null, "a.png"))
        assertEquals("application/pdf", PictureGate.mimeOf("application/pdf", "a.jpg"))
        assertTrue(PictureGate.isPicture(PictureGate.mimeOf("", "x.webp")))
    }

    // ---- the choice of chats
    @Test fun theLineOverTheButtonNamesTheChosenChatsInTheOrderOfTheChoice() {
        assertEquals("Example one, Example two", TargetRules.namesLine(listOf("Example one", "Example two")))
        assertEquals("Nothing chosen: no line", "", TargetRules.namesLine(emptyList()))
        assertEquals("a name that is empty is not a gap", "A, C", TargetRules.namesLine(listOf("A", " ", "C")))
    }

    @Test fun severalChatsCanBeChosenAndTheOrderOfTheChoiceIsKept() {
        var c = emptyList<String>()
        c = TargetRules.toggle(c, "b", null); c = TargetRules.toggle(c, "a", null); c = TargetRules.toggle(c, "c", null)
        assertEquals(listOf("b", "a", "c"), c)
        c = TargetRules.toggle(c, "a", null) // a second tap takes it out
        assertEquals(listOf("b", "c"), c)
    }

    @Test fun anEndedChatCannotBeChosenButOneThatEndedAfterTheChoiceCanBeTakenOut() {
        assertEquals(TargetRules.Why.ENDED, TargetRules.whyNot(ended = true, guest = false))
        assertEquals(TargetRules.Why.GUEST, TargetRules.whyNot(ended = true, guest = true))
        assertNull(TargetRules.whyNot(ended = false, guest = false))
        assertEquals(listOf("a"), TargetRules.toggle(listOf("a"), "x", TargetRules.Why.ENDED)) // not taken
        assertEquals(emptyList<String>(), TargetRules.toggle(listOf("x"), "x", TargetRules.Why.ENDED)) // taken out
        assertEquals(listOf("a"), TargetRules.usable(listOf("a", "gone"), setOf("a", "b")))
    }

    @Test fun theChatOfTheShareSheetStartsAsTheChoiceOnlyIfItCanTakeIt() {
        assertEquals(listOf("a"), TargetRules.preset("a", setOf("a", "b")))
        assertEquals(emptyList<String>(), TargetRules.preset("ended", setOf("a", "b")))
        assertEquals(emptyList<String>(), TargetRules.preset(null, setOf("a")))
    }

    // ---- the steps
    @Test fun noMixOfContentAndTargetsLetsAPictureGoPastThePreview() {
        for (pictures in 1..3) for (others in 0..2) for (text in listOf(false, true)) for (targets in 1..4) {
            val p = ShareRoute.path(ShareRoute.Content(pictures, others, text), targets)
            assertTrue("pictures=$pictures others=$others text=$text targets=$targets: $p", p.indexOf(Stage.PREVIEW) in 1 until p.indexOf(Stage.SEND))
            assertEquals(Stage.SEND, p.last())
        }
    }

    @Test fun otherFilesAndATextForSeveralChatsAreConfirmedButASingleTextForOneChatIsNot() {
        fun p(pictures: Int, others: Int, text: Boolean, targets: Int) = ShareRoute.path(ShareRoute.Content(pictures, others, text), targets)
        assertEquals(listOf(Stage.PICK, Stage.CONFIRM, Stage.SEND), p(0, 1, false, 1)) // a file: no editing, but seen
        assertEquals(listOf(Stage.PICK, Stage.CONFIRM, Stage.SEND), p(0, 0, true, 2)) // text for two: shown first
        assertEquals(listOf(Stage.PICK, Stage.SEND), p(0, 0, true, 1)) // text for one: into its field
        assertEquals(listOf(Stage.PICK, Stage.PREVIEW, Stage.CONFIRM, Stage.SEND), p(2, 1, false, 1)) // mixed
        assertEquals(listOf(Stage.PICK, Stage.PREVIEW, Stage.SEND), p(2, 0, true, 1))
    }

    @Test fun whatGoesToEveryTargetIsThePicturesInOrderTheFilesAndTheTextOnlyWhenItIsAMessage() {
        val c = ShareRoute.Content(2, 1, true)
        assertEquals(listOf("p0", "p1", "f0", "t"), ShareRoute.items(c, 2))
        assertEquals(listOf("p0", "p1", "f0"), ShareRoute.items(c, 1)) // one chat: the text is in its field
        assertEquals(listOf("p0", "f0", "t"), ShareRoute.items(c, 3, pictures = 1)) // one picture was taken out in the preview
    }

    @Test fun backFromThePreviewGoesToTheChoiceAndKeepsItBackFromTheChoiceLeavesWithoutSending() {
        val s = FlowState(ShareRoute.Content(1, 0, false), listOf("a"))
        s.tap("b", null)
        assertEquals(Stage.PREVIEW, s.advance())
        assertTrue(s.back()); assertEquals(Stage.PICK, s.stage); assertEquals(listOf("a", "b"), s.chosen)
        assertEquals(Stage.PREVIEW, s.advance()); assertEquals(listOf("a", "b"), s.chosen)
        s.back()
        assertFalse(s.back()) // from the choice: leave
        assertEquals(Stage.PICK, s.stage)
    }

    @Test fun withNothingChosenThereIsNoNextStep() {
        val s = FlowState(ShareRoute.Content(1, 0, false), emptyList())
        assertNull(s.advance()); assertEquals(Stage.PICK, s.stage)
        s.tap("a", null); s.tap("a", null)
        assertNull(s.advance())
    }

    @Test fun theNumberOfTargetsDecidesWhetherATextNeedsTheQuestionEvenAfterTheChoiceChanged() {
        val s = FlowState(ShareRoute.Content(0, 0, true), listOf("a"))
        s.tap("b", null)
        assertEquals(Stage.CONFIRM, s.advance()) // two chats: the text is shown and confirmed
        s.back(); s.tap("b", null) // one again
        assertEquals(Stage.SEND, s.advance())
    }

    // ---- what went to whom
    private class Fake(val failFirst: Set<Pair<String, String>> = emptySet(), val maybeFirst: Set<Pair<String, String>> = emptySet()) {
        val log = ArrayList<Pair<String, String>>()
        private val triedOnce = HashSet<Pair<String, String>>()
        val send: suspend (String, String) -> Step = { t, i ->
            val p = t to i
            when {
                p in failFirst && triedOnce.add(p) -> Step.Failed("network")
                p in maybeFirst && triedOnce.add(p) -> { log += p; Step.Maybe("timeout") } // it went out, the answer did not come
                else -> { log += p; Step.Ok }
            }
        }
    }

    @Test fun aFailureAtOneTargetDoesNotStopTheOthersAndTheReasonIsKept() = runBlocking {
        val d = Delivery(listOf("a", "b", "c"), listOf("p0", "p1"))
        val f = Fake(failFirst = setOf("b" to "p0"))
        d.run(send = f.send)
        assertEquals(Delivery.State.DONE, d.state("a")); assertEquals(Delivery.State.FAILED, d.state("b")); assertEquals(Delivery.State.DONE, d.state("c"))
        assertEquals("network", d.reason("b")); assertEquals(listOf("b"), d.failedTargets()); assertFalse(d.allDone)
        assertEquals(4, f.log.size) // a: 2, c: 2, nothing for b
    }

    @Test fun aRetrySendsOnlyWhatIsMissingSoNothingGoesTwice() = runBlocking {
        val d = Delivery(listOf("a", "b"), listOf("p0", "p1", "f0"))
        val f = Fake(failFirst = setOf("b" to "p1")) // b gets p0, then p1 fails
        d.run(send = f.send)
        assertEquals(listOf("p1", "f0"), d.pending("b"))
        assertTrue(d.retry())
        d.run(send = f.send)
        assertTrue(d.allDone)
        assertEquals("every thing exactly once per target", f.log.size, f.log.toSet().size)
        assertEquals(6, f.log.size)
        assertFalse(d.retry()) // nothing left
    }

    @Test fun aTextForSeveralChatsGoesOnceToEach() = runBlocking {
        val items = ShareRoute.items(ShareRoute.Content(0, 0, true), 3)
        val d = Delivery(listOf("a", "b", "c"), items)
        val f = Fake(); d.run(send = f.send)
        assertEquals(listOf("a" to "t", "b" to "t", "c" to "t"), f.log)
        assertTrue(d.allDone)
    }

    @Test fun anExceptionOfOneSendIsAReasonAndTheNextTargetStillGoes() = runBlocking {
        val d = Delivery(listOf("a", "b"), listOf("p0"))
        d.run { t, _ -> if (t == "a") error("boom") else Step.Ok }
        assertEquals(Delivery.State.FAILED, d.state("a")); assertEquals("IllegalStateException", d.reason("a")); assertEquals(Delivery.State.DONE, d.state("b"))
    }

    @Test fun theTargetsAreServedOneAfterTheOtherInTheOrderOfTheChoice() = runBlocking {
        val d = Delivery(listOf("b", "a"), listOf("p0", "p1"))
        val f = Fake(); d.run(send = f.send)
        assertEquals(listOf("b" to "p0", "b" to "p1", "a" to "p0", "a" to "p1"), f.log)
    }

    // ---- a timeout must not send twice
    @Test fun aSendThatMayHaveArrivedStopsThatTargetAndIsNotSentAgainByARetry() = runBlocking {
        val d = Delivery(listOf("a", "b"), listOf("p0", "p1"))
        val f = Fake(maybeFirst = setOf("a" to "p0"))
        d.run(send = f.send)
        assertEquals(Delivery.State.UNSURE, d.state("a")); assertEquals(Delivery.State.DONE, d.state("b")); assertEquals(listOf("a"), d.unsureTargets())
        assertEquals("p0", d.unsureItem("a"))
        assertFalse("a retry does not decide for the user", d.retry())
        d.run(send = f.send)
        assertEquals(listOf("a" to "p0", "b" to "p0", "b" to "p1"), f.log) // p0 went to a once and is not sent again
    }

    @Test fun whenTheUserSaysItArrivedItCountsAsDoneAndOnlyTheRestGoes() = runBlocking {
        val d = Delivery(listOf("a"), listOf("p0", "p1"))
        val f = Fake(maybeFirst = setOf("a" to "p0")); d.run(send = f.send)
        d.resolveUnsure("a", arrived = true)
        assertEquals(listOf("p1"), d.pending("a")); assertTrue(d.retry())
        d.run(send = f.send)
        assertEquals(listOf("a" to "p0", "a" to "p1"), f.log); assertTrue(d.allDone)
    }

    @Test fun whenTheUserSaysItDidNotArriveItGoesOnceMore() = runBlocking {
        val d = Delivery(listOf("a"), listOf("p0"))
        val f = Fake(maybeFirst = setOf("a" to "p0")); d.run(send = f.send)
        d.resolveUnsure("a", arrived = false)
        assertTrue(d.retry()); d.run(send = f.send)
        assertEquals(listOf("a" to "p0", "a" to "p0"), f.log) // the user chose the second send
        assertTrue(d.allDone)
    }

    @Test fun onlyAnIncreaseOfTheSameThingInTheChatIsASureSignOfArrival() {
        assertTrue(Arrival.sure(before = 2, after = 3)); assertFalse(Arrival.sure(2, 2)); assertFalse(Arrival.sure(2, 1))
    }

    // ---- taken out is taken out
    @Test fun whenAllPicturesAreTakenOutThePreviewIsNoStepAnyMoreAndNothingLeftMeansTheEnd() {
        val s = FlowState(ShareRoute.Content(2, 0, false), listOf("a"))
        assertEquals(Stage.PREVIEW, s.advance())
        s.dropPictures()
        assertEquals(Stage.PICK, s.stage); assertTrue(s.content.isEmpty); assertEquals(listOf("a"), s.chosen)
        val t = FlowState(ShareRoute.Content(2, 1, true), listOf("a")); t.advance(); t.dropPictures()
        assertFalse(t.content.isEmpty); assertEquals(0, t.content.pictures)
        assertFalse(ShareRoute.path(t.content, 1).contains(Stage.PREVIEW)) // the pictures do not come back at the next "Next"
        assertEquals(Stage.CONFIRM, t.advance())
    }
}
