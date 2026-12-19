package io.harnesscontrol.app.chat

import android.app.NotificationManager

/** the decisions behind the chat notifications as plain functions (channels, ids, grouping), so the JVM tests can hold them. */
object NotifyRules {
    const val CHANNEL_OLD = "chat"

    /** One channel per kind (the old single channel "chat" is deleted by the notifier): the system settings can then treat a question differently from a reply. */
    fun channelOf(kind: NoticeKind): String = when (kind) { NoticeKind.CHOICE -> "chat_ask"; NoticeKind.REPLY -> "chat_reply"; NoticeKind.DONE -> "chat_done" }

    /** A question waits for the user (heads-up), a reply is normal, "done" is quiet. */
    fun importanceOf(kind: NoticeKind): Int = when (kind) {
        NoticeKind.CHOICE -> NotificationManager.IMPORTANCE_HIGH
        NoticeKind.REPLY -> NotificationManager.IMPORTANCE_DEFAULT
        NoticeKind.DONE -> NotificationManager.IMPORTANCE_LOW
    }

    /** A reply and a waiting question of one session stay two notifications. */
    fun idOf(serverId: String, session: String, kind: NoticeKind): Int = (serverId + "|" + session + "|" + kind).hashCode()

    fun idsOf(serverId: String, session: String): List<Int> = NoticeKind.values().map { idOf(serverId, session, it) }

    /** The summary ("3 sessions are waiting") only makes sense for two sessions or more. */
    fun summaryNeeded(sessions: Int): Boolean = sessions >= 2

    /** The key of one session over all servers: what the notifications carry (to count sessions) and what the mute list holds. */
    fun sessionKey(serverId: String, session: String): String = "$serverId|$session"

    /** True while the session still has a card nobody answered. */
    fun openCardLeft(items: List<Item>): Boolean = items.any { it is CardItem && it.resolution == null }

    // ---- mute one session, quiet hours (minutes since midnight)
    const val QUIET_FROM = 22 * 60
    const val QUIET_TO = 7 * 60

    /** True while [now] is inside the quiet hours from [from] (included) to [to] (excluded); the window may run over midnight; from == to is an empty window. */
    fun inQuiet(now: Int, from: Int, to: Int): Boolean = if (from < to) now in from until to else if (from > to) now >= from || now < to else false

    /** No notification: the session is muted, or the quiet hours are on and now is inside them. The chat's unread counter does not ask this. */
    fun silent(muted: Set<String>, key: String, quietOn: Boolean, from: Int, to: Int, now: Int): Boolean = key in muted || (quietOn && inQuiet(now, from, to))

    /** [set] with [key] in it, or without it if it was in; the set given is not changed. */
    fun toggled(set: Set<String>, key: String): Set<String> = if (key in set) set - key else set + key

    fun clockText(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)
}
