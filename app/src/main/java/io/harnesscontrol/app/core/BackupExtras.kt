package io.harnesscontrol.app.core

import io.harnesscontrol.app.voice.Profile
import io.harnesscontrol.app.voice.ProviderType
import io.harnesscontrol.app.voice.Purpose
import io.harnesscontrol.app.voice.VoiceLang
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/** Name, short text and picture of a bot (or of the owner) as the phone knows them. [key] is a [chatKey] (empty for the owner). */
class BackupProfile(val key: String, val name: String, val description: String?, val picture: ByteArray?)

/** A speech provider profile of one [purpose]; [active]: the one in use. The API key is never here: it travels only inside the sealed vault block. */
class BackupProvider(val purpose: Purpose, val profile: Profile, val active: Boolean)

/** One entry of the vault in a backup (only inside the sealed block). */
class VaultItem(val name: String, val note: String, val value: String)

/** What the sealed vault block holds: the vault entries and the API keys of the speech providers (name -> key). */
class VaultContent(val entries: List<VaultItem>, val serviceKeys: Map<String, String>)

/**
 * What a backup of version 6 carries besides servers and chats: pinned chats, names and pictures of bots, the chat backgrounds (with their pictures),
 * the speech providers (without keys), the settings of the lock and the voice, and the sealed [vault]. Everything here is plain in the file except [vault], which has its own password.
 */
class BackupExtras(
    val pinned: List<String> = emptyList(),
    val instances: List<BackupProfile> = emptyList(),
    val me: BackupProfile? = null,
    val bgGeneral: ChatBg? = null,
    val bgOwn: Map<String, ChatBg> = emptyMap(),
    val bgImages: Map<String, ByteArray> = emptyMap(),
    val providers: List<BackupProvider> = emptyList(),
    val settings: Map<String, Any> = emptyMap(),
    val vault: JSONObject? = null,
) {
    private val b64 = Base64.getEncoder()

    private fun profileJson(p: BackupProfile) = JSONObject().put("key", p.key).put("name", p.name).put("d", p.description ?: JSONObject.NULL).put("p", p.picture?.let(b64::encodeToString) ?: JSONObject.NULL)

    fun toJson(): JSONObject = JSONObject()
        .put("pinned", JSONArray(pinned))
        .put("instances", JSONArray().also { a -> instances.forEach { a.put(profileJson(it)) } })
        .put("me", me?.let(::profileJson) ?: JSONObject.NULL)
        .put("bgGeneral", bgGeneral?.toJson() ?: JSONObject.NULL)
        .put("bgOwn", JSONObject().also { o -> bgOwn.forEach { (k, v) -> o.put(k, v.toJson()) } })
        .put("bgImages", JSONObject().also { o -> bgImages.forEach { (k, v) -> o.put(k, b64.encodeToString(v)) } })
        .put("providers", JSONArray().also { a -> providers.forEach { a.put(JSONObject().put("purpose", it.purpose.name).put("id", it.profile.id).put("name", it.profile.name).put("type", it.profile.type.name).put("url", it.profile.baseUrl).put("model", it.profile.model).put("voice", it.profile.voice).put("active", it.active)) } })
        .put("settings", JSONObject().also { o -> settings.forEach { (k, v) -> o.put(k, v) } })
        .put("vault", vault ?: JSONObject.NULL)

    companion object {
        private val unb64 = Base64.getDecoder()

        private fun profile(o: JSONObject) = BackupProfile(o.getString("key"), o.getString("name"), o.optString("d").takeIf { it.isNotEmpty() && !o.isNull("d") }, if (o.isNull("p")) null else unb64.decode(o.getString("p")))

        /** An older file (no "extras") reads as an empty one. A damaged part reads as missing, never as an error: the rest of the backup still opens. */
        fun fromJson(o: JSONObject?): BackupExtras {
            o ?: return BackupExtras()
            fun <T> part(block: () -> T): T? = try { block() } catch (_: Exception) { null }
            fun arr(k: String) = o.optJSONArray(k) ?: JSONArray()
            return BackupExtras(
                pinned = part { (0 until arr("pinned").length()).map { arr("pinned").getString(it) } }.orEmpty(),
                instances = part { (0 until arr("instances").length()).map { profile(arr("instances").getJSONObject(it)) } }.orEmpty(),
                me = part { o.optJSONObject("me")?.let(::profile) },
                bgGeneral = part { o.optJSONObject("bgGeneral")?.let { ChatBg.fromJson(it) } },
                bgOwn = part { o.optJSONObject("bgOwn")?.let { b -> b.keys().asSequence().mapNotNull { k -> ChatBg.fromJson(b.getJSONObject(k))?.let { k to it } }.toMap() } }.orEmpty(),
                bgImages = part { o.optJSONObject("bgImages")?.let { b -> b.keys().asSequence().associateWith { unb64.decode(b.getString(it)) } } }.orEmpty(),
                providers = part { (0 until arr("providers").length()).map { arr("providers").getJSONObject(it).let { p -> BackupProvider(Purpose.valueOf(p.getString("purpose")), Profile(p.getString("id"), p.getString("name"), ProviderType.valueOf(p.getString("type")), p.getString("url"), p.getString("model"), p.optString("voice")), p.optBoolean("active")) } } }.orEmpty(),
                settings = part { BackupSettings.clean(o.optJSONObject("settings")) }.orEmpty(),
                vault = o.optJSONObject("vault"),
            )
        }
    }
}

