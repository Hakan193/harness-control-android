package io.harnesscontrol.app.chat

/** What is handed to the share menu for a selection of messages: one [text] and the [files] (pictures and files of the channel; those are fetched first). */
class ForwardPlan(val text: String, val files: List<Attachment>)

/** The selected messages in the order of time; a message with a file contributes the file, not its caption line. [nameOf] says who wrote a message. */
fun forwardPlan(items: List<TextItem>, nameOf: (TextItem) -> String): ForwardPlan {
    val sorted = items.sortedBy { it.ts }
    return ForwardPlan(
        sorted.filter { it.attachment == null }.joinToString("\n\n") { nameOf(it) + ": " + it.text },
        sorted.mapNotNull { it.attachment }.filter { it.fileId != null },
    )
}
