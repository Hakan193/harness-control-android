package io.harnesscontrol.app.voice

import io.harnesscontrol.app.core.BackupProvider

/** What the backup takes from the voice settings and gives back. The API keys are separate: they only travel inside the sealed vault block. */
fun VoiceHub.backupProviders(): List<BackupProvider> =
    Purpose.entries.flatMap { p -> store(p).all().map { BackupProvider(p, it, store(p).activeId == it.id) } }

/** Profiles are added or replaced by id; the one in use changes only where the phone has none yet. */
fun VoiceHub.restoreProviders(list: List<BackupProvider>) {
    for (b in list) { store(b.purpose).save(b.profile); if (b.active && store(b.purpose).activeId == null) store(b.purpose).activeId = b.profile.id }
    refresh()
}

/** name -> key of every provider profile that has one saved. */
fun VoiceHub.backupServiceKeys(): Map<String, String> =
    Purpose.entries.flatMap { p -> store(p).all().mapNotNull { pr -> keyName(p, pr.id).let { n -> keys.load(n)?.let { n to it } } } }.toMap()

fun VoiceHub.restoreServiceKeys(map: Map<String, String>) {
    for ((n, v) in map) if (v.isNotBlank() && Purpose.entries.any { n.startsWith(it.name.lowercase() + ":") }) keys.save(n, v)
    refresh()
}

/** One listed setting of the file ("hc.voice_dict_lang" ...), through the same functions as the dialog so that the screen follows. Returns false if the key is not a voice setting. */
fun VoiceHub.restoreSetting(key: String, value: Any): Boolean {
    when {
        key == "hc.voice_dict_lang" -> VoiceLang.ofTag(value as? String)?.let(::chooseDictLang)
        key == "hc.voice_speak_lang" -> VoiceLang.ofTag(value as? String)?.let(::chooseSpeakLang)
        key == "hc.voice_rate" -> chooseRate(SpeechRate.fromStore(value as? String))
        key == "hc.voice_offline" -> chooseOffline(value as? Boolean ?: return true)
        key == "hc.auto_send" -> chooseSendWord(value as? String ?: return true)
        key == "hc.auto_wake" -> chooseWakeWord(value as? String ?: return true)
        key == "hc.auto_voice_stop" -> chooseVoiceStop(value as? Boolean ?: return true)
        key == "hc.wake_aec" -> chooseWakeAec(value as? Boolean ?: return true)
        key.startsWith("hc.voice_tts_") -> VoiceLang.ofTag(key.removePrefix("hc.voice_tts_"))?.let { chooseVoice(it, value as? String) }
        else -> return false
    }
    return true
}
