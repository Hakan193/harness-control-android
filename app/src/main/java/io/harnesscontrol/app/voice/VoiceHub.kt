package io.harnesscontrol.app.voice

import android.app.Application
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import android.media.AudioManager
import android.media.ToneGenerator
import io.harnesscontrol.app.chat.CardItem
import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.TextItem
import androidx.compose.runtime.setValue
import io.harnesscontrol.app.keys.AndroidServiceKeys
import io.harnesscontrol.app.keys.PrefsText
import io.harnesscontrol.app.voice.auto.AutoLink
import io.harnesscontrol.app.voice.auto.VoskWake
import io.harnesscontrol.app.voice.auto.WakeModels
import java.util.Locale

/** Which voice reads aloud: the speech engine of the phone, or the voice of the provider the user set up (key of their own). */
enum class VoiceChoice { SYSTEM, AI }

/**
 * Dictation and reading aloud for the chat, with the screen state they need and the settings that are kept on the phone. The machines inside
 * ([DictationSession], [Reader]) hold the rules; this class connects them to the system recognizer and speech engine and shares one [EchoGuard] between them.
 * Everything runs on the main thread.
 */
class VoiceHub(private val app: Application, private val prefs: SharedPreferences) : VoiceApi {
    var dictLang by mutableStateOf(VoiceLang.ofTag(prefs.getString("voice_dict_lang", null)) ?: VoiceLang.forDevice(Locale.getDefault().language)); private set
    var speakLang by mutableStateOf(VoiceLang.ofTag(prefs.getString("voice_speak_lang", null)) ?: VoiceLang.forDevice(Locale.getDefault().language)); private set
    var offline by mutableStateOf(prefs.getBoolean("voice_offline", false)); private set

    var dictState by mutableStateOf(DictState.IDLE); private set
    var dictError by mutableStateOf<VoiceError?>(null); private set
    var read by mutableStateOf(ReadState()); private set

    private val clock = { SystemClock.elapsedRealtime() }
    private val guard = EchoGuard(0, clock) // after reading the microphone may be opened at once; the automatic mode will use a tail
    private var demoMode = false
    private val AUTO_TAIL_MS = 1_000L

    private val recSink = object : AndroidRecognizer.Sink {
        override fun onPartial(text: String) = if (auto.phase != AutoPhase.OFF) auto.onPartial(text) else session.onPartial(text)
        override fun onResult(text: String) = if (auto.phase != AutoPhase.OFF) auto.onResult(text) else session.onResult(text)
        override fun onError(e: VoiceError) = if (auto.phase != AutoPhase.OFF) auto.onError(e) else session.onError(e)
    }
    private val android = AndroidRecognizer(app, recSink)
    private var demoRec: Recognizer? = null
    private var started: Recognizer? = null // the one that got the last start: it gets the stop
    private val rec: Recognizer = object : Recognizer {
        override fun start(lang: VoiceLang, offline: Boolean) {
            // the provider's recognizer only when one is chosen and usable, and the user did not ask for the recognizer on the phone
            val r = demoRec ?: if (!offline && cloudProfile(Purpose.DICTATION) != null) cloudRec.value else android
            if (started != null && started !== r) started?.cancel()
            started = r; r.start(lang, offline)
        }
        override fun stop() { (started ?: demoRec ?: android).stop() }
        override fun cancel() { (started ?: demoRec ?: android).cancel(); started = null }
    }
    private val commandRec: Recognizer = object : Recognizer {
        override fun start(lang: VoiceLang, offline: Boolean) { started?.takeIf { it !== android }?.cancel(); started = demoRec ?: android; started!!.start(lang, offline) }
        override fun stop() = rec.stop()
        override fun cancel() = rec.cancel()
    }
    private val session: DictationSession = DictationSession(rec, guard, clock) { dictState = session.state; dictError = session.error }

    private val speakSink = object : SystemSpeaker.Sink {
        override fun onDone(utteranceId: String) = reader.onDone(utteranceId)
        override fun onError(utteranceId: String, e: VoiceError) = reader.onError(utteranceId, e)
    }
    private val system = lazy { SystemSpeaker(app, speakSink, { chosenVoice(it) }) { speechRate } }
    private val aiVoice = lazy { AiSpeaker(app, speakSink, api, { withKey(Purpose.SPEECH) }) { speechRate } }
    private var demoSpeaker: Speaker? = null
    private val speaker: Speaker = object : Speaker {
        override fun speak(utteranceId: String, text: String, lang: VoiceLang) {
            val s = demoSpeaker ?: if (cloudProfile(Purpose.SPEECH) != null) aiVoice.value else system.value
            if (s !== lastVoice) { lastVoice?.stop(); lastVoice = s }
            s.speak(utteranceId, text, lang)
        }
        override fun prefetch(text: String, lang: VoiceLang) { if (demoSpeaker == null && cloudProfile(Purpose.SPEECH) != null) aiVoice.value.prefetch(text, lang) }
        override fun stop() { demoSpeaker?.stop(); if (system.isInitialized()) system.value.stop(); if (aiVoice.isInitialized()) aiVoice.value.stop() }
    }
    private var lastVoice: Speaker? = null
    private val reader: Reader = Reader(speaker, guard, { read = it; if (!it.paused) auto.onReadState(it) }, { session.cancel() })

