package io.harnesscontrol.app.core

import org.json.JSONObject
import java.io.File

/** What is behind the messages of a chat. CLOCK and GRADIENT move slowly (and stand still when the app is in the background). */
enum class BgKind { CLOCK, GRADIENT, SOLID, PATTERN, IMAGE }

/** The looks of the clock background. GOLD (the standard) and COPPER have the working movement; MINIMAL and CLASSIC have none. */
enum class ClockTheme { GOLD, COPPER, MINIMAL, CLASSIC;
    val hasMovement get() = this == GOLD || this == COPPER
    val light get() = this == CLASSIC
}

/** [color] (ARGB) for SOLID and PATTERN; [pattern] 0..[PATTERNS]-1 for PATTERN; [digital]: the clock also shows the time as digits (off as standard: it disturbs the look of the dial). The picture of IMAGE is a file of the app, see [ChatBgStore.imageName]. */
data class ChatBg(val kind: BgKind = BgKind.CLOCK, val color: Int = SWATCHES[0], val pattern: Int = 0, val digital: Boolean = false, val clock: ClockTheme = ClockTheme.GOLD) {
    fun toJson(): JSONObject = JSONObject().put("kind", kind.name).put("color", color).put("pattern", pattern).put("digital", digital).put("clock", clock.name)

    /** True if light text on it reads best: the clock and the gradient are dark, a picture is dimmed, a colour by its brightness. */
    val dark: Boolean get() = when (kind) { BgKind.CLOCK -> !clock.light; BgKind.GRADIENT, BgKind.IMAGE -> true; BgKind.SOLID, BgKind.PATTERN -> luminance(color) < 0.45 }

    companion object {
        const val PATTERNS = 4

        /** How opaque the bubbles of a chat are: below 1 the background (the clock) shows through. The text on them must keep 4.5:1, see ChatBubbleContrastTest. */
        const val BUBBLE_ALPHA = ThemaWerte.BLASE_DECKKRAFT

        /** The colours to choose from: dark and light ones of the palette's family. */
        val SWATCHES = listOf(0xFF161513.toInt(), 0xFF2B2622.toInt(), 0xFF1F2A33.toInt(), 0xFF24301F.toInt(), 0xFFEDE6D8.toInt(), 0xFFDCCBB0.toInt(), 0xFFC9D6DF.toInt(), 0xFFD5E0C9.toInt())

        fun fromJson(o: JSONObject): ChatBg? = try {
            ChatBg(BgKind.valueOf(o.getString("kind")), o.optInt("color", SWATCHES[0]), o.optInt("pattern", 0).coerceIn(0, PATTERNS - 1), o.optBoolean("digital", false), runCatching { ClockTheme.valueOf(o.optString("clock")) }.getOrDefault(ClockTheme.GOLD))
        } catch (_: Exception) { null }

        /** 0.0 black to 1.0 white, by the usual weights of red, green and blue. */
        fun luminance(argb: Int): Double {
            val r = (argb shr 16 and 0xFF) / 255.0; val g = (argb shr 8 and 0xFF) / 255.0; val b = (argb and 0xFF) / 255.0
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
    }
}

/**
 * The background for all chats and the ones chosen for single chats. A file with garbage is read as "nothing chosen" (the clock). A chat without its
 * own choice follows the general one.
 */
class ChatBgStore(private val file: File) {
    private var general = ChatBg()
    private val own = LinkedHashMap<String, ChatBg>()

    init {
        try {
            val o = JSONObject(file.readText())
            ChatBg.fromJson(o.getJSONObject("general"))?.let { general = it }
            val c = o.optJSONObject("chats")
            c?.keys()?.forEach { k -> ChatBg.fromJson(c.getJSONObject(k))?.let { own[k] = it } }
        } catch (_: Exception) { }
    }

    @Synchronized fun general() = general
    @Synchronized fun hasOwn(chat: String) = chat in own
    @Synchronized fun allOwn(): Map<String, ChatBg> = own.toMap()
    @Synchronized fun of(chat: String) = own[chat] ?: general

    @Synchronized fun setGeneral(bg: ChatBg) { general = bg; save() }

    /** null: the chat follows the general background again. */
    @Synchronized fun setOwn(chat: String, bg: ChatBg?) { if (bg == null) own.remove(chat) else own[chat] = bg; save() }

    private fun save() {
        val c = JSONObject(); own.forEach { (k, v) -> c.put(k, v.toJson()) }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONObject().put("general", general.toJson()).put("chats", c).toString())
        tmp.renameTo(file)
    }

    companion object {
        /** File name of the picture of a background: one for all chats, one per chat (the key is hashed: it has characters a file name must not have). */
        fun imageName(chat: String?): String = if (chat == null) "bg_all.jpg" else "bg_" + java.security.MessageDigest.getInstance("SHA-256").digest(chat.toByteArray()).take(8).joinToString("") { "%02x".format(it) } + ".jpg"
    }
}
