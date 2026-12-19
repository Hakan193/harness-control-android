package io.harnesscontrol.app.ui

import android.content.Context
import io.harnesscontrol.app.chat.ChatRef

/** Feinschliff 24: the chat opened last, kept as one line "server|session" so that the quick settings tile can open it. */
fun lastChatEncode(ref: ChatRef): String = ref.serverId + "|" + ref.session

/** The server id has no bar; the session may (the first bar splits). Empty or damaged: no chat, the tile opens the list. */
fun lastChatDecode(s: String?): ChatRef? {
    val i = s?.indexOf('|') ?: return null
    if (i <= 0) return null
    val server = s.substring(0, i).trim(); val session = s.substring(i + 1).trim()
    return if (server.isNotEmpty() && session.isNotEmpty()) ChatRef(server, session) else null
}

object LastChat {
    private const val FILE = "hc_last_chat"
    private const val KEY = "last"
    fun save(ctx: Context, ref: ChatRef) { ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, lastChatEncode(ref)).apply() }
    fun load(ctx: Context): ChatRef? = lastChatDecode(ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null))
}