    // --- providers: dictation and voice from a service with a key of the user's own
    private val api = ProviderApi()
    internal val keys by lazy { AndroidServiceKeys.create(app) }
    internal val dictStore = Profiles(PrefsText(prefs, "prov_"), Purpose.DICTATION)
    internal val speechStore = Profiles(PrefsText(prefs, "prov_"), Purpose.SPEECH)
    internal fun store(p: Purpose) = if (p == Purpose.DICTATION) dictStore else speechStore
    /** Profiles and the one in use, per purpose; [keyRev] changes when a key is saved or deleted, so that screens read again. */
    var dictProfiles by mutableStateOf(dictStore.all()); private set
    var speechProfiles by mutableStateOf(speechStore.all()); private set
    var dictActiveId by mutableStateOf(dictStore.activeId); private set
    var speechActiveId by mutableStateOf(speechStore.activeId); private set
    var keyRev by mutableStateOf(0); private set
    val voice: VoiceChoice get() = if (speechActiveId != null) VoiceChoice.AI else VoiceChoice.SYSTEM

    private val cloudRec = lazy { CloudRecognizer(app, recSink, api, setup = { withKey(Purpose.DICTATION) }) }
    /** The profile in use, if it can be used now (address, model and, where needed, a key); otherwise the phone's own recognizer / voice answers. Cheap: reads no key. */
    private fun cloudProfile(p: Purpose): Profile? = store(p).active()?.takeIf { usable(it, keys.has(keyName(p, it.id))) }
    private fun withKey(p: Purpose): Pair<Profile, String?>? = cloudProfile(p)?.let { it to keys.load(keyName(p, it.id)) }

    fun profiles(p: Purpose): List<Profile> = if (p == Purpose.DICTATION) dictProfiles else speechProfiles
    fun activeId(p: Purpose): String? = if (p == Purpose.DICTATION) dictActiveId else speechActiveId
    fun hasKey(p: Purpose, id: String): Boolean { keyRev; return keys.has(keyName(p, id)) }
    /** The profile is in use only with its key (where one is needed); otherwise the phone's own recognizer / voice answers. */
    fun inUse(p: Purpose): Boolean = cloudProfile(p) != null

    internal fun refresh() { dictProfiles = dictStore.all(); speechProfiles = speechStore.all(); dictActiveId = dictStore.activeId; speechActiveId = speechStore.activeId; keyRev++ }

    /** [id] null: the phone's own recognizer / voice. */
    fun chooseProvider(p: Purpose, id: String?) { stopAll(); store(p).activeId = id; refresh() }

    /** [key]: null leaves the saved key alone, blank deletes it, anything else replaces it. */
    fun saveProfile(p: Purpose, profile: Profile, key: String?) {
        store(p).save(profile)
        when { key == null -> Unit; key.isBlank() -> keys.delete(keyName(p, profile.id)); else -> keys.save(keyName(p, profile.id), key.trim()) }
        refresh()
    }

    fun deleteProfile(p: Purpose, id: String) { stopAll(); store(p).remove(id); keys.delete(keyName(p, id)); refresh() }

    private val main = Handler(Looper.getMainLooper())
    private val net = java.util.concurrent.Executors.newCachedThreadPool()
    private fun <T> online(call: () -> ApiResult<T>, done: (ApiResult<T>) -> Unit) { net.execute { val r = call(); main.post { done(r) } } }

    /** The list of models of the provider (also a test of address and key). [key] null: the saved key of [profile]. */
    fun loadModels(p: Purpose, profile: Profile, key: String?, done: (ApiResult<List<String>>) -> Unit) {
        val k = key?.takeIf { it.isNotBlank() } ?: keys.load(keyName(p, profile.id))
        online({ api.models(profile, k, p) }, done)
    }

    fun loadVoices(p: Purpose, profile: Profile, key: String?, done: (ApiResult<List<VoiceInfo>>) -> Unit) {
        val k = key?.takeIf { it.isNotBlank() } ?: keys.load(keyName(p, profile.id))
        online({ api.voices(profile, k) }, done)
    }

