package io.harnesscontrol.app.chat

import android.content.Context

/** What the push setup remembers per server (key = the registration's instance = the server id): the address the distributor gave and the server's name for the notification. */
class PushStore(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("hc_push", Context.MODE_PRIVATE)

    fun endpoint(serverId: String): String? = p.getString("ep:$serverId", null)
    fun setEndpoint(serverId: String, url: String?) { p.edit().apply { if (url == null) remove("ep:$serverId") else putString("ep:$serverId", url) }.apply() }
    fun name(serverId: String): String = p.getString("name:$serverId", null) ?: serverId
    fun setName(serverId: String, name: String) { p.edit().putString("name:$serverId", name).apply() }
    fun failed(serverId: String): String? = p.getString("fail:$serverId", null)
    fun setFailed(serverId: String, why: String?) { p.edit().apply { if (why == null) remove("fail:$serverId") else putString("fail:$serverId", why) }.apply() }
}

/** The decision for one incoming push: show a notification, or not (the live connection shows its own, or the user is looking at that chat). Pure. */
object PushRules {
    fun show(note: PushNote?, liveConnection: Boolean, viewingThatChat: Boolean): Boolean = note != null && !liveConnection && !viewingThatChat
}