/**
 * The settings a backup takes along, as "file.key" -> value. A fixed list: a file from outside can never set anything else. [clean] keeps only listed keys with the right type.
 * The lock settings are applied through the lock itself, not written blindly (see AppViewModel).
 */
object BackupSettings {
    private enum class Kind { TEXT, FLAG, SWITCH, VIEW }

    private val LISTED: Map<String, Kind> = buildMap {
        put("hc_lock.lock_after", Kind.TEXT); put("hc_lock.lock_app", Kind.FLAG); put("hc_lock.lock_credential", Kind.FLAG)
        put("hc.voice_dict_lang", Kind.TEXT); put("hc.voice_speak_lang", Kind.TEXT); put("hc.voice_offline", Kind.FLAG)
        put("hc.auto_send", Kind.TEXT); put("hc.auto_wake", Kind.TEXT); put("hc.auto_voice_stop", Kind.FLAG); put("hc.wake_aec", Kind.FLAG)
        put("hc.voice_rate", Kind.TEXT); put("hc.display_theme_choice", Kind.TEXT); put("hc.display_hide_preview", Kind.TEXT); put("hc.display_terminal_font", Kind.TEXT); put("hc.display_clock_strength", Kind.TEXT) // reading speed, look, preview, terminal font
        VoiceLang.entries.forEach { put("hc.voice_tts_" + it.tag, Kind.TEXT) }
        Funktionen.alle.forEach { put("hc." + FunktionSchalterA.prefKey(it.first), Kind.SWITCH) } // 0.9.5: the switches of the page "Funktionen" ("fn_<key>" = "1" / "0" in the file "hc"); a switch that was never touched is not in the file and stays at its factory value
        io.harnesscontrol.app.chat.MediaViewRules.prefKeys.forEach { put("hc." + it, Kind.VIEW) } // 0.9.5: the view (big tiles, small tiles, list) of the media page per tab
    }

    val keys: Set<String> get() = LISTED.keys

    /** [all]: "file" -> everything that file holds. Returns the listed keys that are set, with their values. */
    fun collect(all: (String) -> Map<String, *>): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for (full in LISTED.keys) { val (file, key) = full.split('.', limit = 2); all(file)[key]?.let { v -> if (matches(LISTED.getValue(full), v)) out[full] = v } }
        return out
    }

    fun clean(o: JSONObject?): Map<String, Any> {
        o ?: return emptyMap()
        val out = LinkedHashMap<String, Any>()
        for (full in o.keys()) { val kind = LISTED[full] ?: continue; val v = o.opt(full) ?: continue; if (matches(kind, v)) out[full] = v }
        return out
    }

    /** Pictures of the backgrounds go into the file in this order until [limit] bytes are reached; a picture that does not fit is left out. */
    fun capImages(images: Map<String, ByteArray>, limit: Int): Map<String, ByteArray> {
        var used = 0
        return images.filter { (_, v) -> (used + v.size <= limit).also { if (it) used += v.size } }
    }

    private val IMAGE_NAME = Regex("""bg_(all|[0-9a-f]{16})\.jpg""")

    /** Only the file names [ChatBgStore.imageName] makes: a file from outside must not write anywhere else. */
    fun isImageName(name: String) = IMAGE_NAME.matches(name)

    private fun matches(k: Kind, v: Any) = when (k) { Kind.TEXT -> v is String; Kind.FLAG -> v is Boolean; Kind.SWITCH -> v == "1" || v == "0"; Kind.VIEW -> io.harnesscontrol.app.chat.MediaViewRules.isValid(v) }

    /** The name in the preferences file "hc" for a listed backup key that is a switch ("hc.fn_<key>") or a media view ("hc.media_view_<tab>"), else null. */
    fun prefOf(backupKey: String): String? = backupKey.removePrefix("hc.").takeIf { (backupKey.startsWith("hc.fn_") || backupKey.startsWith("hc.media_view_")) && backupKey in LISTED }
}