    // --- the automatic mode
    var sendWord by mutableStateOf(prefs.getString("auto_send", "") ?: ""); private set
    var wakeWord by mutableStateOf(prefs.getString("auto_wake", "") ?: ""); private set
    var voiceStop by mutableStateOf(prefs.getBoolean("auto_voice_stop", false)); private set
    var tutorialSeen by mutableStateOf(prefs.getBoolean("auto_tutorial_seen", false)); private set
    var autoPhase by mutableStateOf(AutoPhase.OFF); private set
    var autoText by mutableStateOf(""); private set
    var autoSendIn by mutableStateOf<Long?>(null); private set
    var autoError by mutableStateOf<VoiceError?>(null); private set
    var autoCandidate by mutableStateOf<String?>(null); private set
    var autoCardTitle by mutableStateOf<String?>(null); private set
    private var chatSend: (String, (Boolean) -> Unit) -> Unit = { _, done -> done(false) }
    private var chatAnswer: (String, String) -> Unit = { _, _ -> }
    private var seen = HashSet<String>()
    private var tones: ToneGenerator? = null

    /** The words in force: what the user set, else the usual ones of the dictation language. */
    fun autoWords(): AutoWords = defaultWords(dictLang).let { d -> d.copy(send = sendWord.ifBlank { d.send }, wake = wakeWord.ifBlank { d.wake }) }

    private val host = object : AutoHost {
        override fun send(text: String, done: (Boolean) -> Unit) = chatSend(text, done)
        override fun answer(cardId: String, optionId: String) = chatAnswer(cardId, optionId)
        override fun cue(c: Cue) { beep() }
        override fun answerText(cardId: String, text: String, done: (Boolean) -> Unit) { val f = chatAnswerText; if (f != null) f(cardId, text, done) else chatSend(text, done) }
        override fun autoOff(leftover: String) { autoLinkOff(); if (leftover.isNotBlank()) autoLeftover = leftover }
    }
    private val auto: AutoMode = AutoMode(rec, reader, guard, host, clock, wake = { wakeRec }) {
        autoPhase = auto.phase; autoText = auto.text; autoSendIn = auto.sendInMs; autoError = auto.error; autoCandidate = auto.candidate; autoCardTitle = auto.cardTitle
    }

