package io.harnesscontrol.app.voice.auto

import io.harnesscontrol.app.voice.AutoPhase

// the values of android.view.KeyEvent, kept as numbers so that the mapping can be tested without Android
const val KEY_HEADSETHOOK = 79
const val KEY_PLAY_PAUSE = 85
const val KEY_STOP = 86
const val KEY_NEXT = 87
const val KEY_PREVIOUS = 88
const val KEY_PLAY = 126
const val KEY_PAUSE = 127

enum class KeyAction { NONE, TAP, SEND, DELETE, HALT }

/** What a media key (steering wheel, headset, Bluetooth) does in the automatic mode: play/pause is the big button, next sends, previous deletes the last sentence, stop stops. */
fun keyAction(keyCode: Int, phase: AutoPhase): KeyAction {
    if (phase == AutoPhase.OFF) return KeyAction.NONE
    return when (keyCode) {
        KEY_PLAY_PAUSE, KEY_PLAY, KEY_PAUSE, KEY_HEADSETHOOK -> KeyAction.TAP
        KEY_NEXT -> if (phase == AutoPhase.LISTEN) KeyAction.SEND else KeyAction.NONE
        KEY_PREVIOUS -> if (phase == AutoPhase.LISTEN) KeyAction.DELETE else KeyAction.NONE
        KEY_STOP -> KeyAction.HALT
        else -> KeyAction.NONE
    }
}

/** The media session that gets the keys of the steering wheel, the headset and Bluetooth, as long as the automatic mode runs. */
class MediaKeys(ctx: android.content.Context, private val phase: () -> AutoPhase, private val act: (KeyAction) -> Unit) {
    private val session = android.media.session.MediaSession(ctx, "hc-auto")

    init {
        session.setCallback(object : android.media.session.MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: android.content.Intent): Boolean {
                @Suppress("DEPRECATION") val ev = mediaButtonIntent.getParcelableExtra<android.view.KeyEvent>(android.content.Intent.EXTRA_KEY_EVENT) ?: return false
                val a = keyAction(ev.keyCode, phase())
                if (a == KeyAction.NONE) return false
                if (ev.action == android.view.KeyEvent.ACTION_DOWN && ev.repeatCount == 0) act(a)
                return true
            }
        })
        val actions = android.media.session.PlaybackState.ACTION_PLAY or android.media.session.PlaybackState.ACTION_PAUSE or android.media.session.PlaybackState.ACTION_PLAY_PAUSE or
            android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT or android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS or android.media.session.PlaybackState.ACTION_STOP
        // "playing" is what makes Android hand the keys to this session; nothing is played by it
        session.setPlaybackState(android.media.session.PlaybackState.Builder().setActions(actions).setState(android.media.session.PlaybackState.STATE_PLAYING, 0, 1f).build())
        session.isActive = true
    }

    fun release() { session.isActive = false; session.release() }
}
