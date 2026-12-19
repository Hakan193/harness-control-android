package io.harnesscontrol.app.voice

/** What a recognizer is wanted for. Dictation follows the user's setting (phone recognizer or a cloud provider); the others are decided by the automatic mode. */
enum class RecPurpose { DICTATION, WAKE, COMMAND }

/**
 * The small contract between dictation / reading aloud (package C1: providers, keys, settings) and the automatic mode (package C2).
 * [VoiceHub] implements it. The automatic mode asks for a recognizer or a voice instead of building one, so it does not care which provider the user chose.
 *
 *  - [recognizer] DICTATION: the one the user chose in the settings: the phone recognizer, or a cloud provider that is cut at a pause
 *    (a cloud provider gives no partial results: [AndroidRecognizer.Sink.onPartial] is never called, only onResult after the pause).
 *    COMMAND: always the phone recognizer (short words like A, B, yes, confirm). WAKE: the recognizer registered with [setWakeRecognizer]
 *    (offline word spotting), else the phone recognizer, asked to stay on the device.
 *  - [speaker] the voice for reading: system speech engine, or a cloud voice. Both report through the [Reader] of the hub.
 *  - [recognizerSink] where a recognizer that C2 builds reports to (the hub routes it to dictation or to the automatic mode).
 *  - [dictationIsCloud] / [speechIsCloud]: the sound / the text leaves the phone; the automatic mode shows that in its panel.
 */
interface VoiceApi {
    fun recognizer(purpose: RecPurpose): Recognizer
    fun speaker(): Speaker
    fun setWakeRecognizer(r: Recognizer?)
    val recognizerSink: AndroidRecognizer.Sink
    val dictationIsCloud: Boolean
    val speechIsCloud: Boolean
}
