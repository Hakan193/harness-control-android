package io.harnesscontrol.app.ui

import android.content.Context
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.Card
import io.harnesscontrol.app.chat.CardDraft
import io.harnesscontrol.app.chat.ChatHub
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.vault.EnvWriteFailed
import io.harnesscontrol.app.vault.EnvWriter
import io.harnesscontrol.app.vault.VaultException
import io.harnesscontrol.app.vault.VaultHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The user approved a `request_secret` card: tell the service "approved", then write the value from the vault into the file of the card over the app's own file channel
 * (fingerprint asked by the vault) and report only how it went. The value is never part of anything that goes to the service. Returns the line to show the user.
 */
suspend fun fulfillSecret(ctx: Context, ref: ChatRef, card: Card, answer: CardDraft.Answer): String {
    val ask = card.secret ?: return ""
    val chat = ChatHub.chats[ref.serverId] ?: return ctx.getString(R.string.secret_result_failed)
    if (chat.answer(card, answer) != null) return ctx.getString(R.string.secret_result_failed) // the service did not take the approval: nothing to write, nothing to report
    suspend fun report(status: String, line: Int): String { chat.reportSecret(card, status); return ctx.getString(line) }
    val entry = VaultHub.store.entries.firstOrNull { it.name == ask.name } ?: return report("missing", R.string.secret_result_missing)
    return try {
        val value = VaultHub.store.reveal(entry.id) ?: return report("cancelled", R.string.secret_result_cancelled)
        val sftp = chat.sftp() ?: return report("failed", R.string.secret_result_failed)
        withContext(Dispatchers.IO) { EnvWriter(sftp).write(ask.target, ask.name, value) }
        report("ok", R.string.secret_result_ok)
    } catch (e: CancellationException) { throw e
    } catch (e: EnvWriteFailed) { report("failed", R.string.secret_result_failed)
    } catch (e: VaultException) { report("failed", R.string.secret_result_failed)
    }
}
