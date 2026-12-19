package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.Cids

/*
 * 0.9.5: sharing and forwarding. The rules of the flow as plain functions and classes (no Android classes, so they run in the unit tests):
 * which kind of file is a picture (a picture goes through the preview, always), who can be chosen, which steps come after the choice, and the ledger that keeps
 * track of what went to whom (one failure does not stop the others, a retry sends only what is missing).
 */

/** Which files are pictures. A picture is never sent without the preview ([AppViewModel.uploadFile] refuses it, the choice of "attach file" routes it there). */
object PictureGate {
    private val PICTURES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp", "image/heic", "image/heif", "image/gif", "image/bmp")
    private val ENDINGS = mapOf("jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "heic" to "image/heic", "heif" to "image/heif", "gif" to "image/gif", "bmp" to "image/bmp")

    fun isPicture(mime: String?): Boolean = mime?.substringBefore(';')?.trim()?.lowercase() in PICTURES

    /** The type of a file: what the provider says, unless it says nothing useful ("application/octet-stream"), then by the ending of the name. */
    fun mimeOf(type: String?, name: String?): String? {
        val t = type?.trim()?.takeIf { it.isNotEmpty() && !it.equals("application/octet-stream", ignoreCase = true) }
        return t ?: name?.substringAfterLast('.', "")?.lowercase()?.let { ENDINGS[it] } ?: type
    }
}

/** Who can be chosen as a target of a share. The chats are told apart by their key (the one of the chat list). */
object TargetRules {
    /** Why a chat cannot be chosen: its session has ended (it is shown, with the reason) or it is a guest chat (it is not shown at all). */
    enum class Why { ENDED, GUEST }

    fun whyNot(ended: Boolean, guest: Boolean): Why? = if (guest) Why.GUEST else if (ended) Why.ENDED else null

    /** A tap: chosen becomes not chosen and the other way round; a chat that cannot be chosen stays as it is (one that was chosen and has ended since can still be taken out). The order of the choice is kept. */
    fun toggle(chosen: List<String>, key: String, why: Why?): List<String> = if (key in chosen) chosen - key else if (why != null) chosen else chosen + key

    /** What stays of a choice when chats came or went: only chats that can still be chosen. */
    fun usable(chosen: List<String>, selectable: Set<String>): List<String> = chosen.filter { it in selectable }

    /** The chat the user picked in the share sheet of the system starts as the choice, if it can take it. */
    fun preset(target: String?, selectable: Set<String>): List<String> = if (target != null && target in selectable) listOf(target) else emptyList()

    /** The line over the button of the choice (draft `teilen`): the names of the chosen chats in the order of the choice, separated by a comma; empty when nothing is chosen. */
    fun namesLine(names: List<String>): String = names.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
}

/** The steps of a share and what comes after what. */
object ShareRoute {
    enum class Stage { PICK, PREVIEW, CONFIRM, SEND }

    /** What was shared: how many pictures and other files, and whether there is a text. */
    class Content(val pictures: Int, val others: Int, val text: Boolean) {
        /** Nothing is left to send. */
        val isEmpty: Boolean get() = pictures == 0 && others == 0 && !text
    }

    /** Text goes into the input field of the chat when there is exactly one target, else it is a message of its own to each. */
    fun textIsMessage(targets: Int): Boolean = targets > 1

    /**
     * The steps in order. Pictures ALWAYS have the preview (text per picture, editing) before anything is sent. Other files and a text for several chats are shown
     * and confirmed first. A single text for a single chat goes to the field of that chat and needs no question.
     */
    fun path(c: Content, targets: Int): List<Stage> = buildList {
        add(Stage.PICK)
        if (c.pictures > 0) add(Stage.PREVIEW)
        if (c.others > 0 || (c.text && textIsMessage(targets))) add(Stage.CONFIRM)
        add(Stage.SEND)
    }

    fun next(from: Stage, c: Content, targets: Int): Stage? = path(c, targets).let { p -> p.getOrNull(p.indexOf(from) + 1) }

    /** The step before; null from the first step (the share ends without sending). */
    fun back(from: Stage, c: Content, targets: Int): Stage? = path(c, targets).let { p -> if (p.indexOf(from) <= 0) null else p[p.indexOf(from) - 1] }

    /** The things that go to every target, by a stable name: "p0".. the pictures (in the order of the preview), "f0".. the other files, "t" the text (only when it is a message of its own). */
    fun items(c: Content, targets: Int, pictures: Int = c.pictures): List<String> =
        List(pictures) { "p$it" } + List(c.others) { "f$it" } + (if (c.text && textIsMessage(targets)) listOf("t") else emptyList())
}

/** The place in the share (step and choice), kept together so that going back does not lose the choice. */
class FlowState(content: ShareRoute.Content, preset: List<String>) {
    var content: ShareRoute.Content = content
        private set
    var stage: ShareRoute.Stage = ShareRoute.Stage.PICK
        private set
    var chosen: List<String> = preset
        private set

