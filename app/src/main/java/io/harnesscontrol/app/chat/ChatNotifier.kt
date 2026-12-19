package io.harnesscontrol.app.chat

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.IconCompat
import io.harnesscontrol.app.MainActivity
import io.harnesscontrol.app.R

/**
 * The notification for a reply or a new card, one per chat and kind: the bot as a person with its last messages (up to five), the count of what came since the user last looked, the
 * question of a card with its options. What it says is decided in [notificationModel] (on the JVM, tested); this class only puts it into the system's classes. The lock screen gets
 * the public version without any text; the private version shows the text unless the user switched that off ([NotifySettings]). One channel per kind, one group with a summary
 * for all chats. A tap opens that chat. Nothing else in the app posts a notification about a chat.
 */
class ChatNotifier(private val ctx: Context) {
    fun show(serverId: String, serverName: String, notice: Notice) {
        val nm = NotificationManagerCompat.from(ctx)
        val enabled = nm.areNotificationsEnabled()
        ChatHub.noteNotifications(Build.VERSION.SDK_INT, enabled) // the user has to be told, the chat list shows a banner
        if (!enabled || NotifySettings(ctx).silentNow(serverId, notice.session)) return // muted session or quiet hours: no notification (the unread counter of the list goes on)
        createChannels()
        val id = NotifyRules.idOf(serverId, notice.session, notice.kind)
        val count = nextCount(activeChats().firstOrNull { it.id == id }?.count) // what the notification held so far, plus this one
        val bot = botOf(serverId, notice.session)
        val model = modelOf(serverId, serverName, notice, count, bot.first)
        val b = builder(serverId, notice, id, model, bot)
        if (notice.kind != NoticeKind.CHOICE) b.addAction(replyAction(serverId, notice, id)) // a question is answered with its own buttons, not with a sentence
        // yes / no right in the notification, only for a card that [quickAnswer] allows (read-only tools); the lock screen shows the public version, without these buttons
        notice.act?.let { a ->
            fun action(label: Int, optionId: String, code: Int) = NotificationCompat.Action.Builder(
                0, ctx.getString(label),
                PendingIntent.getBroadcast(
                    ctx, id + code,
                    Intent(ctx, NoticeActionReceiver::class.java).putExtra(EXTRA_SERVER, serverId).putExtra(EXTRA_SESSION, notice.session).putExtra(EXTRA_CARD, a.cardId).putExtra(EXTRA_OPTION, optionId).putExtra(EXTRA_NOTIFICATION, id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            ).build()
            b.addAction(action(R.string.notice_allow, a.allowId, 1)).addAction(action(R.string.notice_deny, a.denyId, 2))
        }
        //: whatever goes wrong while building or posting (the permission taken away, a broken extra) must not take the event stream with it: this runs on the stream's thread (no logging in this app, so it stays silent)
        try { nm.notify(id, b.build()); refreshSummary(nm, add = Posted(id, NotifyRules.sessionKey(serverId, notice.session), bot.first, count)) } catch (_: Exception) { }
    }

    /** The name of the bot (its title if the service sent one, else the session name) and its picture, if it has one. */
    private fun botOf(serverId: String, session: String): Pair<String, android.graphics.Bitmap?> {
        val inst = ChatHub.chats[serverId]?.state?.instances?.get(session)
        val picture = inst?.picture?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
        return (inst?.title?.takeIf { it.isNotBlank() } ?: session) to picture
    }

    /** The texts: for a reply the last bubbles of the chat (the new one is in the state already), for a card its question; a push has none. */
    private fun modelOf(serverId: String, serverName: String, notice: Notice, count: Int, bot: String): NotifyModel {
        val now = System.currentTimeMillis()
        val own = if (notice.text.isBlank()) emptyList() else listOf(NotifyLine(notice.text, now))
        val items = ChatHub.chats[serverId]?.state?.items(notice.session).orEmpty()
        val recent = if (notice.kind == NoticeKind.CHOICE) own else recentTexts(items, count).ifEmpty { own }
        return notificationModel(bot, serverName, notice.kind, count, recent, noticeOptions(notice, ctx.getString(R.string.notice_allow), ctx.getString(R.string.notice_deny)), NotifySettings(ctx).content, words())
    }

    private fun words(): NotifyWords {
        val r = ctx.resources
        fun n(plural: Int, v: Int) = r.getQuantityString(plural, v, v)
        return NotifyWords(
            ctx.getString(R.string.chat_notice_reply), ctx.getString(R.string.chat_notice_choice), ctx.getString(R.string.chat_notice_done),
            { c, bot -> r.getQuantityString(R.plurals.fs_n_messages_from, c, c, bot) },
            { m, c -> ctx.getString(R.string.fs_n_summary_join, n(R.plurals.fs_n_n_messages, m), n(R.plurals.fs_n_n_chats, c)) },
        )
    }

    private fun builder(serverId: String, notice: Notice, id: Int, m: NotifyModel, bot: Pair<String, android.graphics.Bitmap?>): NotificationCompat.Builder {
        val open = Intent(ctx, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_SERVER, serverId).putExtra(EXTRA_SESSION, notice.session)
        val channel = NotifyRules.channelOf(notice.kind)
        val key = NotifyRules.sessionKey(serverId, notice.session)
        val public = NotificationCompat.Builder(ctx, channel).setSmallIcon(R.drawable.ic_stat_session).setContentTitle(ctx.getString(R.string.app_name)).setContentText(m.publicText).build()
        val b = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle(m.title)
            .setContentText(m.headline)
            .setSubText(m.subText)
            .setNumber(m.count) // the number the launcher may show at the app icon
            .setLargeIcon(bot.second)
            .setContentIntent(PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true)
            .setGroup(GROUP)
            .addExtras(chatExtras(key, m.title, m.count))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
        if (m.lines.isNotEmpty()) b.setStyle(messaging(m, key, bot.second))
        ConversationLinks.decorate(ctx, b, ChatRef(serverId, notice.session), m.title, bot.second) // 0.9.2 C: W4, a conversation (and a bubble where the user allows it)
        return b
    }

    private fun chatExtras(key: String, bot: String, count: Int) = Bundle().apply { putString(EXTRA_KEY, key); putString(EXTRA_BOT, bot); putInt(EXTRA_COUNT, count) }

    /** The last messages as a conversation with the bot as the one who speaks (with its picture, if it has one). */
    private fun messaging(m: NotifyModel, key: String, picture: android.graphics.Bitmap?): NotificationCompat.MessagingStyle {
        val bot = Person.Builder().setName(m.title).setKey(key).apply { picture?.let { setIcon(IconCompat.createWithBitmap(it)) } }.build()
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName(ctx.getString(R.string.fs_n_you)).build())
        m.lines.forEach { style.addMessage(it.text, it.whenMs, bot) }
        return style
    }

    /** the line for a sentence typed in the notification; [NoticeActionReceiver] takes it through the guard of the chat screen. The intent has to be mutable: the system fills the text in. */
    private fun replyAction(serverId: String, notice: Notice, id: Int): NotificationCompat.Action {
        val intent = Intent(ctx, NoticeActionReceiver::class.java).putExtra(EXTRA_SERVER, serverId).putExtra(EXTRA_SESSION, notice.session).putExtra(EXTRA_NOTIFICATION, id).putExtra(EXTRA_KIND, notice.kind.name)
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pi = PendingIntent.getBroadcast(ctx, id + 3, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        val input = RemoteInput.Builder(KEY_REPLY).setLabel(ctx.getString(R.string.fs_n_reply_hint)).build()
        return NotificationCompat.Action.Builder(0, ctx.getString(R.string.fs_n_reply_action), pi).addRemoteInput(input).setAllowGeneratedReplies(false).build()
    }

    /** a reply typed in the notification did not go out: the notification (same id, so the spinner stops) says why, and a tap opens the chat. Never a word of the typed text. */
    fun replyProblem(serverId: String, session: String, id: Int, kind: NoticeKind, note: ReplyNote, message: String?) {
        val text = ctx.getString(when (note) {
            ReplyNote.SECRET -> R.string.fs_n_reply_secret; ReplyNote.DANGER -> R.string.fs_n_reply_danger; ReplyNote.EMPTY -> R.string.fs_n_reply_empty; ReplyNote.FAILED -> R.string.fs_n_reply_failed
            ReplyNote.GUARD -> R.string.fs_n_reply_guard
        }, message.orEmpty())
        createChannels()
        val open = Intent(ctx, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(EXTRA_SERVER, serverId).putExtra(EXTRA_SESSION, session)
        val b = NotificationCompat.Builder(ctx, NotifyRules.channelOf(kind)).setSmallIcon(R.drawable.ic_stat_session).setContentTitle(session).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).setAutoCancel(true).setOnlyAlertOnce(true).setGroup(GROUP)
            .addExtras(chatExtras(NotifyRules.sessionKey(serverId, session), session, 1))
        try { NotificationManagerCompat.from(ctx).notify(id, b.build()) } catch (_: Exception) { }
    }

    /** one channel per kind; the old single channel "chat" goes (its settings would otherwise stay in the system settings as a dead entry). */
    private fun createChannels() {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel(NotifyRules.CHANNEL_OLD)
        NoticeKind.values().forEach { k ->
            val name = ctx.getString(when (k) { NoticeKind.CHOICE -> R.string.fs_n_channel_ask; NoticeKind.REPLY -> R.string.fs_n_channel_reply; NoticeKind.DONE -> R.string.fs_n_channel_done })
            nm.createNotificationChannel(NotificationChannel(NotifyRules.channelOf(k), name, NotifyRules.importanceOf(k)))
        }
    }

    /** takes the notifications of a chat away ([kind] null = all kinds), because the chat was opened or its question was answered. */
    fun dismiss(serverId: String, session: String, kind: NoticeKind? = null) {
        val nm = NotificationManagerCompat.from(ctx)
        val ids = if (kind == null) NotifyRules.idsOf(serverId, session) else listOf(NotifyRules.idOf(serverId, session, kind))
        try {
            if (activeChats().none { it.id in ids }) return // nothing of this chat is showing: the list asks this for every row it shows
            ids.forEach { nm.cancel(it) }; refreshSummary(nm, gone = ids)
        } catch (_: Exception) { }
    }

    /** The notifications of the chats as the system lists them (the summary is not one of them). */
    private fun activeChats(): List<Posted> = runCatching {
        ctx.getSystemService(NotificationManager::class.java).activeNotifications
            .filter { it.notification.group == GROUP && it.id != SUMMARY_ID }
            .mapNotNull { n -> n.notification.extras.let { e -> e.getString(EXTRA_KEY)?.let { Posted(n.id, it, e.getString(EXTRA_BOT) ?: it, e.getInt(EXTRA_COUNT, 1)) } } }
    }.getOrDefault(emptyList())

    /** "5 messages from 2 chats" over the single notifications from two chats on, with the count for the app icon; below that (or when the last one is gone) the summary goes. */
    private fun refreshSummary(nm: NotificationManagerCompat, add: Posted? = null, gone: Collection<Int> = emptyList()) {
        val s = summaryModel(activeChats(), add, gone, words())
        if (!NotifyRules.summaryNeeded(s.chats)) { nm.cancel(SUMMARY_ID); return }
        val open = PendingIntent.getActivity(ctx, SUMMARY_ID, Intent(ctx, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val channel = NotifyRules.channelOf(NoticeKind.DONE) // the quietest channel: the single notifications make the sound, not the summary
        val public = NotificationCompat.Builder(ctx, channel).setSmallIcon(R.drawable.ic_stat_session).setContentTitle(ctx.getString(R.string.app_name)).setContentText(s.text).build()
        val inbox = NotificationCompat.InboxStyle().setSummaryText(s.text).also { st -> s.lines.forEach { st.addLine(it) } }
        nm.notify(SUMMARY_ID, NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_session).setContentTitle(ctx.getString(R.string.app_name)).setContentText(s.text).setStyle(inbox).setNumber(s.messages)
            .setContentIntent(open).setAutoCancel(true).setGroup(GROUP).setGroupSummary(true).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public).build())
    }

    companion object {
        const val GROUP = "hc_chat_group"
        const val SUMMARY_ID = 17_120_013
        const val EXTRA_KEY = "hc_chat_key"
        const val EXTRA_BOT = "hc_chat_bot"
        const val EXTRA_COUNT = "hc_chat_count"
        const val EXTRA_SERVER = "hc_chat_server"
        const val EXTRA_SESSION = "hc_chat_session"
        const val EXTRA_CARD = "hc_chat_card"
        const val EXTRA_OPTION = "hc_chat_option"
        const val EXTRA_NOTIFICATION = "hc_chat_notification"
        const val EXTRA_KIND = "hc_chat_kind"
        const val KEY_REPLY = "hc_chat_reply"
    }
}
