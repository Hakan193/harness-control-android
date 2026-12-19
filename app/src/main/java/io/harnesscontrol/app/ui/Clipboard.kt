package io.harnesscontrol.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle

/** The clipboard as [SensitiveClip] needs it (a fake in the tests). */
interface ClipSink {
    fun put(label: String, text: String, sensitive: Boolean)

    /** True if what is on the clipboard is what we put there, or if it cannot be told (Android hides the clipboard from apps in the background): then it is wiped. */
    fun isOurs(label: String): Boolean
    fun clear()
}

/** A value for the clipboard that is marked "sensitive" (no preview in the system) and wiped after [delayMs], or when the lock closes, whichever is first. */
class SensitiveClip(private val sink: ClipSink, private val delayMs: Long = 30_000L, private val postDelayed: (Long, () -> Unit) -> Unit) {
    private var generation = 0

    fun copy(text: String) {
        val g = ++generation
        sink.put(LABEL, text, true)
        postDelayed(delayMs) { if (g == generation) clearNow() }
    }

    fun clearNow() {
        generation++
        if (sink.isOurs(LABEL)) sink.clear()
    }

    companion object {
        const val LABEL = "hc-secret"
        const val DELAY_MS = 30_000L
    }
}

class AndroidClipSink(ctx: Context) : ClipSink {
    private val cm = ctx.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    override fun put(label: String, text: String, sensitive: Boolean) {
        val clip = ClipData.newPlainText(label, text)
        // the key name is android.content.ClipDescription.EXTRA_IS_SENSITIVE (API 33); older systems ignore the extra
        if (sensitive) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        cm.setPrimaryClip(clip)
    }

    override fun isOurs(label: String): Boolean {
        val d = try { cm.primaryClipDescription } catch (_: SecurityException) { null }
        return d == null || d.label?.toString() == label
    }

    override fun clear() {
        if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
    }
}

/** The one place that puts secrets on the clipboard. Set up by the activity. */
object Clipboard {
    private var clip: SensitiveClip? = null

    fun init(ctx: Context) {
        if (clip == null) {
            val h = Handler(Looper.getMainLooper())
            clip = SensitiveClip(AndroidClipSink(ctx)) { ms, r -> h.postDelayed(r, ms) }
        }
    }

    /** Copies [text], marked sensitive; it is wiped after 30 seconds or when the lock closes. */
    fun copySensitive(text: String) { clip?.copy(text) }

    fun clearNow() { clip?.clearNow() }
}
