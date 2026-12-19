package io.harnesscontrol.app.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** notifications are off for the user when the app may ask for the right (Android 13+) and it is not granted; below that they are on. */
fun notificationsOff(sdk: Int, enabled: Boolean): Boolean = sdk >= 33 && !enabled

/** Which conversation is open on the screen: server id + instance name. */
data class ChatRef(val serverId: String, val session: String)

/**
 * The chats of all servers. Like the terminal session this lives for the whole process (the foreground service keeps the process alive),
 * not in the ViewModel, so connections and the event stream go on when the screen is gone.
 */
object ChatHub {
    var chats by mutableStateOf<Map<String, ServerChat>>(emptyMap())
        private set

    @Volatile var history: HistoryStore? = null
        private set

    /** The conversation on screen, and whether the app is in front: no notification for what the user is looking at. */
    @Volatile var viewing: ChatRef? = null
        set(v) { field = v; dismissSeen() }
    @Volatile var foreground: Boolean = false
        set(v) { field = v; if (v) frontTick++; dismissSeen() }

    /** Counts how often the app came to the front: the chat list reads it, so that its visible rows look at their notifications again then (compose state). */
    var frontTick by mutableStateOf(0)
        private set

    /** what the user looks at needs no notification any more (chat opened, or the app comes back to a chat that was open). */
    private fun dismissSeen() { viewing?.takeIf { foreground }?.let { dismisser?.invoke(it, null) } }

    /** True while the system does not let the app post notifications: a banner in the chat list says so (nothing else would). Read again whenever the app comes to the front. */
    var notificationsOff by mutableStateOf(false)
        private set

    fun noteNotifications(sdk: Int, enabled: Boolean) { notificationsOff = notificationsOff(sdk, enabled) }

    @Volatile var notifier: ((serverId: String, serverName: String, Notice) -> Unit)? = null

    /** takes the notifications of a chat away ([NoticeKind] null = all of them): the chat is open in front, or its last question was answered. */
    @Volatile var dismisser: ((ChatRef, NoticeKind?) -> Unit)? = null

    /** 0.9.5: the device id of this installation (random, see [DeviceId]); sent with every message and upload so that the service can tell a repeat. */
    @Volatile var device: String? = null
        private set

    fun init(dir: File, box: SecretBox) {
        if (history == null) history = HistoryStore(dir, box)
        if (device == null) device = DeviceId.load(File(dir.parentFile ?: dir, "hc-device")) // beside the history, not in it: the backup reads the history
    }

    val anyActive: Boolean get() = chats.values.any { it.active }

    fun put(serverId: String, chat: ServerChat) {
        chats[serverId]?.stop()
        chats = chats + (serverId to chat)
    }

    fun stop(serverId: String) {
        chats[serverId]?.stop()
        chats = chats - serverId
    }

    fun stopAll() {
        chats.values.forEach { it.stop() }
        chats = emptyMap()
    }

    /** The app is in front again: every connection that claims to be open must prove it (see [ServerChat.checkAlive]). */
    fun onForeground() = chats.values.forEach { it.reconnectNow() }

    /** The phone changed its network: connections that are waiting to retry try now, open ones prove themselves. */
    fun onNetworkChanged() = chats.values.forEach { it.onNetworkChanged() }

    /** True if [n] about [ref] should show a notification now. */
    fun shouldShow(ref: ChatRef): Boolean = !(foreground && viewing == ref)
}
