package io.harnesscontrol.app.chat

import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/**
 * Receives the pushes of the user's own server through a UnifiedPush distributor (for example the ntfy app) - no Google service involved. The app registers once per server
 * ([io.harnesscontrol.app.ui.PushDialog]); the registration's instance is the server id. A push only says "reply", "done" or "choice waiting" and the instance; it never
 * carries text, so the notification names the instance and the kind and nothing else.
 */
class HcPushService : PushService() {
    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        PushStore(this).apply { setEndpoint(instance, endpoint.url); setFailed(instance, null) }
    }

    override fun onMessage(message: PushMessage, instance: String) {
        val note = parsePush(message.content)
        val ref = note?.let { ChatRef(instance, it.session) }
        if (note == null || !PushRules.show(note, ChatHub.chats[instance]?.active == true, ref != null && ChatHub.foreground && ChatHub.viewing == ref)) return
        ChatNotifier(this).show(instance, PushStore(this).name(instance), Notice(note.kind, note.session))
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        PushStore(this).setFailed(instance, reason.name)
    }

    override fun onUnregistered(instance: String) {
        PushStore(this).setEndpoint(instance, null)
    }
}
