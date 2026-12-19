package io.harnesscontrol.app.ui

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.chat.KanalFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** How many pictures one message may carry (the picker of the system takes the same number). */
internal const val MAX_PICTURES = 10

/**
 * 0.9.5: a picture that waits in the preview for its sending. [uri] is always a clean file of the app's own folder (no EXIF, no GPS; see [ImageFiles.prepare]);
 * [caption] is its own text. The state of the text lives here and not in the screen: it stays when the user swipes to another picture, turns the phone or edits this one ([withUri]).
 */
class PicDraft(val id: Long, val uri: Uri, val caption: TextFieldState = TextFieldState()) {
    val text: String get() = caption.text.toString()
    fun withUri(u: Uri) = PicDraft(id, u, caption)
}

/** The rules of the preview, as plain functions (no Android classes, so they run in the unit tests). */
object PictureRules {
    /** The service keeps at most this many characters of a caption (`text[:2000]`): the field takes no more, so no text is cut off silently. */
    const val CAPTION_MAX = KanalFiles.CAPTION_MAX

    /** The counter under the field shows from this many characters before the end. */
    const val COUNTER_FROM = CAPTION_MAX - 200

    fun room(have: Int): Int = (MAX_PICTURES - have).coerceAtLeast(0)

    /** The text that stood in the chat field when pictures were added becomes the caption of the first picture: only if it fits whole (else it stays in the field and nothing is lost). */
    fun seedOf(chatText: String): String? = chatText.trim().takeIf { it.isNotEmpty() && it.length <= CAPTION_MAX }

    fun showCounter(length: Int) = length >= COUNTER_FROM

    /** The page that is shown after picture [removed] was taken out: the one that moved up, or the last. */
    fun pageAfterRemove(removed: Int, sizeAfter: Int): Int = removed.coerceAtMost(sizeAfter - 1).coerceAtLeast(0)

    /** The caption as it goes to the service. */
    fun captionOf(text: String): String = text.trim()

    /** RenderEffect (the blur) exists from Android 12; below, the rest of the area is one calm dark colour. */
    fun blurWorks(sdk: Int): Boolean = sdk >= 31

    /** The colour of the picture ([averageArgb]) taken down to about a third of its brightness, opaque: calm enough behind white text and icons. */
    fun backdropColor(averageArgb: Int): Int {
        fun part(shift: Int) = (((averageArgb shr shift) and 0xFF) * 0.33f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (part(16) shl 16) or (part(8) shl 8) or part(0)
    }

    /** The upload order is the order of the preview; each picture carries its own caption. */
    fun uploadPlan(texts: List<String>): List<String> = texts.map(::captionOf)
}

/**
 * The pictures of one message while they wait in the preview: added from the picker, the camera, the clipboard or the keyboard, each with its own text.
 * Every added picture is made clean at once ([ImageFiles.prepare]): later edits of another picture cannot delete its original, and no GPS data ever waits here.
 */
class PictureDrafts {
    val items = mutableStateListOf<PicDraft>()
    var open by mutableStateOf(false)
        private set
    /** Pictures that are being made clean right now. */
    var busy by mutableIntStateOf(0)
        private set
    /** Pictures that could not be read since the preview opened. */
    var failed by mutableIntStateOf(0)
        private set
    private var seed: String? = null // what was moved out of the chat field
    private var seedPending: String? = null
    private var next = 0L
    private var epoch = 0

    /**
     * Adds [uris] (as many as there is room for) and opens the preview. The first batch takes over the text of the chat field ([chatText]) as the caption of its first picture and empties the
     * field through [clearChat]; [cancel] gives it back.
     */
    suspend fun add(ctx: Context, uris: List<Uri>, chatText: String, clearChat: () -> Unit) {
        val take = uris.take(PictureRules.room(items.size + busy))
        if (take.isEmpty()) return
        if (!open) {
            failed = 0
            seed = PictureRules.seedOf(chatText); seedPending = seed
            if (seed != null) clearChat()
        }
        open = true
        val mine = epoch
        busy += take.size
        for (u in take) {
            val clean = withContext(Dispatchers.IO) { ImageFiles.prepare(ctx, u) }
            if (mine != epoch) return // cancelled meanwhile
            busy--
            if (clean == null) failed++ else items.add(PicDraft(next++, clean).also { d -> seedPending?.let { d.caption.setTextAndPlaceCursorAtEnd(it); seedPending = null } })
        }
        if (items.isEmpty() && failed == 0) open = false
    }

    /** Takes picture [index] out; false when it was the last one (the preview is empty then). */
    fun remove(index: Int): Boolean {
        if (index in items.indices) items.removeAt(index)
        return items.isNotEmpty()
    }

    fun replace(index: Int, uri: Uri) { items.getOrNull(index)?.let { items[index] = it.withUri(uri) } }

    /** Closes the preview without sending. Returns the text that was taken out of the chat field, to put it back (null if none). */
    fun cancel(): String? { val s = seed; reset(); return s }

    /** The pictures went out: the preview closes; the text now belongs to them. */
    fun sent() = reset()

    /** Pictures that did not go out come back into the preview, in their order. */
    fun putBack(list: List<PicDraft>) { items.addAll(0, list); open = true }

    private fun reset() { epoch++; items.clear(); busy = 0; failed = 0; open = false; seed = null; seedPending = null }
}

/**
 * Sends the pictures one after the other in the order of the preview, each with its own caption in the same upload (`&text=`), so that picture and text are one message at the receiver.
 * The app takes one transfer at a time: this waits for each to end. Stops at the first picture that did not go out and returns it and all that follow (they are put back into the preview).
 */
suspend fun sendDrafts(vm: AppViewModel, ref: ChatRef, list: List<PicDraft>, captions: List<String>): List<PicDraft> {
    for ((i, d) in list.withIndex()) {
        snapshotFlow { vm.transfer }.first { it == null } // an upload of something else is still running: our call would be ignored
        vm.uploadFile(ref, d.uri, captions.getOrElse(i) { "" }, previewed = true) // the preview is where these pictures come from
        withTimeoutOrNull(10_000) { snapshotFlow { vm.transfer != null || vm.transferMessage != null }.first { it } }
        snapshotFlow { vm.transfer }.first { it == null }
        if (vm.transferMessage != null) return list.drop(i)
    }
    return emptyList()
}
