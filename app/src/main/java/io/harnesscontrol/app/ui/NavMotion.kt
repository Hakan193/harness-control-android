package io.harnesscontrol.app.ui

/** 0.9.2 F3: the motion between the screens (principle of slopus/happy NavMotion.kt, MIT: new page pushes in, the old one moves a quarter away; Back brings the old one back from 48 dp left of its place). */
const val NAV_MS = 250 // 0.9.5 Aussehen: was 400
const val PARALLAX_DP = 48
const val PUSH_AWAY = 0.26f // the page below moves this share of the width while a new one covers it

/** Identity of a screen for the motion: two [Screen] objects of the same page (a chat opened twice) are one page. */
data class NavKey(val kind: String, val id: String = "")

fun navKeyOf(s: Screen): NavKey = when (s) {
    is Screen.Chat -> NavKey("chat", s.ref.serverId + "|" + s.ref.session)
    is Screen.Edit -> NavKey("edit", s.server?.id.orEmpty())
    is Screen.Sessions -> NavKey("sessions", s.serverId)
    is Screen.NewSession -> NavKey("newsession", s.serverId)
    is Screen.Changes -> NavKey("changes", s.serverId + "|" + s.folder)
    is Screen.Preview -> NavKey("preview", s.ref.serverId + "|" + s.ref.session + "|" + s.port)
    Screen.List -> NavKey("list")
    Screen.Keys -> NavKey("keys")
    Screen.Backup -> NavKey("backup")
    Screen.Settings -> NavKey("settings")
    Screen.Terminal -> NavKey("terminal")
    Screen.Chats -> NavKey("chats")
    Screen.Share -> NavKey("share")
    Screen.InviteCreate -> NavKey("invitecreate")
    Screen.Scan -> NavKey("scan")
}

/** How deep a page lies in the app: the chat list is the ground, what opens from it is 1, what opens from that 2. */
fun navDepth(k: NavKey): Int = when (k.kind) {
    "chats" -> 0
    "edit", "backup", "keys", "terminal", "newsession", "changes", "preview", "invitecreate", "scan" -> 2
    else -> 1 // chat, settings, list, share, sessions
}

enum class NavDirection { PUSH, POP, FADE }

fun navDirection(from: NavKey, to: NavKey): NavDirection = when {
    navDepth(to) > navDepth(from) -> NavDirection.PUSH
    navDepth(to) < navDepth(from) -> NavDirection.POP
    else -> NavDirection.FADE
}

/** The page that Back leads to from [s]; null: the page has its own Back (or leaves the app). */
fun backTarget(s: Screen): Screen? = when (s) {
    is Screen.Chat, Screen.Settings, Screen.List, Screen.Share -> Screen.Chats
    is Screen.Edit, Screen.Backup, Screen.Keys -> Screen.List
    else -> null
}
