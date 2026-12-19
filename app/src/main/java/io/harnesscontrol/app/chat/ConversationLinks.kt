package io.harnesscontrol.app.chat

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.harnesscontrol.app.BubbleActivity
import io.harnesscontrol.app.MainActivity
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.FunktionSchalterC
import io.harnesscontrol.app.core.TimeFormat

/** W4 (0.9.2): the name a chat has as an Android shortcut ("hcchat|<server>|<session>"), and the way back; no Android classes, so the JVM tests hold it. */
object ChatShortcutId {
    private const val PREFIX = "hcchat|"
    /** The category of the shortcuts the system share sheet may offer as targets (shortcuts.xml, share-target). */
    const val SHARE_CATEGORY = "io.harnesscontrol.app.category.SHARE_CHAT"

    fun of(ref: ChatRef): String = PREFIX + ref.serverId + "|" + ref.session

    /** The chat a shortcut id names, or null for anything else (a static shortcut of the icon, a foreign id). */
    fun parse(id: String?): ChatRef? {
        if (id == null || !id.startsWith(PREFIX)) return null
        val rest = id.removePrefix(PREFIX)
        val at = rest.lastIndexOf('|')
        if (at <= 0 || at == rest.length - 1) return null
        return ChatRef(rest.substring(0, at), rest.substring(at + 1))
    }
}

/**
 * What the widget shows: how many chats work and how many wait for an answer. 0.9.5: only the chats of servers whose link is live are counted; [note] is the worst link of the others (lost before unchecked),
 * null if every link is live. [showCounts] false = no server is live, so the numbers would only be old news: the widget then shows the note alone.
 */
class WidgetSummary(val working: Int, val waiting: Int, val note: Link? = null, val showCounts: Boolean = true) {
    companion object {
        /** From (state, open cards) of every chat of every connected server. */
        fun of(chats: List<Pair<RunState?, Int>>) = WidgetSummary(chats.count { it.first == RunState.WORKING }, chats.count { it.second > 0 })

        /** From the link and the (state, open cards) of the chats of every connected server. */
        fun ofLinks(servers: List<Pair<Link, List<Pair<RunState?, Int>>>>): WidgetSummary {
            val live = servers.filter { it.first is Link.Live }.flatMap { it.second }
            val others = servers.map { it.first }.filter { it !is Link.Live }
            return WidgetSummary(live.count { it.first == RunState.WORKING }, live.count { it.second > 0 }, others.firstOrNull { it is Link.Lost } ?: others.firstOrNull(), showCounts = others.size < servers.size || servers.isEmpty())
        }
    }
}

/**
 * W4: the links of the chats to Android. A chat is published as a long-lived conversation shortcut (a person with the bot's name and picture): the notification of the chat refers to it, which makes Android treat it as a
 * conversation (the conversation section of the shade, priority and bubble settings per conversation), and the system share sheet offers it as a target ([ChatShortcutId.SHARE_CATEGORY]). The notification may be a bubble.
 * Everything here is off with the switch [FunktionSchalterC.W4].
 */
object ConversationLinks {
    private fun on(ctx: Context) = FunktionSchalterC.an(ctx, FunktionSchalterC.W4)

    private fun open(ctx: Context, ref: ChatRef) = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
        .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(ChatNotifier.EXTRA_SERVER, ref.serverId).putExtra(ChatNotifier.EXTRA_SESSION, ref.session)

    private fun person(name: String, ref: ChatRef, picture: Bitmap?) = Person.Builder().setName(name).setKey(ChatShortcutId.of(ref)).setBot(true).apply { picture?.let { setIcon(IconCompat.createWithBitmap(it)) } }.build()

    /** Publishes (or renews) the shortcut of a chat. Returns its id, or null if the switch is off or the system refuses. */
    fun publish(ctx: Context, ref: ChatRef, name: String, picture: Bitmap?): String? {
        if (!on(ctx)) return null
        val id = ChatShortcutId.of(ref)
        return try {
            val info = ShortcutInfoCompat.Builder(ctx, id)
                .setShortLabel(name.take(24).ifBlank { ref.session }).setLongLabel(name.take(60).ifBlank { ref.session })
                .setIcon(picture?.let { IconCompat.createWithAdaptiveBitmap(it) } ?: IconCompat.createWithResource(ctx, R.mipmap.ic_launcher))
                .setIntent(open(ctx, ref)).setLongLived(true).setPerson(person(name, ref, picture)).setLocusId(LocusIdCompat(id))
                .setCategories(setOf(ChatShortcutId.SHARE_CATEGORY)).build()
            ShortcutManagerCompat.pushDynamicShortcut(ctx, info)
            id
        } catch (_: Exception) {
            null // too many shortcuts, a locked profile ...: the notification then simply is no conversation
        }
    }

