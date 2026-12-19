package io.harnesscontrol.app.chat

import android.content.Context
import android.content.SharedPreferences

/**
 * What the user chose about notifications, in the app's preferences file ("hc"). The settings page only has to show these switches; the rules that use them are in [NotifyRules].
 */
class NotifySettings(private val p: SharedPreferences) {
    constructor(ctx: Context) : this(ctx.getSharedPreferences("hc", Context.MODE_PRIVATE))

    /** Show the content (the text, the question) in the notification: in the private version only, the lock screen version never has it. On from the factory. */
    var content: Boolean
        get() = p.getBoolean(KEY_CONTENT, true)
        set(v) { p.edit().putBoolean(KEY_CONTENT, v).apply() }

    /** Quiet hours (no notifications between [quietFrom] and [quietTo], minutes since midnight). Off from the factory. */
    var quietOn: Boolean
        get() = p.getBoolean(KEY_QUIET_ON, false)
        set(v) { p.edit().putBoolean(KEY_QUIET_ON, v).apply() }
    var quietFrom: Int
        get() = p.getInt(KEY_QUIET_FROM, NotifyRules.QUIET_FROM)
        set(v) { p.edit().putInt(KEY_QUIET_FROM, v).apply() }
    var quietTo: Int
        get() = p.getInt(KEY_QUIET_TO, NotifyRules.QUIET_TO)
        set(v) { p.edit().putInt(KEY_QUIET_TO, v).apply() }

    private fun muted(): Set<String> = p.getStringSet(KEY_MUTED, emptySet()).orEmpty().toSet() // a copy: the set the system returns must never be changed

    fun isMuted(serverId: String, session: String): Boolean = NotifyRules.sessionKey(serverId, session) in muted()

    /** Mutes the session, or lets it speak again; returns whether it is muted now. */
    fun toggleMuted(serverId: String, session: String): Boolean {
        val next = NotifyRules.toggled(muted(), NotifyRules.sessionKey(serverId, session))
        p.edit().putStringSet(KEY_MUTED, next).apply()
        return NotifyRules.sessionKey(serverId, session) in next
    }

    /** True if a notification about this session must not be shown now (muted, or inside the quiet hours). */
    fun silentNow(serverId: String, session: String, now: Int = minuteNow()): Boolean =
        NotifyRules.silent(muted(), NotifyRules.sessionKey(serverId, session), quietOn, quietFrom, quietTo, now)

    private fun minuteNow(): Int = java.util.Calendar.getInstance().let { it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE) }

    companion object {
        const val KEY_CONTENT = "notify_content"
        const val KEY_QUIET_ON = "notify_quiet_on"
        const val KEY_QUIET_FROM = "notify_quiet_from"
        const val KEY_QUIET_TO = "notify_quiet_to"
        const val KEY_MUTED = "notify_muted"
    }
}
