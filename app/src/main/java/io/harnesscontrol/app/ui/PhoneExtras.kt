package io.harnesscontrol.app.ui

import android.app.Application
import android.content.Context
import io.harnesscontrol.app.core.BackupExtras
import io.harnesscontrol.app.core.BackupProfile
import io.harnesscontrol.app.core.BackupProvider
import io.harnesscontrol.app.core.BackupSettings
import io.harnesscontrol.app.core.BgKind
import io.harnesscontrol.app.core.ChatBg
import io.harnesscontrol.app.core.ChatBgStore
import io.harnesscontrol.app.core.ExtrasSink
import io.harnesscontrol.app.core.LockAfter
import io.harnesscontrol.app.core.VaultContent
import io.harnesscontrol.app.core.VaultItem
import io.harnesscontrol.app.core.VaultSeal
import io.harnesscontrol.app.share.Profile
import io.harnesscontrol.app.share.ProfileStore
import io.harnesscontrol.app.vault.VaultHub
import io.harnesscontrol.app.vault.VaultException
import io.harnesscontrol.app.voice.VoiceHub
import io.harnesscontrol.app.voice.backupProviders
import io.harnesscontrol.app.voice.backupServiceKeys
import io.harnesscontrol.app.voice.restoreProviders
import io.harnesscontrol.app.voice.restoreServiceKeys
import io.harnesscontrol.app.voice.restoreSetting
import java.io.File

/** The phone's side of the backup extras: collects what a backup takes along and writes back what an import brings. The logic of what is allowed sits in core/BackupExtras.kt and core/BackupVault.kt. */
class PhoneExtras(
    private val app: Application,
    private val dir: File,
    private val prefs: android.content.SharedPreferences,
    private val profiles: ProfileStore,
    private val bgStore: ChatBgStore,
    private val voice: VoiceHub,
    private val display: DisplaySettings,
    private val me: () -> BackupProfile,
    private val setMe: (String, ByteArray?) -> Unit,
    private val changed: () -> Unit,
) : ExtrasSink {
    private fun file(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)

    /** [vaultPassword] null or empty: no vault in the file. Asks for the fingerprint once per vault entry (the vault's own rule: each release asks). */
    suspend fun collect(vaultPassword: CharArray?): BackupExtras {
        val general = bgStore.general(); val own = bgStore.allOwn()
        val wanted = (if (general.kind == BgKind.IMAGE) listOf(ChatBgStore.imageName(null)) else emptyList()) + own.filter { it.value.kind == BgKind.IMAGE }.keys.map { ChatBgStore.imageName(it) }
        val images = wanted.mapNotNull { n -> File(dir, n).takeIf { it.isFile }?.let { n to it.readBytes() } }.toMap()
        return BackupExtras(
            pinned = prefs.getStringSet("chat_pinned", emptySet()).orEmpty().toList(),
            instances = profiles.allInstances().map { (k, p) -> BackupProfile(k, p.name, p.description, p.picture) },
            me = me(), bgGeneral = general, bgOwn = own, bgImages = BackupSettings.capImages(images, IMAGE_LIMIT),
            providers = voice.backupProviders(),
            settings = BackupSettings.collect { file(it).all },
            vault = vaultPassword?.takeIf { it.isNotEmpty() }?.let { sealVault(it) },
        )
    }

    private suspend fun sealVault(password: CharArray) = vaultContent().let { c -> if (c.entries.isEmpty() && c.serviceKeys.isEmpty()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { VaultSeal.seal(c, password) } } // Argon2 (96 MiB) off the main thread

    private suspend fun vaultContent(): VaultContent {
        val items = VaultHub.store.entries.mapNotNull { e -> try { VaultHub.store.reveal(e.id)?.let { VaultItem(e.name, e.note, it) } } catch (_: VaultException) { null } }
        return VaultContent(items, voice.backupServiceKeys())
    }

    override fun pinned(keys: List<String>) { prefs.edit().putStringSet("chat_pinned", prefs.getStringSet("chat_pinned", emptySet()).orEmpty() + keys).apply(); changed() }

    override fun instances(list: List<BackupProfile>) { list.filter { profiles.instance(it.key) == null }.forEach { profiles.setInstance(it.key, Profile(it.name, it.description, it.picture)) }; changed() }

    override fun me(p: BackupProfile) = setMe(p.name, p.picture)

    override fun backgrounds(general: ChatBg?, own: Map<String, ChatBg>, images: Map<String, ByteArray>) {
        images.filterKeys(BackupSettings::isImageName).forEach { (n, b) -> File(dir, n).writeBytes(b) }
        general?.let(bgStore::setGeneral); own.forEach { (k, v) -> bgStore.setOwn(k, v) }; changed()
    }

    override fun providers(list: List<BackupProvider>) = voice.restoreProviders(list)

    override fun settings(values: Map<String, Any>) {
        val lock = VaultHub.lock
        for ((k, v) in values) when (k) {
            "hc_lock.lock_after" -> LockAfter.entries.firstOrNull { it.name == v }?.let(lock::changeAfter)
            "hc_lock.lock_app" -> (v as? Boolean)?.let(lock::changeLockApp)
            "hc_lock.lock_credential" -> (v as? Boolean)?.let(lock::changeCredential)
            else -> { val sw = BackupSettings.prefOf(k); if (sw != null) (v as? String)?.let { file("hc").edit().putString(sw, it).apply() } else if (!display.restore(k, v)) voice.restoreSetting(k, v) } // sw: a switch of the page "Funktionen" or a view of the media page (0.9.5)
        }
    }

    /** Entries whose name the vault already has stay as they are; each new one asks for the fingerprint (the vault's own rule). Returns how many were written. */
    override suspend fun vault(content: VaultContent): Int {
        var n = 0
        for (e in content.entries) if (VaultHub.store.entries.none { it.name == e.name }) try { if (VaultHub.store.add(e.name, e.note, e.value) != null) n++ } catch (_: VaultException) { }
        voice.restoreServiceKeys(content.serviceKeys)
        return n
    }

    private companion object { const val IMAGE_LIMIT = 3_000_000 }
}
