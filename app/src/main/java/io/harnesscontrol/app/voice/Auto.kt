package io.harnesscontrol.app.voice

import io.harnesscontrol.app.chat.Card
import io.harnesscontrol.app.chat.CardLayout
import io.harnesscontrol.app.chat.CardOption
import io.harnesscontrol.app.chat.OptionRole
import io.harnesscontrol.app.chat.layoutOf
import io.harnesscontrol.app.chat.letterOf
import io.harnesscontrol.app.voice.auto.WordSpotter
import io.harnesscontrol.app.voice.auto.isDangerous

/** The words that steer the automatic mode. */
data class AutoWords(val send: String, val wake: String, val stop: String, val confirm: String)

fun defaultWords(lang: VoiceLang): AutoWords = when (lang) {
    VoiceLang.DE -> AutoWords("Senden", "Start", "Stopp", "Bestätigen")
    VoiceLang.EN -> AutoWords("Send", "Start", "Stop", "Confirm")
}

/** Lower-case words of a spoken text: letters and digits only, so punctuation the recognizer adds does not matter. */
fun spokenWords(s: String): List<String> = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

fun endsWithPhrase(words: List<String>, phrase: List<String>): Boolean = phrase.isNotEmpty() && words.size >= phrase.size && words.takeLast(phrase.size) == phrase

/** [spoken] without its last words if they are the [phrase] (punctuation and case ignored); otherwise unchanged. */
fun stripTrailingPhrase(spoken: String, phrase: String): String {
    val p = spokenWords(phrase)
    if (p.isEmpty()) return spoken
    val tokens = Regex("\\S+").findAll(spoken).toList()
    // walk back over the tokens that carry words, until the phrase is covered
    var need = p.size; var i = tokens.size - 1
    while (i >= 0 && need > 0) {
        val w = spokenWords(tokens[i].value)
        if (w.isNotEmpty()) { if (w.size != 1 || w[0] != p[need - 1]) return spoken; need-- }
        i--
    }
    if (need > 0) return spoken
    return if (i < 0) "" else spoken.substring(0, tokens[i].range.last + 1)
}

/** The whole utterance is the [phrase] and nothing else. */
fun standsAlone(utterance: String, phrase: String): Boolean = spokenWords(phrase).let { it.isNotEmpty() && spokenWords(utterance) == it }

fun containsSequence(haystack: List<String>, needle: List<String>): Boolean {
    if (needle.isEmpty() || needle.size > haystack.size) return false
    for (i in 0..haystack.size - needle.size) { var ok = true; for (j in needle.indices) if (haystack[i + j] != needle[j]) { ok = false; break }; if (ok) return true }
    return false
}

/**
 * What the phone said itself lately, so that its own voice is not taken for the user's: a heard utterance counts as echo if it is a whole run of words from
 * something that is being said or ended less than [windowMs] ago (the sound still rings and the recognizer answers late). It is deliberately strict: a word
 * that stands in the phone's own text cannot be told from an echo for that long.
 */
class KnownOutput(private val windowMs: Long) {
    private class Entry(val words: List<String>, var endedAt: Long? = null)
    private val entries = ArrayList<Entry>()

    fun begin(text: String) { entries += Entry(spokenWords(text)) }

    fun endAll(now: Long) { for (e in entries) if (e.endedAt == null) e.endedAt = now }

    fun isEcho(heard: String, now: Long): Boolean {
        entries.removeAll { val t = it.endedAt; t != null && now - t >= windowMs && now >= t }
        val h = spokenWords(heard)
        return h.isNotEmpty() && entries.any { containsSequence(it.words, h) }
    }
}

enum class AutoPhase { OFF, LISTEN, WAIT_REPLY, READ, WAKE, CARD_ANSWER, CARD_CONFIRM }

enum class Cue { SENT, WAKE, CONFIRMED }

/** What the automatic mode needs from the chat. */
interface AutoHost {
    fun send(text: String, done: (Boolean) -> Unit)
    fun answer(cardId: String, optionId: String)
    fun cue(c: Cue)
    /** The own answer of a question card, said by voice. Without an own implementation it goes out as a normal message. */
    fun answerText(cardId: String, text: String, done: (Boolean) -> Unit) = send(text, done)
    /** "Auto off" was said: the mode has switched itself off; [leftover] is what was dictated and not sent (for the text field). */
    fun autoOff(leftover: String) {}
}

