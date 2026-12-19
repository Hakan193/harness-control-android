package io.harnesscontrol.app.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.harnesscontrol.app.MainActivity
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.chat.ForwardPlan
import kotlinx.coroutines.flow.first

/** The rules of what the app does with what other apps share into it; no Android classes, so they are tested on the JVM. */
object ShareRules {
    enum class Kind { TEXT, FILES, BOTH, NOTHING }

    /** At most this many files of one share are taken. */
    const val MAX_FILES = 20

    fun kindOf(text: String?, fileCount: Int): Kind = when {
        !text.isNullOrBlank() && fileCount > 0 -> Kind.BOTH
        !text.isNullOrBlank() -> Kind.TEXT
        fileCount > 0 -> Kind.FILES
        else -> Kind.NOTHING
    }

    fun limit(count: Int): Int = count.coerceIn(0, MAX_FILES)

    /** [shared] text after what is already in the input field, separated by a blank line. */
    fun intoDraft(draft: String, shared: String): String = if (draft.isBlank()) shared else draft.trimEnd('\n') + "\n\n" + shared

    private val EXT = mapOf(
        "image/jpeg" to "jpg", "image/png" to "png", "image/gif" to "gif", "image/webp" to "webp", "image/heic" to "heic", "video/mp4" to "mp4", "video/webm" to "webm",
        "text/plain" to "txt", "application/pdf" to "pdf", "application/json" to "json", "text/markdown" to "md",
    )

    /** The name of a shared file: its own if it has a plain one, else "freigabe-<n>" with the ending of its type. A name with a path in it is never taken over. */
    fun fileName(given: String?, mime: String?, index: Int): String {
        val g = given?.trim()
        if (!g.isNullOrEmpty() && '/' !in g && '\\' !in g && !g.startsWith(".") && g.none { it.isISOControl() }) return g
        return "freigabe-${index + 1}" + (EXT[mime?.lowercase()]?.let { ".$it" } ?: "")
    }
}

/**
 * What was shared into the app (by another app, or by "forward" inside it), waiting for the user to pick the chats. The files are not copied here: the pictures are taken into the app's own cache
 * when the preview opens (the permission to read them is short-lived), the other files are read when they are sent. [toApp]: for what was forwarded inside the app, the way on to another app of the phone.
 */
class Shared(val text: String?, val files: List<Uri>, val toApp: (() -> Unit)? = null)

object ShareInbox {
    var pending by mutableStateOf<Shared?>(null)

    /** Text that is to go into the input field of a chat (after "send text to chat"); the chat takes it when it opens. */
    var draft by mutableStateOf<Pair<ChatRef, String>?>(null)

    /** 0.9.2 C (W4): the chat the user picked in the share sheet of the system (a conversation shortcut as share target); the question "which chat?" starts with it chosen, the user still confirms. */
    var target by mutableStateOf<ChatRef?>(null)

    /** 0.9.5: the running flow (choice of chats, preview, sending). Not a state: [ShareInboxHost] reads [pending]; the session lives as long as that is the same object. */
    var session: ShareSession? = null

    /** Something new was shared (or forwarded): it replaces what waited before, whose prepared pictures are thrown away. */
    fun offer(s: Shared, preset: ChatRef? = null) {
        session?.discard()
        session = null
        target = preset
        pending = s
    }

    /** The share is over (sent, or left): the prepared pictures go, the next share starts fresh. */
    fun finish() {
        session?.discard()
        session = null
        pending = null
        target = null
    }
}

