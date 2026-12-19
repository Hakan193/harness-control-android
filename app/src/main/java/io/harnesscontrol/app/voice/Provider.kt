package io.harnesscontrol.app.voice

import io.harnesscontrol.app.keys.TextStore
import org.json.JSONArray
import org.json.JSONObject

/** What a provider profile is used for. */
enum class Purpose { DICTATION, SPEECH }

/** OPENAI_COMPAT: the OpenAI scheme (Groq, OpenAI, local servers); ELEVENLABS: its own scheme. Dictation knows only the first. */
enum class ProviderType { OPENAI_COMPAT, ELEVENLABS }

/** One provider the user set up. The API key is not part of it: it sits sealed in [io.harnesscontrol.app.keys.ServiceKeys] under [keyName]. */
data class Profile(val id: String, val name: String, val type: ProviderType, val baseUrl: String, val model: String, val voice: String = "")

/** Ready-made choices for the base URL. */
data class Preset(val name: String, val type: ProviderType, val baseUrl: String, val dictModel: String, val speechModel: String, val voice: String)

object Presets {
    /** The speech models of Groq change; left empty, the user picks one from the list of the provider. */
    val all: List<Preset> = listOf(
        Preset("Groq", ProviderType.OPENAI_COMPAT, "https://api.groq.com/openai/v1", "whisper-large-v3-turbo", "", ""),
        Preset("OpenAI", ProviderType.OPENAI_COMPAT, "https://api.openai.com/v1", "whisper-1", "gpt-4o-mini-tts", "alloy"),
        Preset("ElevenLabs", ProviderType.ELEVENLABS, "https://api.elevenlabs.io/v1", "", "eleven_multilingual_v2", "21m00Tcm4TlvDq8ikWAM"),
    )
}

fun keyName(purpose: Purpose, id: String): String = purpose.name.lowercase() + ":" + id

enum class UrlCheck { OK, NOT_HTTPS, INVALID }

private val OWN_PHONE = setOf("localhost", "127.0.0.1") // exactly the ones network_security_config lets through in clear text (ProviderCleartextTest)

/** Only HTTPS (the app allows no plain traffic), except to this phone itself. */
fun checkBaseUrl(url: String): UrlCheck {
    val u = try { java.net.URI(url.trim()) } catch (_: java.net.URISyntaxException) { return UrlCheck.INVALID }
    val host = u.host?.lowercase()
    if (host.isNullOrEmpty() || u.userInfo != null || u.scheme?.lowercase() !in setOf("http", "https")) return UrlCheck.INVALID
    return if (u.scheme.lowercase() == "https" || host in OWN_PHONE) UrlCheck.OK else UrlCheck.NOT_HTTPS
}

private val CLOUD_HOSTS = Presets.all.mapNotNull { runCatching { java.net.URI(it.baseUrl).host }.getOrNull() }.toSet()

/** Cloud services of the presets want a key; an own server may run without one. */
fun needsKey(p: Profile): Boolean = p.type == ProviderType.ELEVENLABS || runCatching { java.net.URI(p.baseUrl.trim()).host?.lowercase() }.getOrNull() in CLOUD_HOSTS

/** Can the profile be used now: URL and model set, and a key where one is needed. */
fun usable(p: Profile, hasKey: Boolean): Boolean = checkBaseUrl(p.baseUrl) == UrlCheck.OK && p.model.isNotBlank() && (hasKey || !needsKey(p))

/** The profiles of one purpose and which one is in use (none: the phone's own recognizer / voice). */
class Profiles(private val store: TextStore, private val purpose: Purpose) {
    private val listName = "profiles_" + purpose.name.lowercase()
    private val activeName = "active_" + purpose.name.lowercase()

    fun all(): List<Profile> = try {
        val a = JSONArray(store.get(listName) ?: "[]")
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Profile(it.getString("id"), it.getString("name"), ProviderType.valueOf(it.getString("type")), it.getString("url"), it.getString("model"), it.optString("voice")) } }
    } catch (_: Exception) { emptyList() }

    fun save(p: Profile) {
        val list = all().let { l -> if (l.any { it.id == p.id }) l.map { if (it.id == p.id) p else it } else l + p }
        write(list)
    }

    fun remove(id: String) { write(all().filter { it.id != id }); if (activeId == id) activeId = null }

    var activeId: String?
        get() = store.get(activeName)
        set(v) { if (v == null) store.remove(activeName) else store.put(activeName, v) }

    fun active(): Profile? = activeId?.let { id -> all().firstOrNull { it.id == id } }

    private fun write(list: List<Profile>) {
        val a = JSONArray()
        for (p in list) a.put(JSONObject().put("id", p.id).put("name", p.name).put("type", p.type.name).put("url", p.baseUrl).put("model", p.model).put("voice", p.voice))
        store.put(listName, a.toString())
    }
}
