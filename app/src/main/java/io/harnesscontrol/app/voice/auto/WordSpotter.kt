package io.harnesscontrol.app.voice.auto

import io.harnesscontrol.app.voice.Recognizer

/** A [Recognizer] that only listens for a few words (the offline wake word). It reports a heard word through the recognizer sink, as a result, and nothing else. */
interface WordSpotter : Recognizer {
    /** The words to listen for, lower case; set before every [start]. */
    fun setWords(words: List<String>)
}
