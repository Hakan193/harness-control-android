package io.harnesscontrol.app.core

/** the three static launcher shortcuts (res/xml/shortcuts.xml); [id] is also the value of the intent extra [EXTRA]. */
enum class Shortcut(val id: String) {
    NEW_CHAT("new_chat"), LAST_CHAT("last_chat"), TERMINAL("terminal");

    companion object {
        const val EXTRA = "hc_shortcut"
        fun of(id: String?): Shortcut? = entries.firstOrNull { it.id == id }
    }
}

enum class ShortcutGo { NEW_CHAT, LAST_CHAT, CHAT_LIST, TERMINAL, SERVER_LIST }

/** Where a shortcut leads: "last chat" without a known one leads to the list, "terminal" without an open session to the servers (where one is opened). */
fun shortcutGo(s: Shortcut, lastChatKnown: Boolean, terminalLive: Boolean): ShortcutGo = when (s) {
    Shortcut.NEW_CHAT -> ShortcutGo.NEW_CHAT
    Shortcut.LAST_CHAT -> if (lastChatKnown) ShortcutGo.LAST_CHAT else ShortcutGo.CHAT_LIST
    Shortcut.TERMINAL -> if (terminalLive) ShortcutGo.TERMINAL else ShortcutGo.SERVER_LIST
}
