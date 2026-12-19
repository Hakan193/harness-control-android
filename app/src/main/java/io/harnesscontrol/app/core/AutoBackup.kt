package io.harnesscontrol.app.core

/** What the automatic backup remembers. [folder] is the picked folder (a SAF tree address). Never the password: that is sealed in the Keystore (see AutoBackupHub). */
interface AutoBackupSettings {
    var enabled: Boolean
    var folder: String?
    var lastMs: Long // the last backup that worked; 0 = never
    var lastTryMs: Long // the last try, worked or not
    var failed: Boolean // the last try failed
}

enum class AutoBackupOutcome { OFF, NOT_DUE, DONE, FAILED }

object AutoBackupRules {
    const val DAY_MS = 24 * 3_600_000L
    const val RETRY_MS = 3_600_000L // after a failed try, wait this long before the next one
    const val KEEP = 7

    /** On, a folder picked, the last backup older than a day (or in the future: a clock set back), and the last failed try at least [RETRY_MS] ago. */
    fun due(s: AutoBackupSettings, now: Long): Boolean =
        s.enabled && s.folder != null && (s.lastMs > now || now - s.lastMs >= DAY_MS) && (s.lastTryMs > now || now - s.lastTryMs >= RETRY_MS || !s.failed)

    fun fileName(date: String) = "harness-control-auto-$date.hcbak"

    /** The names in the folder that are ours and older than the newest [keep]: these go. Files with other names are never touched. */
    fun stale(names: List<String>, keep: Int = KEEP): List<String> =
        names.filter { OURS.matches(it) }.sortedDescending().drop(keep) // ISO dates sort as text

    private val OURS = Regex("""harness-control-auto-\d{4}-\d{2}-\d{2}\.hcbak""")
}

/**
 * The daily backup: [runIfDue] is called whenever the app comes to the front; it does something only if the backup is switched on and the last one is older than 24 hours.
 * It always encrypts: if the password is gone (the Keystore key was lost) nothing is written. [write] gets (folder, file name, bytes).
 */
class AutoBackup(
    private val settings: AutoBackupSettings,
    private val now: () -> Long,
    private val date: (Long) -> String,
    private val password: () -> String?,
    private val build: suspend (CharArray) -> ByteArray,
    private val write: suspend (String, String, ByteArray) -> Unit,
) {
    private var running = false

    suspend fun runIfDue(): AutoBackupOutcome {
        val folder = settings.folder
        if (!settings.enabled || folder == null) return AutoBackupOutcome.OFF
        val t = now()
        if (running || !AutoBackupRules.due(settings, t)) return AutoBackupOutcome.NOT_DUE
        running = true
        settings.lastTryMs = t
        try {
            val pw = password()?.toCharArray() ?: return fail() // no password, no file: never a plain one
            try {
                write(folder, AutoBackupRules.fileName(date(t)), build(pw))
            } finally {
                pw.fill(0.toChar())
            }
            settings.lastMs = t; settings.failed = false
            return AutoBackupOutcome.DONE
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            return fail()
        } finally {
            running = false
        }
    }

    private fun fail(): AutoBackupOutcome { settings.failed = true; return AutoBackupOutcome.FAILED }
}
