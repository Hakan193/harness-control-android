package io.harnesscontrol.app.voice

/** A voice. The system speech engine is one; an AI voice from a provider would be another. [stop] silences it at once; it may still report the stopped utterance afterwards. */
interface Speaker {
    fun speak(utteranceId: String, text: String, lang: VoiceLang)
    fun stop()
    /** The next sentence is [text]: a voice that has to fetch its sound can start now. Most voices need nothing. */
    fun prefetch(text: String, lang: VoiceLang) {}
}


/** What is read now: the message, its segments, the one being said; [error] if the last reading ended badly. */
data class ReadState(val messageId: String? = null, val segments: List<Segment> = emptyList(), val index: Int = -1, val error: VoiceError? = null, val paused: Boolean = false) {
    /** Being said now (not paused). */
    val active: Boolean get() = messageId != null && index in segments.indices && !paused
    /** Where the sentence being said stands in the message text. */
    val range: IntRange? get() = segments.getOrNull(index)?.let { it.start until it.end }
}

/**
 * Reads one message aloud, a sentence after the other, through any [Speaker] (system voice, later an AI voice). Each call to the voice carries a number of the
 * current reading, so a voice that reports late after a stop or a jump is ignored. The [EchoGuard] is told while the phone talks; [onStart] lets the
 * dictation shut the microphone first.
 */
class Reader(private val speaker: Speaker, private val guard: EchoGuard, private val onChange: (ReadState) -> Unit, private val onStart: () -> Unit = {}) {
    var state = ReadState(); private set
    private var gen = 0

    /** Reads [text] from the sentence at [fromOffset]; false if there is nothing to say. */
    fun play(messageId: String, text: String, lang: VoiceLang, fromOffset: Int = 0): Boolean {
        val segs = speechSegments(text, lang)
        if (state.messageId != null) { gen++; speaker.stop() }
        if (segs.isEmpty()) { if (state.messageId != null) finish(null) ; return false }
        this.lang = lang
        gen++
        guard.speechStarted(); onStart()
        set(ReadState(messageId, segs, segmentAt(segs, fromOffset)))
        speakCurrent()
        return true
    }

    private var lang = VoiceLang.DE

    /** The play button of a message: starts it; pauses it if it is the one being read; goes on if it is the one paused. */
    fun toggle(messageId: String, text: String, lang: VoiceLang) {
        when {
            state.messageId == messageId && state.active -> pause()
            state.messageId == messageId && state.paused -> resume()
            else -> play(messageId, text, lang)
        }
    }

    /** Silences the voice but keeps the place: [resume] goes on with the sentence that was being said. */
    fun pause() {
        if (!state.active) return
        gen++; speaker.stop(); guard.speechEnded(); set(state.copy(paused = true))
    }

    fun resume() {
        if (!state.paused) return
        gen++; guard.speechStarted(); onStart(); set(state.copy(paused = false)); speakCurrent()
    }

    fun stop() {
        if (state.messageId == null) return
        gen++; speaker.stop(); finish(null)
    }

    fun onDone(utteranceId: String) {
        if (!current(utteranceId)) return
        if (state.index + 1 < state.segments.size) { set(state.copy(index = state.index + 1)); speakCurrent() } else { speaker.stop(); finish(null) }
    }

    fun onError(utteranceId: String, e: VoiceError) {
        if (!current(utteranceId)) return
        speaker.stop(); finish(e)
    }

    private fun current(id: String) = id == "r$gen:${state.index}" && state.active

    private fun speakCurrent() {
        speaker.speak("r$gen:${state.index}", state.segments[state.index].spoken, lang)
        state.segments.getOrNull(state.index + 1)?.let { speaker.prefetch(it.spoken, lang) }
    }

    private fun finish(e: VoiceError?) { guard.speechEnded(); set(ReadState(error = e)) }

    private fun set(s: ReadState) { state = s; onChange(s) }
}