    fun tap(key: String, why: TargetRules.Why?) { chosen = TargetRules.toggle(chosen, key, why) }

    fun prune(selectable: Set<String>) { chosen = TargetRules.usable(chosen, selectable) }

    /** The next step, or null if there is none or nothing is chosen yet. Moves there. */
    fun advance(): ShareRoute.Stage? {
        if (chosen.isEmpty()) return null
        val n = ShareRoute.next(stage, content, chosen.size) ?: return null
        stage = n
        return n
    }

    /** All pictures were taken out in the preview: they are no longer part of the share (the preview is not a step any more) and the flow stands at the choice. */
    fun dropPictures() {
        content = ShareRoute.Content(0, content.others, content.text)
        if (stage == ShareRoute.Stage.PREVIEW) stage = ShareRoute.Stage.PICK
    }

    /** One step back (the choice stays); false from the first step: the share is left. */
    fun back(): Boolean {
        val b = ShareRoute.back(stage, content, chosen.size) ?: return false
        stage = b
        return true
    }
}

/** What became of one send. [Maybe]: it failed in a way that can leave the thing arrived (the answer was lost, a timeout): the service has no mark by which it would see a repeat, so it is not sent again by itself. */
sealed interface Step {
    data object Ok : Step
    class Failed(val reason: String) : Step
    class Maybe(val reason: String) : Step
}

/** The look into the chat after a "maybe": did one more of the same thing show up since before the send? Only a sure sign counts; no sign is no proof (the event may be on its way). */
object Arrival {
    fun sure(before: Int, after: Int): Boolean = after > before
}

/**
 * What went to whom. Each target gets the same [items], one after the other, target by target. A failure stops that target only (the reason is kept) and the next target goes on;
 * a retry takes up the failed targets and sends only what has not gone yet, so that nothing goes twice. A "maybe" ([Step.Maybe]) stops the target until the user says
 * ([resolveUnsure]) whether it arrived: [retry] never sends such a thing again by itself.
 */
class Delivery(val targets: List<String>, val items: List<String>, private val runId: String = Cids.run()) {
    /** 0.9.5: the id of one thing to one chat: the same on every try of it (the service then tells a repeat), another for another chat or thing, and another in the next run of a share. */
    fun cid(target: String, item: String): String = Cids.forItem(runId, target, item)

    enum class State { WAITING, DONE, FAILED, UNSURE }

    private val done = HashMap<String, MutableSet<String>>()
    private val failed = LinkedHashMap<String, String>()
    private val unsure = LinkedHashMap<String, String>() // target -> the item that may have arrived

    fun pending(target: String): List<String> = items.filter { it !in done[target].orEmpty() }

    fun state(target: String): State = when {
        pending(target).isEmpty() -> State.DONE
        target in unsure -> State.UNSURE
        target in failed -> State.FAILED
        else -> State.WAITING
    }

    fun reason(target: String): String? = failed[target]

    /** The next thing to send: the first target that is neither done nor failed, and its first missing item. */
    fun next(): Pair<String, String>? = targets.firstNotNullOfOrNull { t -> if (t in failed || t in unsure) null else pending(t).firstOrNull()?.let { t to it } }

    fun markDone(target: String, item: String) { done.getOrPut(target) { LinkedHashSet() }.add(item) }

    fun markFailed(target: String, reason: String) { failed[target] = reason }

    /** The thing may have arrived: the target stops, the reason is kept, and the thing stays missing until [resolveUnsure]. */
    fun markUnsure(target: String, item: String, reason: String) { unsure[target] = item; failed[target] = reason }

    fun unsureItem(target: String): String? = unsure[target]

    /** The user (or a look into the chat) says: it arrived (it counts as done) or not (it is missing again and goes with the next retry). */
    fun resolveUnsure(target: String, arrived: Boolean) {
        val item = unsure.remove(target) ?: return
        if (arrived) { markDone(target, item); failed.remove(target) }
    }

    /** Takes the failed targets up again (not the ones that wait for the user's word on a "maybe"); false if there is nothing to send. */
    fun retry(): Boolean { failed.clear(); return next() != null }

    val running: Boolean get() = next() != null
    val allDone: Boolean get() = targets.all { state(it) == State.DONE }
    fun failedTargets(): List<String> = targets.filter { state(it) == State.FAILED }
    fun unsureTargets(): List<String> = targets.filter { state(it) == State.UNSURE }
}

/** Sends everything that is missing, in order. [send] says what became of each; an exception is a failure too (the others go on). [onStep] is called after each one (the screen draws again). */
suspend fun Delivery.run(onStep: () -> Unit = {}, send: suspend (target: String, item: String) -> Step) {
    while (true) {
        val (t, i) = next() ?: return
        when (val r = try { send(t, i) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Step.Failed(e.javaClass.simpleName) }) {
            Step.Ok -> markDone(t, i)
            is Step.Failed -> markFailed(t, r.reason)
            is Step.Maybe -> markUnsure(t, i, r.reason)
        }
        onStep()
    }
}