/** What can be said while dictating, alone in its round (words may be written in several ways by the recognizer). */
class AutoCommands(val delete: List<String>, val restart: List<String>, val off: List<String>, val help: List<String>, val own: List<String>, val later: List<String>)

fun commandsOf(lang: VoiceLang): AutoCommands = when (lang) {
    VoiceLang.DE -> AutoCommands(listOf("lösch das", "lösche das"), listOf("von vorn", "von vorne"), listOf("auto aus"), listOf("hilfe"), listOf("eigene antwort"), listOf("später"))
    VoiceLang.EN -> AutoCommands(listOf("delete that"), listOf("start over"), listOf("auto off"), listOf("help"), listOf("own answer", "custom answer"), listOf("later"))
}

private fun List<String>.said(t: String) = any { standsAlone(t, it) }

/** [s] (already with its marks) without its last sentence; a point between digits is no end of a sentence. */
fun dropLastSentence(s: String): String {
    val t = s.trimEnd()
    val body = if (t.isNotEmpty() && t.last() in ".!?") t.dropLast(1) else t
    val cut = body.indices.lastOrNull { body[it] in ".!?" && (it + 1 == body.length || body[it + 1].isWhitespace()) } ?: return ""
    return t.substring(0, cut + 1)
}

/**
 * The hands-free mode, as a machine without Android in it (recognizer, reader and host are handed in, so whole runs can be tested with stand-ins).
 *
 *  LISTEN      dictating, round after round. The text is sent when the send word is the last thing said and [SEND_SILENCE_MS] of silence follow; the send word is not sent.
 *  WAIT_REPLY  the microphone is off, the assistant is working.
 *  READ        an answer (or a question card, or a confirmation) is read aloud. The microphone is off, unless "stop by voice" is on.
 *  WAKE        the microphone listens for the wake word and nothing else.
 *  CARD_ANSWER / CARD_CONFIRM   a choice card is answered by voice, only after the phone has asked back "I choose A - say Confirm".
 *
 * Echo: what the phone says itself is remembered ([KnownOutput]); for [ECHO_WINDOW_MS] after it ended (and while it is spoken) a heard utterance that is a whole
 * run of words from it is thrown away, so the phone's own voice never counts as a wake, send, stop or confirm word, not even over a car speaker. Besides, the
 * microphone only opens [EchoGuard]'s tail after the voice ended. Utterances count as commands only if they stand alone (nothing else said in that round).
 */
class AutoMode(private val rec: Recognizer, private val reader: Reader, private val guard: EchoGuard, private val host: AutoHost, private val now: () -> Long, private val wake: () -> Recognizer? = { null }, private val onChange: () -> Unit = {}) {
    var phase = AutoPhase.OFF; private set
    /** The message as it will be sent (without the send word). */
    var text = ""; private set
    /** While the send word has been said: how long until it is sent. */
    var sendInMs: Long? = null; private set
    var error: VoiceError? = null; private set
    /** In a card answer: what the phone is asking to confirm. */
    var candidate: String? = null; private set
    var cardTitle: String? = null; private set

    private enum class Then { WAKE, CARD_ANSWER, CARD_CONFIRM }
    private class Job(val id: String, val text: String, val then: Then, val card: Card? = null, val option: CardOption? = null)

    private var lang = VoiceLang.DE
    private var words = defaultWords(VoiceLang.DE)
    private var offline = false
    private var voiceStop = false
    private var spoken = ""
    private var partial = ""
    private var lastChange = 0L
    private var pending = false
    private var recOn = false
    private val known = KnownOutput(ECHO_WINDOW_MS)
    private var knownId: String? = null
    private val queue = ArrayDeque<Job>()
    private var job: Job? = null
    private var card: Card? = null
    private var option: CardOption? = null
    private var listeningSince = 0L
    private var quiet = false
    private var recNow: Recognizer? = null
    private var answerCard: Card? = null
    private var sure = false

    fun start(lang: VoiceLang, words: AutoWords, offline: Boolean, voiceStop: Boolean) {
        if (phase != AutoPhase.OFF) return
        this.lang = lang; this.words = words; this.offline = offline; this.voiceStop = voiceStop
        spoken = ""; partial = ""; pending = false; sendInMs = null; error = null; candidate = null; card = null; option = null; job = null; queue.clear(); text = ""; answerCard = null; sure = false
        phase = AutoPhase.LISTEN
        syncMic(); changed()
    }

