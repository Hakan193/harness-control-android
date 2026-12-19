package io.harnesscontrol.app.voice

enum class DictState { IDLE, LISTENING, STOPPING }

enum class VoiceError { NOTHING_HEARD, NETWORK, PERMISSION, LANGUAGE_MISSING, LANGUAGE_UNSUPPORTED, BUSY, AUDIO, OTHER, READING, SPEECH_ENGINE, NOT_CONNECTED, NOT_SENT, KEY_REJECTED, SERVICE, TOO_LONG }

/** What the system recognizer is asked to do; its answers come back through [DictationSession]. */
interface Recognizer {
    fun start(lang: VoiceLang, offline: Boolean)
    fun stop()
    fun cancel()
}

/** The microphone may only be open while nothing is read aloud, and for [tailMs] after it ended (the room still rings). */
class EchoGuard(var tailMs: Long, private val now: () -> Long) {
    var speaking = false; private set
    private var endedAt: Long? = null

    fun speechStarted() { speaking = true }
    fun speechEnded() { speaking = false; endedAt = now() }
    fun mayListen(): Boolean = !speaking && endedAt.let { it == null || now() - it >= tailMs }
}

/**
 * Dictation into a text field, as a small machine without any Android in it: the recognizer's answers come in through [onPartial], [onResult] and [onError],
 * the text of the field goes out through the function given to [start]. It listens round after round until [stop] (the system recognizer ends a round at
 * every pause), gives up after [MAX_SILENT_ROUNDS] silent rounds, and never opens the microphone while the [EchoGuard] says something is read aloud.
 * Later, the automatic mode can put its own rules (send word, silence time) on the same machine.
 */
class DictationSession(private val rec: Recognizer, private val guard: EchoGuard, private val now: () -> Long, private val onChange: () -> Unit = {}) {
    var state = DictState.IDLE; private set
    var error: VoiceError? = null; private set
    private var committed = ""
    private var lang = VoiceLang.DE
    private var offline = false
    private var silent = 0
    private var stoppingSince = 0L
    private var out: (String) -> Unit = {}

    fun start(fieldText: String, lang: VoiceLang, offline: Boolean, onText: (String) -> Unit): Boolean {
        if (state != DictState.IDLE) return false
        if (!guard.mayListen()) { error = VoiceError.READING; onChange(); return false }
        error = null; committed = fieldText; this.lang = lang; this.offline = offline; silent = 0; out = onText
        state = DictState.LISTENING
        rec.start(lang, offline)
        onChange()
        return true
    }

    fun onPartial(text: String) {
        if (state == DictState.IDLE) return
        out(applySpoken(committed, text, lang))
    }

    fun onResult(text: String) {
        if (state == DictState.IDLE) return
        if (text.isNotBlank()) { committed = applySpoken(committed, text, lang); out(committed); silent = 0 } else silent++
        next()
    }

    fun onError(e: VoiceError) {
        if (state == DictState.IDLE) return
        if (e == VoiceError.NOTHING_HEARD) { silent++; next(); return }
        state = DictState.IDLE; error = e; onChange()
    }

    /** After a round: stop if the user wanted it, give up after silence, otherwise listen again. */
    private fun next() {
        if (state == DictState.STOPPING) { state = DictState.IDLE; onChange(); return }
        if (silent >= MAX_SILENT_ROUNDS) { state = DictState.IDLE; error = VoiceError.NOTHING_HEARD; onChange(); return }
        rec.start(lang, offline)
    }

    /** The last words are still recognized and kept. */
    fun stop() {
        if (state != DictState.LISTENING) return
        state = DictState.STOPPING; stoppingSince = now(); rec.stop(); onChange()
    }

    /** Ends at once (reading started, screen left); what was heard stays in the field. */
    fun cancel() {
        if (state == DictState.IDLE) return
        state = DictState.IDLE; rec.cancel(); onChange()
    }

    /** Called now and then while stopping: a recognizer that does not answer is cut off after [STOP_WAIT_MS]. */
    fun tick() {
        if (state == DictState.STOPPING && now() - stoppingSince > STOP_WAIT_MS) cancel()
    }

    companion object { const val MAX_SILENT_ROUNDS = 2; const val STOP_WAIT_MS = 3_000L }
}

/** Android's error code of the recognizer (SpeechRecognizer.ERROR_*), as one of ours. */
fun mapRecognizerError(code: Int): VoiceError = when (code) {
    6, 7 -> VoiceError.NOTHING_HEARD // speech timeout, no match
    1, 2, 4, 10 -> VoiceError.NETWORK // network timeout, network, server, too many requests
    3 -> VoiceError.AUDIO
    9 -> VoiceError.PERMISSION
    8 -> VoiceError.BUSY
    12 -> VoiceError.LANGUAGE_UNSUPPORTED
    13 -> VoiceError.LANGUAGE_MISSING
    else -> VoiceError.OTHER
}
