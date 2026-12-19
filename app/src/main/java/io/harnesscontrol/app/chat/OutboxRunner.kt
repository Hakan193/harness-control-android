package io.harnesscontrol.app.chat

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.Server
import io.harnesscontrol.app.core.chatKey
import io.harnesscontrol.app.ui.Sessions
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Sends the messages that wait ([Outbox]) as soon as their reason is over: the connection is back, or the busy tool is free. Lives for the whole process like [ChatHub],
 * so a message written offline goes out after the reconnect even if the chat screen is closed. Nothing is ever sent without being shown: the screen lists what waits.
 */
object OutboxRunner {
    private var box: Outbox? = null
    private var job: Job? = null

    /** Counts up whenever the list changes, so screens that read it are drawn again. */
    var version by mutableStateOf(0)
        private set

    /** Why a waiting message was refused for good (id -> reason code); it stays listed until the user deletes or tries again. */
    val refused = mutableStateMapOf<String, String>()

    fun of(key: String): List<Queued> { version; return box?.of(key).orEmpty() }

    /** [cid]: the id of the send if the caller has one already (the share gives the id of its item); else the box makes one. */
    fun add(ctx: Context, key: String, text: String, wait: Wait, due: Long = 0L, cid: String? = null) {
        open(ctx).add(Queued("o" + System.currentTimeMillis() + "-" + (0..9999).random(), key, text, wait, System.currentTimeMillis(), due, cid))
        version++
    }

    fun remove(id: String) { box?.remove(id); refused.remove(id); version++ }

    fun retry(id: String) { refused.remove(id); version++ }

    private fun open(ctx: Context): Outbox = box ?: synchronized(this) { box ?: Outbox(File(ctx.applicationContext.filesDir, "outbox.json")).also { box = it } }

    /** Starts the loop once; [servers] is read every round (the list changes). */
    fun ensure(ctx: Context, servers: () -> List<Server>) {
        val app = ctx.applicationContext
        open(app)
        if (job?.isActive == true) return
        job = Sessions.scope.launch {
            while (true) {
                try { round(app, servers()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { /* the next round tries again */ }
                delay(1_500)
            }
        }
    }

    private suspend fun round(app: Context, servers: List<Server>) {
        val b = box ?: return
        for (key in b.all().map { it.key }.distinct()) {
            val session = key.substringAfterLast('|')
            val server = servers.firstOrNull { chatKey(it, session) == key } ?: continue
            val chat = ChatHub.chats[server.id] ?: continue
            val waiting = b.of(key).filter { it.id !in refused }
            val online = chat.status == ChatStatus.Online
            val working = chat.state.instances[session]?.state == RunState.WORKING
            val next = OutboxRule.next(waiting, online, working) ?: continue
            when (val out = chat.sendText(session, next.text, next.cid) { path, n -> app.getString(R.string.chat_note_long, n, path) }) {
                is SendOutcome.Sent -> { b.remove(next.id); version++ }
                is SendOutcome.Failed -> when {
                    out.reason == "network" || out.reason == "refused:busy" -> Unit // the same reason again: try in the next round
                    else -> { refused[next.id] = out.reason; version++ } // refused for good (session ended, no hooks ...): shown, not sent again by itself
                }
            }
        }
    }
}