    /** Auto off: everything stops. */
    fun stop() {
        if (phase == AutoPhase.OFF) return
        quiet = true; reader.stop(); quiet = false
        known.endAll(now()); knownId = null
        phase = AutoPhase.OFF; queue.clear(); job = null; card = null; option = null; candidate = null; pending = false; sendInMs = null; answerCard = null; sure = false
        micOff(); changed()
    }

    /** The stop square, or the word "stop" said alone: ends reading or recording and waits for the wake word. What was dictated stays. */
    fun halt() {
        when (phase) {
            AutoPhase.READ -> { queue.clear(); job = null; quiet = true; reader.stop(); quiet = false; known.endAll(now()); knownId = null; goWake() }
            AutoPhase.LISTEN -> { pending = false; sendInMs = null; goWake() }
            AutoPhase.CARD_ANSWER, AutoPhase.CARD_CONFIRM -> { card = null; option = null; candidate = null; goWake() }
            else -> Unit
        }
    }

    private fun goWake() { phase = AutoPhase.WAKE; cardTitle = null; sure = false; micOff(); syncMic(); changed() }

    // --- what the recognizer heard
    fun onPartial(t: String) {
        if (phase == AutoPhase.OFF) return
        if (phase == AutoPhase.READ) { if (voiceStop && t.isNotBlank()) tryStop(t); return }
        if (phase == AutoPhase.LISTEN && t.isNotBlank() && !known.isEcho(t, now())) { partial = t; touched() }
    }

    fun onResult(t: String) {
        if (phase != AutoPhase.OFF) { if (recNow !== rec) micOff() else recOn = false } // a result ends the round of the recognizer; the word spotter is started again by syncMic
        when (phase) {
            AutoPhase.OFF, AutoPhase.WAIT_REPLY -> return
            AutoPhase.READ -> { if (voiceStop && !tryStop(t)) restart(); return }
            AutoPhase.LISTEN -> {
                partial = ""
                if (t.isNotBlank() && !known.isEcho(t, now())) {
                    if (standsAlone(t, words.stop)) { halt(); return }
                    if (command(t)) { if (phase == AutoPhase.LISTEN) restart(); return }
                    spoken = joinSpoken(spoken, t); touched()
                }
                restart()
            }
            AutoPhase.WAKE -> {
                if (t.isNotBlank() && !known.isEcho(t, now()) && standsAlone(t, words.wake)) { wakeNow(); return }
                restart()
            }
            AutoPhase.CARD_ANSWER, AutoPhase.CARD_CONFIRM -> cardHeard(t)
        }
    }

    fun onError(e: VoiceError) {
        if (phase == AutoPhase.OFF || !recOn) return
        recOn = false
        if (e == VoiceError.NOTHING_HEARD) { syncMic(); return }
        recNow?.cancel(); recNow = null; error = e; stop()
    }

    /** A stand-alone stop word that the phone did not say itself. */
    private fun tryStop(t: String): Boolean {
        if (t.isBlank() || !standsAlone(t, words.stop) || known.isEcho(t, now())) return false
        halt(); return true
    }

    private fun restart() { recOn = false; syncMic() }

    // --- spoken commands (only while dictating, only alone in the round) and the taps of the big button and the media keys
    private fun command(t: String): Boolean {
        val c = commandsOf(lang)
        when {
            c.delete.said(t) -> deleteLast()
            c.restart.said(t) -> { spoken = ""; partial = ""; pending = false; sendInMs = null; refreshText(); changed() }
            c.off.said(t) -> { val left = text; stop(); host.autoOff(left) }
            c.help.said(t) -> { pending = false; sendInMs = null; queue.clear(); startJob(Job("help", helpText(), Then.WAKE)) }
            else -> return false
        }
        return true
    }

    /** "Delete that": the last sentence of what was dictated is gone; a sending that was about to go is cancelled. */
    fun deleteLast() {
        if (phase != AutoPhase.LISTEN) return
        spoken = dropLastSentence(applySpoken("", joinSpoken(spoken, partial), lang)); partial = ""
        pending = false; sendInMs = null; evaluateSend(); refreshText(); changed()
    }

