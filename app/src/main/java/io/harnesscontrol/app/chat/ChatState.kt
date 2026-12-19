package io.harnesscontrol.app.chat

enum class Way { UP, DOWN }

/** A file that went to or came from the instance's folder on the server. */
/** [fileId]: the id of a file of the channel service (then [remotePath] is empty); [mime]: its type. Without an id it is a file in the instance's folder (old way). */
class Attachment(val name: String, val remotePath: String, val size: Long, val way: Way, val fileId: String? = null, val mime: String? = null, /** the text sent together with the file, one message. */ val caption: String = "") {
    val isImage get() = mime?.startsWith("image/") == true
}

sealed interface Item {
    val id: String
    val ts: Double
}

/** [senderId]: who wrote it, if a person other than the assistant (device id). */
class TextItem(override val id: String, override val ts: Double, val sender: Sender, val text: String, val attachment: Attachment? = null, val senderId: String? = null) : Item

/** A hint of the app in the conversation, e.g. that a file was refused: [code] says which (the words come from the app's own texts, in its language). */
class NoteItem(override val id: String, override val ts: Double, val code: String, val reason: String = "") : Item

/** The notice codes that become a hint in the conversation (the others are banners). */
val NOTE_CODES = setOf("file_refused", "workdir_refused", "quota")

/** A card in the conversation. [resolution] null = still open. */
class CardItem(override val id: String, override val ts: Double, val card: Card, val resolution: Resolution? = null) : Item

/**
 * Everything the chat view of one server shows. Pure: [apply] makes a new state from an event and never looks at the clock or the network,
 * so the same events always give the same screen. Cards and messages are matched by id, so the replay after a dropped connection
 * (the service may send an event twice, the snapshot lists every open card again) changes nothing.
 */
