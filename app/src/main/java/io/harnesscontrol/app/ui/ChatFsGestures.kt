package io.harnesscontrol.app.ui

import android.content.ClipData
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import java.io.File

/**
 * A long press that is only watched: the touch stays with whatever lies below (taps on the text, the swipe to reply, scrolling). Moving more than the touch slop or a second finger ends the watch.
 * Once it fired, the rest of the touch is taken, so that the release does not count as a tap on the text below (that would start reading aloud).
 */
fun Modifier.longPressWatch(key: Any?, onLongPress: () -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val c = ev.changes.firstOrNull { it.id == down.id }
                if (c == null || !c.pressed || ev.changes.size > 1 || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            }
        }
        if (ended == null) {
            onLongPress()
            do { val ev = awaitPointerEvent(PointerEventPass.Initial); ev.changes.forEach { it.consume() } } while (ev.changes.any { it.pressed })
        }
    }
}

/** Enter of a hardware keyboard sends ([keyAction]); everything else, also Shift+Enter, goes on to the field. */
fun Modifier.hardwareEnter(onSend: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    val send = keyAction(KeyInfo(e.type == KeyEventType.KeyDown, e.key == Key.Enter || e.key == Key.NumPadEnter, e.isShiftPressed, e.isCtrlPressed, e.nativeKeyEvent.device?.isVirtual == false)) == KeyAct.SEND
    if (send) onSend()
    send
}

/** A picture pasted or sent by the keyboard (Gboard: screenshot, sticker, GIF): handed over as [onImage], the rest of the content stays with the field. [enabled] false: nothing is taken. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.receiveImage(enabled: Boolean, onImage: (Uri) -> Unit): Modifier = contentReceiver(object : ReceiveContentListener {
    override fun onReceive(transferableContent: TransferableContent): TransferableContent? =
        if (!enabled || !transferableContent.hasMediaType(MediaType.Image)) transferableContent
        else transferableContent.consume { item: ClipData.Item -> item.uri?.let { onImage(it); true } ?: false }
})

/** The picture of the keyboard is only readable while the keyboard's permission lasts: copied into the app's cache at once; the result is what "attach picture" takes. Null if it cannot be read. */
fun cachePasted(ctx: Context, uri: Uri): Uri? = runCatching {
    val dir = File(ctx.cacheDir, "camera").also { it.mkdirs() }
    val f = File(dir, "einfuegen-" + System.currentTimeMillis() + ".img")
    ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
    androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
}.getOrNull()