    /** Send at once what is there (media key "next"), without the send word and without waiting. */
    fun sendNow() { if (phase == AutoPhase.LISTEN && joinSpoken(spoken, partial).isNotBlank()) doSend() }

    /** The wake word, by word or by tap. */
    fun wakeNow() {
        if (phase != AutoPhase.WAKE) return
        host.cue(Cue.WAKE); phase = AutoPhase.LISTEN; error = null; partial = ""; micOff(); syncMic(); changed()
    }

    /** The big button and the media key play/pause: stops what is going on, or, when it only waits, is the wake word. */
    fun tap() { when (phase) { AutoPhase.WAKE -> wakeNow(); AutoPhase.OFF, AutoPhase.WAIT_REPLY -> Unit; else -> halt() } }

    private fun helpText(): String {
        val c = commandsOf(lang)
        return if (lang == VoiceLang.DE)
            "Sagen Sie ${words.send}, um zu senden. ${c.delete[0]} löscht den letzten Satz. ${c.restart[0]} löscht alles. ${words.stop} hält an. ${c.off[0]} schaltet ab. Bei Fragen: Option A oder B, ${c.own[0]} oder ${c.later[0]}. Nach dem Vorlesen sagen Sie ${words.wake}."
        else
            "Say ${words.send} to send. ${c.delete[0]} removes the last sentence. ${c.restart[0]} clears everything. ${words.stop} stops. ${c.off[0]} switches off. For questions: Option A or B, ${c.own[0]} or ${c.later[0]}. After reading, say ${words.wake}."
    }

    private fun touched() { lastChange = now(); evaluateSend(); refreshText(); changed() }

    private fun joinSpoken(a: String, b: String) = if (a.isBlank()) b.trim() else a.trim() + " " + b.trim()

    private fun evaluateSend() {
        val full = joinSpoken(spoken, partial)
        val endsWord = endsWithPhrase(spokenWords(full), spokenWords(words.send))
        if (endsWord && spokenWords(stripTrailingPhrase(full, words.send)).isEmpty()) { spoken = ""; partial = ""; pending = false; sendInMs = null; return } // only the send word: nothing to send
        pending = endsWord
        sendInMs = if (pending) SEND_SILENCE_MS else null
    }

    private fun refreshText() {
        val full = joinSpoken(spoken, partial)
        text = applySpoken("", if (endsWithPhrase(spokenWords(full), spokenWords(words.send))) stripTrailingPhrase(full, words.send) else full, lang)
    }

    // --- sending
    private fun doSend() {
        val stripped = stripTrailingPhrase(joinSpoken(spoken, partial), words.send)
        val msg = applySpoken("", stripped, lang).trim()
        pending = false; sendInMs = null
        if (msg.isBlank()) { spoken = ""; partial = ""; refreshText(); changed(); return }
        phase = AutoPhase.WAIT_REPLY; spoken = ""; partial = ""; text = ""
        syncMic()
        val ac = answerCard; answerCard = null
        val done: (Boolean) -> Unit = { ok ->
            if (ok) host.cue(Cue.SENT)
            else if (phase == AutoPhase.WAIT_REPLY) { phase = AutoPhase.LISTEN; spoken = stripped; error = VoiceError.NOT_SENT; answerCard = ac; refreshText(); syncMic() }
            changed()
        }
        if (ac != null) host.answerText(ac.id, msg, done) else host.send(msg, done)
        changed()
    }

    // --- what the assistant says
    fun onReply(id: String, text: String) {
        if (phase == AutoPhase.OFF || phase == AutoPhase.LISTEN) return // while you dictate, nothing is read over you
        queue += Job(id, text, Then.WAKE); pump()
    }

    fun onCard(card: Card) {
        if (phase == AutoPhase.OFF || phase == AutoPhase.LISTEN) return // a card that comes while you dictate waits for the screen
        val screenOnly = layoutOf(card) == CardLayout.MULTI || !card.actionable // a question that only shows the terminal, or has several ticks, is read; it is answered on the screen
        queue += Job("card:" + card.id, cardPrompt(card), if (screenOnly) Then.WAKE else Then.CARD_ANSWER, card); pump()
    }

    private fun pump() { if ((phase == AutoPhase.WAIT_REPLY || phase == AutoPhase.WAKE) && queue.isNotEmpty()) startJob(queue.removeFirst()) }