    private fun beep() {
        if (demoMode) return
        try { (tones ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60).also { tones = it }).startTone(ToneGenerator.TONE_PROP_BEEP, 150) } catch (_: RuntimeException) { }
    }

    // the offline wake word (Vosk): used when the model of the dictation language is on the phone, else the recognizer of the phone listens for the wake word
    val wakeModels = WakeModels(java.io.File(app.filesDir, "vosk"))
    var wakeAec by mutableStateOf(prefs.getBoolean("wake_aec", false)); private set
    fun chooseWakeAec(on: Boolean) { wakeAec = on; prefs.edit().putBoolean("wake_aec", on).apply() }
    private var wakeStarted = false
    private val vosk by lazy { VoskWake(wakeModels, recSink) { wakeAec }.also { wakeStarted = true } }
    private fun refreshWake() { setWakeRecognizer(if (wakeModels.dir(dictLang) != null) vosk else null) }
    /** "Auto off" said by voice: what was dictated and not sent; the chat puts it into the text field and calls [clearAutoLeftover]. */
    var autoLeftover by mutableStateOf<String?>(null); private set
    fun clearAutoLeftover() { autoLeftover = null }
    private var chatAnswerText: ((String, String, (Boolean) -> Unit) -> Unit)? = null
    /** Foreground service (media keys, notification) and its link to the automatic mode: on while Auto runs, off when it ends. */
    private fun autoLinkOn() { AutoLink.attach(auto) { stopAuto().let { left -> if (left.isNotBlank()) autoLeftover = left } }; io.harnesscontrol.app.HoldService.autoOn(app) }
    private fun autoLinkOff() { AutoLink.detach(); io.harnesscontrol.app.HoldService.autoOff(app) }
    fun autoTap() = auto.tap()

    /** [items]: what is in the chat now; only what comes after this is read. */
    fun startAuto(items: List<Item>, send: (String, (Boolean) -> Unit) -> Unit, answer: (String, String) -> Unit, answerText: ((String, String, (Boolean) -> Unit) -> Unit)? = null) {
        session.cancel(); reader.stop()
        chatSend = send; chatAnswer = answer; chatAnswerText = answerText; seen = items.mapTo(HashSet()) { it.id }
        refreshWake()
        guard.tailMs = AUTO_TAIL_MS
        prefs.edit().putBoolean("auto_tutorial_seen", true).apply(); tutorialSeen = true
        auto.start(dictLang, autoWords(), offline, voiceStop)
        autoLinkOn()
    }

    /** Auto off. Returns what was dictated but not sent, so that it can be put into the text field. */
    fun stopAuto(): String { val left = auto.text; auto.stop(); guard.tailMs = 0; autoLinkOff(); return left }

    fun autoHalt() = auto.halt()
    fun autoTick() = auto.tick()

    /** Called when the chat shows new items: new answers are read, new questions asked. */
    fun autoItems(items: List<Item>) {
        if (auto.phase == AutoPhase.OFF) return
        for (it in items) {
            if (!seen.add(it.id)) continue
            if (it is TextItem && it.sender == Sender.ASSISTANT && it.attachment == null) auto.onReply(it.id, it.text)
            else if (it is CardItem && it.resolution == null) auto.onCard(it.card)
        }
    }

    fun chooseSendWord(w: String) { sendWord = w.take(30); prefs.edit().putString("auto_send", sendWord.trim()).apply() }
    fun chooseWakeWord(w: String) { wakeWord = w.take(30); prefs.edit().putString("auto_wake", wakeWord.trim()).apply() }
    fun chooseVoiceStop(on: Boolean) { voiceStop = on; prefs.edit().putBoolean("auto_voice_stop", on).apply() }

    // --- the contract with the automatic mode (see VoiceApi)
    private var wakeRec: Recognizer? = null
    override val recognizerSink: AndroidRecognizer.Sink get() = recSink
    override fun recognizer(purpose: RecPurpose): Recognizer = when (purpose) { RecPurpose.WAKE -> wakeRec ?: rec; RecPurpose.COMMAND -> commandRec; RecPurpose.DICTATION -> rec }
    override fun speaker(): Speaker = speaker
    override fun setWakeRecognizer(r: Recognizer?) { wakeRec = r }
    override val dictationIsCloud: Boolean get() = !offline && cloudProfile(Purpose.DICTATION) != null
    override val speechIsCloud: Boolean get() = cloudProfile(Purpose.SPEECH) != null

    // --- what this phone can do
    val recognitionAvailable: Boolean get() = demoMode || cloudProfile(Purpose.DICTATION) != null || android.available()
    val offlineSupport: OfflineSupport get() = if (demoMode) OfflineSupport.ON_DEVICE else android.offlineSupport()

    // --- dictation
    fun startDictation(fieldText: String, setText: (String) -> Unit) { session.start(fieldText, dictLang, offline, setText) }
    fun stopDictation() = session.stop()
    fun tick() = session.tick()
    fun permissionDenied() { dictError = VoiceError.PERMISSION }
    fun clearDictError() { dictError = null }

    // --- reading
    fun toggleRead(messageId: String, text: String) = reader.toggle(messageId, text, speakLang)
    fun readFrom(messageId: String, text: String, offset: Int) { reader.play(messageId, text, speakLang, offset) }
    fun stopRead() = reader.stop()
    fun clearReadError() { read = ReadState() }

    /** Left the chat: nothing may go on speaking or listening. */
    fun stopAll() { auto.stop(); guard.tailMs = 0; reader.stop(); session.cancel(); autoLinkOff() }

    // --- settings
    fun chooseDictLang(l: VoiceLang) { dictLang = l; prefs.edit().putString("voice_dict_lang", l.tag).apply() }
    /** the voice of the phone's engine the user chose for a language (null = the app picks the best one). */
    fun chosenVoice(l: VoiceLang): String? = prefs.getString("voice_tts_" + l.tag, null)
    fun chooseVoice(l: VoiceLang, name: String?) { prefs.edit().apply { if (name == null) remove("voice_tts_" + l.tag) else putString("voice_tts_" + l.tag, name) }.apply() }
    fun chooseSpeakLang(l: VoiceLang) { speakLang = l; prefs.edit().putString("voice_speak_lang", l.tag).apply() }
    fun chooseOffline(on: Boolean) { offline = on; prefs.edit().putBoolean("voice_offline", on).apply() }

    /** how fast the voice reads (0.5 to 2, standard 1). Applies from the next sentence on. */
    var speechRate by mutableStateOf(SpeechRate.fromStore(prefs.getString("voice_rate", null))); private set
    fun chooseRate(v: Float) { speechRate = SpeechRate.clamp(v); prefs.edit().putString("voice_rate", speechRate.toString()).apply() }

    /** Debug builds only: a scripted recognizer and voice, for a machine without microphone. */
    fun useDemo() {
        demoMode = true
        demoRec = DemoRecognizer(emptyList(), recSink)
        demoSpeaker = DemoSpeaker(speakSink)
    }

    /** Debug builds only: the user "says" [text] into the stand-in recognizer. */
    fun demoSay(text: String) { (demoRec as? DemoRecognizer)?.say(text) }

    fun shutdown() { auto.stop(); stopAll(); if (wakeStarted) vosk.cancel(); tones?.release(); android.destroy(); if (cloudRec.isInitialized()) cloudRec.value.destroy(); net.shutdown(); if (system.isInitialized()) system.value.shutdown(); if (aiVoice.isInitialized()) aiVoice.value.shutdown() }
}
