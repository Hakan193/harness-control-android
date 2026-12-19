package io.harnesscontrol.app.vault

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.AutoLock
import io.harnesscontrol.app.core.PrefsTryStore
import io.harnesscontrol.app.core.UnlockGuard
import io.harnesscontrol.app.core.PrefsLockSettings
import io.harnesscontrol.app.keys.BiometricGate
import io.harnesscontrol.app.keys.PromptTexts
import io.harnesscontrol.app.ui.Clipboard
import java.io.File

/** Whether the vault page is on the screen. Any screen can open it: `VaultNav.open = true`. */
object VaultNav {
    var open by mutableStateOf(false)
}

/** The vault, the lock and the clipboard of the app, made once by the activity. Lives as long as the process (like the chats). */
object VaultHub {
    lateinit var lock: AutoLock
        private set
    lateinit var store: VaultStore
        private set

    /** The fingerprint check of the activity that is on the screen; null while there is none. */
    @Volatile var gate: BiometricGate? = null

    private var ready = false

    fun init(app: Context) {
        if (ready) return
        ready = true
        val ctx = app.applicationContext
        Clipboard.init(ctx)
        lock = AutoLock({ SystemClock.elapsedRealtime() }, PrefsLockSettings(ctx.getSharedPreferences("hc_lock", Context.MODE_PRIVATE)) { ctx.getSharedPreferences("hc", Context.MODE_PRIVATE).getBoolean("tour_seen", false) || File(ctx.filesDir, "servers.json").exists() },
            UnlockGuard({ System.currentTimeMillis() }, PrefsTryStore(ctx.getSharedPreferences("hc_lock", Context.MODE_PRIVATE))))
        lock.onLock { Clipboard.clearNow() }
        store = VaultStore(File(ctx.filesDir, "vault.json"), KeystoreVaultCrypto({ gate }) { PromptTexts(ctx.getString(R.string.vault_prompt_title), ctx.getString(R.string.cancel)) }) { System.currentTimeMillis() }
    }
}