    private fun startJob(j: Job) {
        job = j; phase = AutoPhase.READ; if (j.card != null) cardTitle = j.card.title
        syncMic(); changed()
        if (!reader.play(j.id, j.text, lang)) finishJob(null)
    }

    fun onReadState(s: ReadState) {
        if (phase == AutoPhase.OFF) return
        if (s.active) { if (s.messageId != knownId) { knownId = s.messageId; known.begin(s.segments.joinToString(" ") { it.spoken }) }; return }
        if (quiet) return
        known.endAll(now()); knownId = null
        if (phase == AutoPhase.READ) finishJob(s.error)
    }

    private fun finishJob(e: VoiceError?) {
        val j = job; job = null
        if (e != null) error = e
        when (j?.then) {
            Then.CARD_ANSWER -> { phase = AutoPhase.CARD_ANSWER; card = j.card; option = null; candidate = null }
            Then.CARD_CONFIRM -> { phase = AutoPhase.CARD_CONFIRM; card = j.card; option = j.option }
            else -> { if (queue.isNotEmpty()) { startJob(queue.removeFirst()); return }; phase = AutoPhase.WAKE; cardTitle = null }
        }
        syncMic(); changed()
    }

    // --- choice cards by voice
    private fun cardHeard(t: String) {
        val c = card
        if (c == null || t.isBlank() || known.isEcho(t, now())) { restart(); return }
        if (standsAlone(t, words.stop) || commandsOf(lang).later.said(t)) { halt(); return } // "later": the question stays on the screen
        if (phase == AutoPhase.CARD_ANSWER && c.allowCustom && commandsOf(lang).own.said(t)) {
            answerCard = c; card = null; option = null; candidate = null; cardTitle = null; error = null; spoken = ""; partial = ""; phase = AutoPhase.LISTEN; micOff(); syncMic(); changed(); return
        }
        if (phase == AutoPhase.CARD_CONFIRM && standsAlone(t, words.confirm)) {
            val o = option
            if (o != null && o.role == OptionRole.ALLOW && isDangerous(c) && !sure) { sure = true; startJob(Job("sure:" + c.id, sureText(c), Then.CARD_CONFIRM, c, o)); return } // a dangerous "yes" needs a second confirmation
            sure = false
            if (o != null) { host.answer(c.id, o.id); host.cue(Cue.CONFIRMED) }
            card = null; option = null; candidate = null; cardTitle = null; phase = AutoPhase.WAIT_REPLY
            syncMic(); changed(); pump(); return
        }
        val o = choiceOf(t, c)
        if (o == null) { restart(); return }
        option = o; candidate = nameOf(o, c)
        startJob(Job("confirm:" + c.id, confirmPrompt(o, c), Then.CARD_CONFIRM, c, o))
    }

    /** "A", "option B", and for a yes/no card also "yes" and "no" ("ja", "nein"); nothing else counts. */
    private fun choiceOf(t: String, c: Card): CardOption? {
        val w = spokenWords(t)
        if (layoutOf(c) == CardLayout.YES_NO) {
            if (w == listOf("ja") || w == listOf("yes")) return c.options.firstOrNull { it.role == OptionRole.ALLOW }
            if (w == listOf("nein") || w == listOf("no")) return c.options.firstOrNull { it.role == OptionRole.DENY }
        }
        val letter = when { w.size == 1 -> w[0]; w.size == 2 && w[0] == "option" -> w[1]; else -> return null }
        if (letter.length != 1 || letter[0] !in 'a'..'z') return null
        return c.options.getOrNull(letter[0] - 'a')
    }

    private fun nameOf(o: CardOption, c: Card): String =
        if (layoutOf(c) == CardLayout.YES_NO) (if (o.role == OptionRole.ALLOW) (if (lang == VoiceLang.DE) "Ja" else "Yes") else (if (lang == VoiceLang.DE) "Nein" else "No")) else letterOf(c.options.indexOf(o))

    private fun sentence(s: String) = s.trim().let { if (it.isEmpty() || it.last() in ".!?…:") it else "$it." }

