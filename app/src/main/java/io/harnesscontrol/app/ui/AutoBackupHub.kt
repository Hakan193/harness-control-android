package io.harnesscontrol.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import io.harnesscontrol.app.core.AutoBackup
import io.harnesscontrol.app.core.AutoBackupRules
import io.harnesscontrol.app.core.AutoBackupSettings
import io.harnesscontrol.app.keys.AndroidServiceKeys
import io.harnesscontrol.app.keys.ServiceKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/** The settings on the phone (not secret). Every field is also Compose state, so the backup screen follows a run. */
private class PrefsAutoBackup(private val p: android.content.SharedPreferences) : AutoBackupSettings {
    override var enabled by mutableStateOf(p.getBoolean("enabled", false))
    override var folder by mutableStateOf(p.getString("folder", null))
    override var lastMs by mutableStateOf(p.getLong("last", 0L))
    override var lastTryMs by mutableStateOf(p.getLong("try", 0L))
    override var failed by mutableStateOf(p.getBoolean("failed", false))

    fun save() { p.edit().putBoolean("enabled", enabled).putString("folder", folder).putLong("last", lastMs).putLong("try", lastTryMs).putBoolean("failed", failed).apply() }
}

/**
 * Automatic backup (stage 2): a daily encrypted .hcbak in a folder the user picked (Storage Access Framework). No timer service: the check runs when the app comes to the front
 * ([runIfDue], called from the activity), the backup is made if the last one is older than 24 hours. The backup password is typed once, sealed in the Keystore ([ServiceKeys], key
 * "hc-service-keys") and never stored in clear. Private key files are not part of it (reading them asks for the fingerprint, which nobody can give at night); the manual backup takes them.
 */
object AutoBackupHub {
    private const val PW = "auto_backup_password"
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var settings: PrefsAutoBackup
    private lateinit var keys: ServiceKeys
    private lateinit var resolver: android.content.ContentResolver
    private var ready = false
    private var running: kotlinx.coroutines.Job? = null

    private fun init(ctx: Context) {
        if (ready) return
        ready = true
        val app = ctx.applicationContext
        prefs = app.getSharedPreferences("hc_autobackup", Context.MODE_PRIVATE)
        settings = PrefsAutoBackup(prefs)
        keys = AndroidServiceKeys.create(app)
        resolver = app.contentResolver
    }

    val enabled: Boolean get() = settings.enabled
    val folder: String? get() = settings.folder
    val lastMs: Long get() = settings.lastMs
    val failed: Boolean get() = settings.failed

    fun state(ctx: Context): AutoBackupSettings { init(ctx); return settings }

    /** Switches it on: [tree] is the folder the user picked (permission kept across restarts), [password] is sealed. The first backup is made at once by the caller's next [runIfDue]. */
    fun enable(ctx: Context, tree: Uri, password: String) {
        init(ctx)
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        keys.save(PW, password)
        settings.apply { folder = tree.toString(); enabled = true; lastMs = 0; lastTryMs = 0; failed = false; save() }
    }

    fun disable(ctx: Context) {
        init(ctx)
        keys.delete(PW)
        settings.folder?.let { runCatching { resolver.releasePersistableUriPermission(Uri.parse(it), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
        settings.apply { enabled = false; folder = null; failed = false; save() }
    }

    /** Called whenever the app comes to the front. */
    fun runIfDue(vm: AppViewModel) {
        val ctx = vm.getApplication<android.app.Application>()
        init(ctx)
        if (!settings.enabled || running?.isActive == true) return
        running = vm.viewModelScope.launch {
            AutoBackup(
                settings, { System.currentTimeMillis() }, { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString() },
                { keys.load(PW) }, { pw -> vm.buildBackup(true, pw, withKeyText = false) },
                { f, n, b -> withContext(Dispatchers.IO) { writeInto(Uri.parse(f), n, b) } },
            ).runIfDue()
            settings.save()
        }
    }

    /** Writes [bytes] as [name] into the folder [tree] (an existing file of that name is overwritten), then removes our own files beyond the newest [AutoBackupRules.KEEP]. */
    private fun writeInto(tree: Uri, name: String, bytes: ByteArray) {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val have = mutableMapOf<String, Uri>()
        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) have[c.getString(1)] = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
        }
        val target = have[name] ?: DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name) ?: error("no file")
        (resolver.openOutputStream(target, "wt") ?: error("no stream")).use { it.write(bytes) }
        AutoBackupRules.stale((have.keys + name).toList()).forEach { old -> have[old]?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } } }
    }
}