/**
 * The target of the system share menu ("Share" in a gallery, a browser, a file manager). It shows nothing itself: it keeps what was shared, brings the app to the front
 * and the app shows the choice of chats (ShareFlowUi.kt). A separate activity so that the app's main screen does not take every shared file for a backup (it reads those).
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val i = intent
        if (i != null && (i.action == Intent.ACTION_SEND || i.action == Intent.ACTION_SEND_MULTIPLE)) {
            val uris = ArrayList<Uri>()
            @Suppress("DEPRECATION")
            if (i.action == Intent.ACTION_SEND) i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris += it }
            else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris += it }
            val clip = i.clipData
            if (uris.isEmpty() && clip != null) for (k in 0 until clip.itemCount) clip.getItemAt(k).uri?.let { uris += it }
            val text = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(MAX_TEXT)
            val files = uris.filter { it.scheme == "content" }.take(ShareRules.MAX_FILES) // a file:// address would read any file of the app's own folders
            if (ShareRules.kindOf(text, files.size) != ShareRules.Kind.NOTHING) {
                ShareInbox.offer(Shared(text, files), io.harnesscontrol.app.chat.ConversationLinks.shareTarget(i))
                val front = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP) // NEW_TASK: into the app's own task, not into the (task-less) one of this activity
                try {
                    // hand the read permission on to the main screen, whose task stays when this one ends
                    startActivity(Intent(front).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).also { out -> if (files.isNotEmpty()) { out.clipData = android.content.ClipData.newRawUri("share", files[0]).also { c -> files.drop(1).forEach { f -> c.addItem(android.content.ClipData.Item(f)) } } } })
                } catch (_: SecurityException) {
                    startActivity(front) // the sender gave no grant to pass on (a test tool): the app's own access is all there is
                }
            }
        }
        finish()
    }

    private companion object { const val MAX_TEXT = 200_000 }
}

/** 0.9.5: forwarding inside the app opens the same choice of chats as a share from another app (several chats, preview for pictures). The files of the messages are fetched first. */
suspend fun forwardInApp(ctx: android.content.Context, vm: AppViewModel, ref: ChatRef, plan: ForwardPlan) {
    val files = plan.files.mapNotNull { att -> vm.fileOf(ref, att) }
    val uris = files.map { androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", it) }
    ShareInbox.offer(Shared(plan.text.takeIf { it.isNotBlank() }, uris, toApp = { shareToOtherApp(ctx, plan, uris) }))
}

/** The way on to another app of the phone (the chooser of the system), for what was forwarded inside the app. */
fun shareToOtherApp(ctx: android.content.Context, plan: ForwardPlan, uris: List<Uri>) {
    val list = ArrayList(uris)
    val send = Intent(if (list.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND)
    if (plan.text.isNotBlank()) send.putExtra(Intent.EXTRA_TEXT, plan.text)
    when {
        list.size > 1 -> { send.type = "*/*"; send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, list) }
        list.size == 1 -> { send.type = plan.files.firstOrNull { it.mime != null }?.mime ?: "*/*"; send.putExtra(Intent.EXTRA_STREAM, list[0]) }
        else -> send.type = "text/plain"
    }
    if (list.isNotEmpty()) send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * Sends one file and waits until it is out (the app takes one transfer at a time: waits for a running one first, then for this one).
 * [Step.Ok]: it went out. [Step.Failed]: refused or not sent, the reason as a text for the screen. [Step.Maybe]: the answer did not come ("network"), the file may have arrived.
 * [previewed]: the file is a picture that went through the preview (the others are not pictures, see [PictureGate]).
 */
suspend fun uploadOne(vm: AppViewModel, ref: ChatRef, uri: Uri, caption: String, previewed: Boolean, cid: String? = null): Step {
    androidx.compose.runtime.snapshotFlow { vm.transfer }.first { it == null }
    vm.transferMessage = null
    vm.uploadFile(ref, uri, caption, previewed, cid)
    kotlinx.coroutines.withTimeoutOrNull(10_000) { androidx.compose.runtime.snapshotFlow { vm.transfer != null || vm.transferReason != null }.first { it } }
    androidx.compose.runtime.snapshotFlow { vm.transfer }.first { it == null }
    val reason = vm.transferReason
    val text = vm.transferMessage.orEmpty()
    vm.transferMessage = null // it is told here, not once more in the chat
    return when (reason) {
        "ok" -> Step.Ok
        null, "network" -> Step.Maybe(text.ifEmpty { "network" }) // it ended without word (or the answer was lost): do not guess
        "network_safe" -> Step.Failed(text.ifEmpty { "network" }) // lost, but the service tells a repeat by the id (0.9.5): sending it again cannot make it arrive twice
        else -> Step.Failed(text.ifEmpty { reason })
    }
}
