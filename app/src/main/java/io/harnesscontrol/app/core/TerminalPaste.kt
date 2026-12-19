package io.harnesscontrol.app.core

/** what a tap on "Paste" hands to the terminal. */
object TerminalPaste {
    const val MAX = 100_000

    /** Null if there is nothing worth pasting (nothing on the clipboard, or only blanks). Windows line ends become plain ones, null characters go, a huge text is cut at [MAX]. */
    fun prepare(clip: CharSequence?): String? {
        val t = clip?.toString()?.replace("\u0000", "")?.replace("\r\n", "\n") ?: return null
        return if (t.isBlank()) null else t.take(MAX)
    }
}