    private fun cardPrompt(c: Card): String {
        val de = lang == VoiceLang.DE
        if (!c.actionable && layoutOf(c) != CardLayout.MULTI) return sentence(c.title) + (if (de) " Diese Frage bitte am Bildschirm beantworten." else " Please answer this question on the screen.")
        return when (layoutOf(c)) {
            CardLayout.MULTI -> sentence(c.title) + (if (de) " Diese Frage bitte am Bildschirm beantworten." else " Please answer this question on the screen.")
            CardLayout.YES_NO -> sentence(c.title) + (if (isDangerous(c)) (if (de) " Achtung, das kann etwas löschen oder verändern. Sagen Sie Ja, Nein oder später." else " Careful, this can delete or change something. Say Yes, No or later.") else if (de) " Sagen Sie Ja oder Nein." else " Say Yes or No.")
            CardLayout.CHOICES -> {
                val letters = c.options.indices.map { letterOf(it) }
                sentence(c.title) + " " + c.options.withIndex().joinToString(" ") { (i, o) -> "Option " + letterOf(i) + ": " + sentence(o.label) } + " " +
                    (if (de) "Sagen Sie " + listJoin(letters, "oder") + "." else "Say " + listJoin(letters, "or") + ".") +
                    (if (c.allowCustom) (if (de) " Oder sagen Sie eigene Antwort." else " Or say own answer.") else "")
            }
        }
    }

    private fun listJoin(l: List<String>, last: String) = if (l.size <= 1) l.joinToString() else l.dropLast(1).joinToString(", ") + " " + last + " " + l.last()

    /** "I choose A - say Confirm": the answer only goes out after this is said back. */
    private fun confirmPrompt(o: CardOption, c: Card): String = if (lang == VoiceLang.DE) "Ich wähle ${nameOf(o, c)} – sagen Sie ${words.confirm}." else "I choose ${nameOf(o, c)} – say ${words.confirm}."

    private fun sureText(c: Card): String = if (lang == VoiceLang.DE) "Wirklich? ${sentence(c.title)} Das lässt sich vielleicht nicht rückgängig machen. Sagen Sie ${words.confirm}, oder ${words.stop}." else "Really? ${sentence(c.title)} This may not be undoable. Say ${words.confirm}, or ${words.stop}."

    // --- the microphone
    private fun wantsMic() = when (phase) { AutoPhase.LISTEN, AutoPhase.WAKE, AutoPhase.CARD_ANSWER, AutoPhase.CARD_CONFIRM -> true; AutoPhase.READ -> voiceStop; else -> false }

    /** Waiting for the wake word (and the stop word while reading): the offline word spotter if there is one, else the phone recognizer. Everything else: the phone recognizer. */
    private fun target(): Recognizer = if (phase == AutoPhase.WAKE || phase == AutoPhase.READ) wake() ?: rec else rec

    private fun micOff() { if (recOn) recNow?.cancel(); recNow = null; recOn = false }

    private fun syncMic() {
        val wants = wantsMic()
        if (wants && recOn && recNow !== target()) micOff()
        if (wants && !recOn) {
            if (phase == AutoPhase.READ || guard.mayListen()) {
                val r = target()
                (r as? WordSpotter)?.setWords(listOf(spokenWords(words.wake).joinToString(" "), spokenWords(words.stop).joinToString(" ")))
                r.start(lang, offline || phase == AutoPhase.WAKE || r !== rec) // while waiting for the wake word, ask for the recognizer that stays on the phone
                recNow = r; recOn = true; listeningSince = now()
            }
        } else if (!wants && recOn) micOff()
    }

    /** Called often: sending after the silence, the microphone after the tail, the end of a confirmation that never came. */
    fun tick() {
        if (phase == AutoPhase.OFF) return
        syncMic()
        if (phase == AutoPhase.LISTEN && pending) {
            val left = (SEND_SILENCE_MS - (now() - lastChange)).coerceAtLeast(0)
            if (left == 0L) { doSend(); return }
            if (left != sendInMs) { sendInMs = left; changed() }
        }
        if (phase == AutoPhase.CARD_CONFIRM && recOn && now() - listeningSince > CONFIRM_TIMEOUT_MS) { option = null; candidate = null; phase = AutoPhase.CARD_ANSWER; recOn = false; syncMic(); changed() }
    }

    private fun changed() = onChange()

    companion object { const val SEND_SILENCE_MS = 1_500L; const val ECHO_WINDOW_MS = 2_000L; const val CONFIRM_TIMEOUT_MS = 12_000L }
}