    /** Makes the notification a conversation (shortcut, locus) and, where the user allows bubbles, a bubble that opens the chat. */
    fun decorate(ctx: Context, b: NotificationCompat.Builder, ref: ChatRef, name: String, picture: Bitmap?) {
        val id = publish(ctx, ref, name, picture) ?: return
        b.setShortcutId(id).setLocusId(LocusIdCompat(id))
        try {
            val intent = PendingIntent.getActivity(ctx, id.hashCode(), Intent(ctx, BubbleActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(ChatNotifier.EXTRA_SERVER, ref.serverId).putExtra(ChatNotifier.EXTRA_SESSION, ref.session), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val icon = picture?.let { IconCompat.createWithAdaptiveBitmap(it) } ?: IconCompat.createWithResource(ctx, R.drawable.ic_stat_session)
            b.setBubbleMetadata(NotificationCompat.BubbleMetadata.Builder(id).setIntent(intent).setIcon(icon).setDesiredHeight(600).setAutoExpandBubble(false).setSuppressNotification(false).build())
        } catch (_: Exception) { /* no bubble: the conversation notification stays */ }
    }

    /** The chat that is meant by a share-target pick: the id the system adds to the share intent. */
    fun shareTarget(intent: Intent): ChatRef? = ChatShortcutId.parse(intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID))

    /** Renews the shortcut of a chat that just had a message (Android orders the share targets by use). */
    fun touch(ctx: Context, serverId: String, e: ChannelEvent) {
        if (e !is ChannelEvent.Message) return
        val inst = ChatHub.chats[serverId]?.state?.instances?.get(e.session) ?: return
        publish(ctx, ChatRef(serverId, e.session), inst.title?.takeIf { it.isNotBlank() } ?: e.session, inst.picture?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() })
    }
}

/** The widget "Harness Control": how many chats work and how many wait for an answer; a tap opens the app. Refreshed by [refresh] whenever a state changes (throttled). */
class ChatWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = ids.forEach { mgr.updateAppWidget(it, views(ctx)) }

    companion object {
        private var last = 0L

        fun summary(): WidgetSummary = WidgetSummary.ofLinks(ChatHub.chats.values.map { c -> c.link to c.state.instances.keys.map { s -> c.state.instances[s]?.state to c.state.openCards(s).size } })

        fun views(ctx: Context): RemoteViews {
            val s = summary()
            val v = RemoteViews(ctx.packageName, R.layout.widget_chat)
            v.setTextViewText(R.id.widget_line_working, ctx.resources.getQuantityString(R.plurals.c092_widget_working, s.working, s.working))
            v.setTextViewText(R.id.widget_line_waiting, ctx.resources.getQuantityString(R.plurals.c092_widget_waiting, s.waiting, s.waiting))
            val counts = if (s.showCounts) View.VISIBLE else View.GONE
            v.setViewVisibility(R.id.widget_line_working, counts); v.setViewVisibility(R.id.widget_line_waiting, counts)
            val note = s.note
            val at = when (note) { is Link.Lost -> note.lastMs; is Link.Unchecked -> note.lastMs; else -> null }
            val text = when {
                note is Link.Lost -> at?.let { ctx.getString(R.string.status_disconnected_since, TimeFormat.hm(it)) } ?: ctx.getString(R.string.status_disconnected)
                note is Link.Unchecked -> at?.let { ctx.getString(R.string.status_unchecked_since, TimeFormat.hm(it)) } ?: ctx.getString(R.string.status_unchecked)
                else -> ""
            }
            v.setTextViewText(R.id.widget_line_link, text); v.setViewVisibility(R.id.widget_line_link, if (note == null) View.GONE else View.VISIBLE)
            v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            return v
        }

        /** Redraws all placed widgets, at most every 2 seconds; nothing at all if none is placed or the switch is off. */
        fun refresh(ctx: Context, now: Long = System.currentTimeMillis(), force: Boolean = false) {
            if (!FunktionSchalterC.an(ctx, FunktionSchalterC.W4) || (!force && now - last < 2_000)) return
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, ChatWidget::class.java))
            if (ids.isEmpty()) return
            last = now
            ids.forEach { mgr.updateAppWidget(it, views(ctx)) }
        }
    }
}
