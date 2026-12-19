package io.harnesscontrol.app.chat

/** What to do with the chat connection of one server when the app comes to the front, the network changes, or the user taps "disconnected" (it must never stay on "disconnected"). */
enum class ChatAction { NOTHING, NUDGE, START, RESTART }

object ChatReconnect {
    /**
     * [exists]: there is a connection object; [active]: its loop runs; [closedForGood]: it ended because the login was refused or the fingerprint changed (only the user can fix that, so only a tap tries again);
     * [wasOn]: the user had it connected when the app last ran (the process may have been ended by the system since); [loginSilent]: the login needs no password or passphrase typed; [manual]: the user tapped.
     */
    fun decide(exists: Boolean, active: Boolean, closedForGood: Boolean, wasOn: Boolean, loginSilent: Boolean, manual: Boolean): ChatAction = when {
        !exists -> if (manual || (wasOn && loginSilent)) ChatAction.START else ChatAction.NOTHING
        active -> ChatAction.NUDGE
        closedForGood && !manual -> ChatAction.NOTHING
        else -> ChatAction.RESTART
    }
}
