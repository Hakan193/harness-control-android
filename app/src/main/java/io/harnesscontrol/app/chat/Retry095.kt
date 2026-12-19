package io.harnesscontrol.app.chat

/** 0.9.5: what the button "Connect again" of the disconnected block says about its try: nothing yet, it runs, or it did not work. */
enum class Retry { NONE, RUNNING, FAILED }

object RetryRules {
    /**
     * [tappedAt]: when the button was tapped (null: not tapped). [running]: an attempt to open the connection is running now ([ServerChat.trying]).
     * [failedAt]: when the last attempt failed (0: none yet). A failure from before the tap is not the answer to this tap; until one comes, the tap is "running" (it starts the attempt at once, [ServerChat.reconnectNow]).
     */
    fun of(tappedAt: Long?, running: Boolean, failedAt: Long): Retry = when {
        tappedAt == null -> Retry.NONE
        running -> Retry.RUNNING
        failedAt >= tappedAt -> Retry.FAILED
        else -> Retry.RUNNING
    }
}