class ChatState(
    val lastSeq: Long = -1,
    val instances: Map<String, Instance> = emptyMap(),
    val timeline: Map<String, List<Item>> = emptyMap(),
) {
    fun items(session: String): List<Item> = timeline[session].orEmpty()

    fun openCards(session: String): List<CardItem> = items(session).filterIsInstance<CardItem>().filter { it.resolution == null }

    private fun withItem(session: String, item: Item): ChatState {
        val list = items(session)
        val at = list.indexOfFirst { it.id == item.id }
        val next = if (at >= 0) list.toMutableList().also { it[at] = item } else list + item
        return ChatState(lastSeq, instances, timeline + (session to next))
    }

    /** The entries that are new or changed compared with [old] (the same object again does not count): what has to be saved. */
    fun changedSince(old: ChatState): List<Pair<String, Item>> = timeline.flatMap { (session, list) ->
        val before = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Item, Boolean>()).also { it.addAll(old.items(session)) }
        list.filter { it !in before }.map { session to it }
    }

    private fun seq(s: Long) = if (s >= 0) s else lastSeq

    /**
     * The reply of a session WITHOUT a channel (Codex and every other tool that has only hooks, or Claude started without the channel switch): the service sends the
     * answer in the text of `done`, so that is the bubble. With a channel the reply tool sends the bubble and `done` carries only a summary of the same turn: no second one.
     * Null for an unknown session, an empty text, or a text the chat already ends with. The id is the sequence number, so the replay after a reconnect finds it again.
     */
    /** A reply notification for a `done` that brings a bubble the chat does not have yet (a replay does not notify again). Not in [noticeFor] (that is the chat screens' file). */
    fun doneNotice(e: ChannelEvent): Notice? =
        if (e is ChannelEvent.Done) doneBubble(e)?.takeIf { b -> items(e.session).none { it.id == b.id } }?.let { Notice(NoticeKind.REPLY, e.session, text = it.text) } else null

    internal fun doneBubble(e: ChannelEvent.Done): TextItem? {
        val inst = instances[e.session] ?: return null
        if (inst.channel || e.summary.isBlank()) return null
        val last = items(e.session).lastOrNull() as? TextItem
        if (last != null && last.sender == Sender.ASSISTANT && last.text == e.summary) return null
        return TextItem("d:${e.session}:" + (if (e.seq >= 0) e.seq.toString() else e.summary.hashCode().toString()), e.ts, Sender.ASSISTANT, e.summary)
    }

    /** An entry made on this phone (a sent file, a sent text before the echo arrives). Same id again replaces it. */
    fun withLocal(session: String, item: Item) = withItem(session, item)

    fun apply(e: ChannelEvent): ChatState = when (e) {
        is ChannelEvent.Snapshot -> {
            var s = ChatState(e.seq, e.instances.associateBy { it.name }, timeline) // the snapshot is the whole truth: an instance that is not in it is gone
            val open = e.cards.map { it.id }.toSet()
            for (c in e.cards) if (s.items(c.session).none { it.id == c.id }) s = s.withItem(c.session, CardItem(c.id, 0.0, c))
            // a card we still show as open that the service no longer lists was answered while we were away
            for ((session, list) in s.timeline) for (it in list) if (it is CardItem && it.resolution == null && it.id !in open) s = s.withItem(session, CardItem(it.id, it.ts, it.card, Resolution("unknown", emptyList(), null)))
            s
        }
        is ChannelEvent.InstanceChanged -> {
            val old = instances[e.instance.name]
            // once a state was reported it stays known: the session event of a restarted service may say "idle" again before the next report
            val inst = if (old != null && old.stateKnown && !e.instance.stateKnown) e.instance.with(stateKnown = true) else e.instance
            ChatState(seq(e.seq), instances + (inst.name to inst), timeline)
        }
        is ChannelEvent.StateChanged -> {
            val old = instances[e.session]
            ChatState(seq(e.seq), if (old == null) instances else instances + (e.session to old.with(state = e.state, subagents = e.subagents ?: old.subagents, stateKnown = true)), timeline)
        }
        is ChannelEvent.Message -> {
            val known = items(e.session).firstOrNull { it.id == e.id } as? TextItem
            // our own text was put on the screen when it was sent, in full and with its file; the echo (a long text arrives as a note about a file) must not replace it
            val item = if (known != null && (e.sender == Sender.USER || known.text == e.text)) known else TextItem(e.id, e.ts, e.sender, e.text, null, e.senderId)
            // our own upload with a text: the text is the caption of the file, one message, not an entry of its own
            val caption = if (e.sender == Sender.USER && e.files.isNotEmpty()) e.text.trim() else ""
            var s = if (caption.isEmpty() && (e.text.isNotBlank() || e.files.isEmpty())) withItem(e.session, item) else this
            // every file of the message is an entry of its own, by the id of the file: the echo of our own upload finds the entry made when it was sent
            for (f in e.files) {
                val id = "f:" + f.id
                val have = s.items(e.session).firstOrNull { it.id == id } as? TextItem
                if (have == null) s = s.withItem(e.session, TextItem(id, e.ts, e.sender, f.name, Attachment(f.name, "", f.size, if (e.sender == Sender.USER) Way.UP else Way.DOWN, f.id, f.mime, caption), e.senderId))
                else if (caption.isNotEmpty() && have.attachment != null && have.attachment.caption != caption) s = s.withItem(e.session, TextItem(id, have.ts, have.sender, have.text, with(have.attachment) { Attachment(name, remotePath, size, way, fileId, mime, caption) }, have.senderId))
            }
            ChatState(seq(e.seq), s.instances, s.timeline)
        }
        is ChannelEvent.CardOpened -> {
            val known = items(e.card.session).firstOrNull { it.id == e.card.id } as? CardItem
            withItem(e.card.session, CardItem(e.card.id, known?.ts?.takeIf { it > 0 } ?: e.ts, e.card, known?.resolution)).let { ChatState(seq(e.seq), it.instances, it.timeline) }
        }
        is ChannelEvent.CardResolved -> {
            val known = items(e.session).firstOrNull { it.id == e.cardId } as? CardItem
            if (known == null) ChatState(seq(e.seq), instances, timeline)
            else withItem(e.session, CardItem(known.id, known.ts, known.card, e.resolution)).let { ChatState(seq(e.seq), it.instances, it.timeline) }
        }
        is ChannelEvent.Done -> (doneBubble(e)?.let { withItem(e.session, it) } ?: this).let { ChatState(seq(e.seq), it.instances, it.timeline) }
        is ChannelEvent.SessionRemoved -> ChatState(seq(e.seq), instances - e.session, timeline)
        is ChannelEvent.ToolStarted -> ChatState(seq(e.seq), instances, timeline) // shown by the chat connection ([ServerChat.activity]), not part of the conversation
        is ChannelEvent.Notice ->
            if (e.code in NOTE_CODES && e.session.isNotEmpty()) withItem(e.session, NoteItem("n:${e.session}:${e.seq}:${e.code}", e.ts, e.code, e.reason)).let { ChatState(seq(e.seq), it.instances, it.timeline) }
            else ChatState(seq(e.seq), instances, timeline) // the other notices are banners, shown by the chat connection
    }

    companion object {
        /** The timeline as it was saved; instances and sequence come from the next snapshot. */
        fun fromItems(items: Map<String, List<Item>>) = ChatState(timeline = items)
    }
}
