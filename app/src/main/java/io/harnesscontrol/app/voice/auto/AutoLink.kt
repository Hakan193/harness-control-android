package io.harnesscontrol.app.voice.auto

import io.harnesscontrol.app.voice.AutoMode
import io.harnesscontrol.app.voice.AutoPhase

/** What a media key does to the automatic mode. */
fun AutoMode.press(a: KeyAction) = when (a) { KeyAction.TAP -> tap(); KeyAction.SEND -> sendNow(); KeyAction.DELETE -> deleteLast(); KeyAction.HALT -> halt(); KeyAction.NONE -> Unit }

/**
 * The hand-over between the automatic mode (in the voice hub) and the foreground service [io.harnesscontrol.app.HoldService], which has the media session and the notification.
 * The hub calls [attach] when Auto starts and [detach] when it ends; the service only reads. Everything runs on the main thread.
 */
object AutoLink {
    var phase: () -> AutoPhase = { AutoPhase.OFF }; private set
    var press: (KeyAction) -> Unit = {}; private set
    /** The notification button "Auto off". */
    var off: () -> Unit = {}; private set

    fun attach(auto: AutoMode, off: () -> Unit) { phase = { auto.phase }; press = { auto.press(it) }; this.off = off }
    fun detach() { phase = { AutoPhase.OFF }; press = {}; off = {} }
}
