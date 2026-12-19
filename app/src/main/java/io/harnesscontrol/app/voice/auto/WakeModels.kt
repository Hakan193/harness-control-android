package io.harnesscontrol.app.voice.auto

import io.harnesscontrol.app.voice.VoiceLang
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** A speech model for the offline wake word. Vosk "small" models: Apache-2.0 (alphacephei.com/vosk/models). [sha256] is checked after the download; [top] is the folder inside the zip. */
class WakeModel(val url: String, val sha256: String, val top: String, val megabytes: Int)

val WAKE_MODELS: Map<VoiceLang, WakeModel> = mapOf(
    VoiceLang.DE to WakeModel("https://alphacephei.com/vosk/models/vosk-model-small-de-0.15.zip", "b7e53c90b1f0a38456f4cd62b366ecd58803cd97cd42b06438e2c131713d5e43", "vosk-model-small-de-0.15", 45),
    VoiceLang.EN to WakeModel("https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip", "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498", "vosk-model-small-en-us-0.15", 40),
)

enum class ModelResult { OK, NETWORK, CHECKSUM, BROKEN }

/**
 * The speech models of the wake word, in [root] (private folder of the app). The sound never leaves the phone; the only network use is this one download, started by the
 * user ("Load the wake word model"), over HTTPS, checked against a fixed checksum, unpacked into a temporary folder and moved into place only when complete.
 */
class WakeModels(private val root: File, private val catalog: Map<VoiceLang, WakeModel> = WAKE_MODELS, private val open: (String) -> InputStream = { URL(it).openConnection().apply { connectTimeout = 15_000; readTimeout = 30_000 }.getInputStream() }) {
    private fun target(lang: VoiceLang) = File(root, "vosk-" + lang.name.lowercase())

    /** The folder of the model if it is complete. */
    fun dir(lang: VoiceLang): File? = target(lang).takeIf { File(it, "am/final.mdl").isFile }

    fun install(lang: VoiceLang, onBytes: (Long) -> Unit = {}): ModelResult {
        val m = catalog[lang] ?: return ModelResult.BROKEN
        root.mkdirs()
        val zip = File(root, ".load-" + lang.name + ".zip"); val tmp = File(root, ".load-" + lang.name)
        try {
            val md = MessageDigest.getInstance("SHA-256")
            try {
                DigestInputStream(open(m.url), md).use { inp -> zip.outputStream().use { out -> val buf = ByteArray(64 * 1024); var total = 0L; while (true) { val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n); total += n; onBytes(total) } } }
            } catch (_: java.io.IOException) { return ModelResult.NETWORK }
            if (md.digest().joinToString("") { "%02x".format(it) } != m.sha256) return ModelResult.CHECKSUM
            tmp.deleteRecursively(); tmp.mkdirs()
            if (!unpack(zip, tmp, m.top)) return ModelResult.BROKEN
            if (!File(tmp, "am/final.mdl").isFile) return ModelResult.BROKEN
            target(lang).deleteRecursively()
            return if (tmp.renameTo(target(lang))) ModelResult.OK else ModelResult.BROKEN
        } finally { zip.delete(); tmp.deleteRecursively() }
    }

    /** Only entries inside [top]; a name that leads out of the folder ends everything. */
    private fun unpack(zip: File, into: File, top: String): Boolean {
        val base = into.canonicalFile
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.name.startsWith("$top/")) continue
                val f = File(base, e.name.removePrefix("$top/")).canonicalFile
                if (f != base && !f.path.startsWith(base.path + File.separator)) return false
                if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); f.outputStream().use { z.copyTo(it) } }
            }
        }
        return true
    }
}
