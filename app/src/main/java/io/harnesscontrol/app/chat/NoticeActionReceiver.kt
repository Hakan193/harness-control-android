package io.harnesscontrol.app.chat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import io.harnesscontrol.app.MainActivity
import io.harnesscontrol.app.R
import io.harnesscontrol.app.ui.ChatSlots
import io.harnesscontrol.app.ui.ConfirmAsk
import io.harnesscontrol.app.ui.GuardVerdict
import io.harnesscontrol.app.ui.Sessions
import kotlinx.coroutines.launch

/**
 * The yes / no button and the reply line of a notification. The buttons answer only an open card that [quickAnswer] still allows and only with one of its two answers; in every other case (the app was
 * closed, the card is gone or answered, an id does not fit) the app opens instead of guessing. A typed sentence goes through the guards of the chat screen ([replyFromNotification]).
 * Not exported: only the notification's own buttons reach it.
 */
class NoticeActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val server = i.getStringExtra(ChatNotifier.EXTRA_SERVER) ?: return
        val session = i.getStringExtra(ChatNotifier.EXTRA_SESSION) ?: return
        val typed = RemoteInput.getResultsFromIntent(i)?.getCharSequence(ChatNotifier.KEY_REPLY)?.toString()
        val cardId = i.getStringExtra(ChatNotifier.EXTRA_CARD)
        val option = i.getStringExtra(ChatNotifier.EXTRA_OPTION)
        if (typed == null && (cardId == null || option == null)) return
        val pending = goAsync()
        Sessions.scope.launch {
            try {
                if (typed != null) reply(ctx, i, server, session, typed) else answer(ctx, server, session, cardId!!, option!!)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun answer(ctx: Context, server: String, session: String, cardId: String, option: String) {
        val chat = ChatHub.chats[server]
        val card = chat?.state?.items(session)?.filterIsInstance<CardItem>()?.firstOrNull { it.card.id == cardId && it.resolution == null }?.card
        val act = card?.let { quickAnswer(it) }
        if (chat != null && card != null && act != null && option in setOf(act.allowId, act.denyId) && chat.answer(card, CardDraft.Answer(listOf(option), null)) == null) {
            ChatNotifier(ctx).dismiss(server, session, NoticeKind.CHOICE) // the summary line is counted anew too
        } else {
            ctx.startActivity(Intent(ctx, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(ChatNotifier.EXTRA_SERVER, server).putExtra(ChatNotifier.EXTRA_SESSION, session))
        }
    }

    /** a sentence typed into the notification. The guard slot and the secret guard look at it first; a reply that does not go out is said in the notification itself. */
    private suspend fun reply(ctx: Context, i: Intent, server: String, session: String, typed: String) {
        val chat = ChatHub.chats[server]
        val ref = ChatRef(server, session)
        val noQuestion = ConfirmAsk { _, _, _, _ -> false } // no dialog here: what would be asked is not sent
        val out = if (chat == null) ReplyOutcome.Failed("network") else replyFromNotification(
            typed,
            { t -> (ChatSlots.sendGuard(ref, t, noQuestion) as? GuardVerdict.Block)?.message },
            { t -> chat.sendText(session, t) { path, n -> ctx.getString(R.string.chat_note_long, n, path) } },
        )
        val notifier = ChatNotifier(ctx)
        val note = noteOf(out)
        val kind = runCatching { NoticeKind.valueOf(i.getStringExtra(ChatNotifier.EXTRA_KIND).orEmpty()) }.getOrDefault(NoticeKind.REPLY)
        if (note == null) notifier.dismiss(server, session, kind) else notifier.replyProblem(server, session, i.getIntExtra(ChatNotifier.EXTRA_NOTIFICATION, 0), kind, note, (out as? ReplyOutcome.Blocked)?.message)
    }
}
