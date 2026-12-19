package io.harnesscontrol.app.chat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.harnesscontrol.app.MainActivity
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.FunktionSchalterC
import io.harnesscontrol.app.core.TimeFormat
import io.harnesscontrol.app.ui.Sessions
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The words of the live display, in the language of the app. [lost] and [unchecked] (0.9.5) get the time of the last proof of the link (ms, 0 = not known). */
class LiveWords(
    val working: String, val done: String, val failed: String, val aborted: String, val shortWorking: String,
    val lost: (Long) -> String = { "" }, val unchecked: (Long) -> String = { "" },
    val toolWord: (ToolKind) -> String?,
)

/** What one live notification says; [line] is for the private version only (the lock screen gets the public one). */
class LiveText(val title: String, val state: String, val line: String?, val shortText: String)

/** W2: the texts of the live display, a pure function so the JVM tests can hold them. */
fun liveText(u: LiveUpdate, bot: String, w: LiveWords): LiveText {
    val state = when (u.phase) {
        LivePhase.WORKING -> w.working; LivePhase.DONE -> w.done; LivePhase.FAILED -> w.failed; LivePhase.ABORTED -> w.aborted
        LivePhase.LOST -> w.lost(u.atMs); LivePhase.UNCHECKED -> w.unchecked(u.atMs); LivePhase.NONE -> ""
    }
    val t = u.tool.takeIf { u.phase == LivePhase.WORKING }
    val word = t?.let { w.toolWord(ToolActivityRules.kindOf(it.tool)) ?: it.tool }
    val line = t?.let { listOfNotNull(word, it.target.takeIf { x -> x.isNotBlank() }).joinToString(" \u00b7 ") }
    return LiveText(bot, state, line, if (u.phase == LivePhase.WORKING) w.shortWorking else state.take(7))
}

/**
 * W2 (0.9.2): the live display in the status bar: while an agent works one ongoing notification "<bot>: working, <tool> <file>" with the button Stop and a running time; on Android 16 it asks to
 * be a "live update" (promoted ongoing notification, progress style), below that it is the ordinary ongoing notification. When the turn ends the same notification says finished, failed or stopped
 * and goes away by itself. A muted chat and the quiet hours are respected (same rules as every chat notification). Off with the switch [FunktionSchalterC.W2].
 */
object LiveStatus {
    private val model = LiveModel()
    @Volatile private var app: Context? = null
    private var ticker: Job? = null

    fun init(ctx: Context) { app = ctx.applicationContext }

    /** Called for every event of a chat connection. */
    fun onEvent(serverId: String, e: ChannelEvent) {
        val ctx = app ?: return
        if (e is ChannelEvent.StateChanged || e is ChannelEvent.CardOpened || e is ChannelEvent.CardResolved || e is ChannelEvent.Snapshot || e is ChannelEvent.SessionRemoved) ChatWidget.refresh(ctx) // W4 (own switch inside)
        ConversationLinks.touch(ctx, serverId, e) // W4 (own switch inside)
        if (!FunktionSchalterC.an(ctx, FunktionSchalterC.W2)) return
        val ups = synchronized(model) { model.apply(serverId, e, System.currentTimeMillis()) }
        ups.forEach { post(ctx, it) }
        ensureTicker()
    }

    /** 0.9.5: the link to a server changed ([ServerChat.link]): a turn that looked like work is not shown as current while the link is not proven; when it is back it is shown again (or taken away by the snapshot). */
    fun onLink(serverId: String, link: Link) {
        val ctx = app ?: return
        ChatWidget.refresh(ctx, force = true) // W4 (own switch inside): the widget must not keep saying "working" either
        if (!FunktionSchalterC.an(ctx, FunktionSchalterC.W2)) return
        val ups = synchronized(model) {
            when (link) {
                is Link.Live -> model.restore(serverId)
                is Link.Unchecked -> model.hold(serverId, LivePhase.UNCHECKED, link.lastMs ?: 0)
                is Link.Lost -> model.hold(serverId, LivePhase.LOST, link.lastMs ?: 0)
            }
        }
        ups.forEach { post(ctx, it) }
        ensureTicker()
    }

    private fun ensureTicker() {
        if (ticker?.isActive == true || synchronized(model) { !model.busy }) return
        ticker = Sessions.scope.launch {
            while (true) {
                delay(5_000)
                val ctx = app ?: break
                val ups = synchronized(model) { model.tick(System.currentTimeMillis()) }
                ups.forEach { post(ctx, it) }
                if (synchronized(model) { !model.busy }) break
            }
        }
    }

    private const val CHANNEL = "live_status"
    private fun idOf(serverId: String, session: String) = ("live|$serverId|$session").hashCode()

    private fun words(ctx: Context) = LiveWords(
        ctx.getString(R.string.c092_live_working), ctx.getString(R.string.c092_live_done), ctx.getString(R.string.c092_live_failed), ctx.getString(R.string.c092_live_aborted), ctx.getString(R.string.c092_live_short),
        lost = { at -> if (at > 0) ctx.getString(R.string.status_disconnected_since, TimeFormat.hm(at)) else ctx.getString(R.string.status_disconnected) },
        unchecked = { at -> if (at > 0) ctx.getString(R.string.status_unchecked_since, TimeFormat.hm(at)) else ctx.getString(R.string.status_unchecked) },
    ) { k -> when (k) {
        ToolKind.READ -> ctx.getString(R.string.c092_tool_read); ToolKind.EDIT -> ctx.getString(R.string.c092_tool_edit); ToolKind.WRITE -> ctx.getString(R.string.c092_tool_write)
        ToolKind.RUN -> ctx.getString(R.string.c092_tool_run); ToolKind.SEARCH -> ctx.getString(R.string.c092_tool_search); ToolKind.WEB -> ctx.getString(R.string.c092_tool_web)
        ToolKind.TASK -> ctx.getString(R.string.c092_tool_task); ToolKind.OTHER -> null
    } }

    private fun post(ctx: Context, u: LiveUpdate) {
        val nm = NotificationManagerCompat.from(ctx)
        val id = idOf(u.serverId, u.session)
        if (u.phase == LivePhase.NONE) { nm.cancel(id); return }
        if (!nm.areNotificationsEnabled() || NotifySettings(ctx).silentNow(u.serverId, u.session)) { nm.cancel(id); return }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.c092_live_channel), NotificationManager.IMPORTANCE_LOW))
        val inst = ChatHub.chats[u.serverId]?.state?.instances?.get(u.session)
        val t = liveText(u, inst?.title?.takeIf { it.isNotBlank() } ?: u.session, words(ctx))
        try { nm.notify(id, build(ctx, u, id, t)) } catch (_: Exception) { /* the display is a courtesy: whatever the system refuses must not touch the stream */ }
    }

    private fun build(ctx: Context, u: LiveUpdate, id: Int, t: LiveText): Notification {
        val working = u.phase == LivePhase.WORKING
        val open = PendingIntent.getActivity(
            ctx, id, Intent(ctx, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(ChatNotifier.EXTRA_SERVER, u.serverId).putExtra(ChatNotifier.EXTRA_SESSION, u.session),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getBroadcast(
            ctx, id + 1, Intent(ctx, LiveStopReceiver::class.java).putExtra(ChatNotifier.EXTRA_SERVER, u.serverId).putExtra(ChatNotifier.EXTRA_SESSION, u.session),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = listOfNotNull(t.state, t.line).joinToString(" \u00b7 ")
        val public = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_stat_session).setContentTitle(ctx.getString(R.string.app_name)).setContentText(t.state).build()
        if (working && Build.VERSION.SDK_INT >= 36) return promoted(ctx, u, t, text, open, stop, public)
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_session).setContentTitle(t.title).setContentText(text).setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public).setOnlyAlertOnce(true).setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (working) b.setOngoing(true).setWhen(u.sinceMs).setShowWhen(true).setUsesChronometer(true).setProgress(0, 0, true).addAction(0, ctx.getString(R.string.c092_live_stop), stop)
        else b.setOngoing(false).setAutoCancel(true).setTimeoutAfter(if (u.phase == LivePhase.DONE) 20_000L else 10 * 60_000L).setWhen(System.currentTimeMillis()).setShowWhen(true)
        return b.build()
    }

    /** Android 16: a "live update" (promoted ongoing notification): progress style without a bar value, short text in the status bar chip, chronometer, the Stop button. Asked for, not guaranteed: the user may switch it off. */
    private fun promoted(ctx: Context, u: LiveUpdate, t: LiveText, text: String, open: PendingIntent, stop: PendingIntent, public: Notification): Notification {
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_session).setContentTitle(t.title).setContentText(text).setContentIntent(open)
            .setOngoing(true).setWhen(u.sinceMs).setShowWhen(true).setUsesChronometer(true).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(public).setShortCriticalText(t.shortText)
            .setStyle(Notification.ProgressStyle().setProgressIndeterminate(true))
            .addAction(Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_stat_session), ctx.getString(R.string.c092_live_stop), stop).build())
        b.extras.putBoolean("android.requestPromotedOngoing", true)
        return b.build()
    }
}

/** The Stop button of the live display: stops the turn like the stop button of the chat. Not exported: only the notification's own button reaches it. */
class LiveStopReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val server = i.getStringExtra(ChatNotifier.EXTRA_SERVER) ?: return
        val session = i.getStringExtra(ChatNotifier.EXTRA_SESSION) ?: return
        val pending = goAsync()
        Sessions.scope.launch {
            try { ChatHub.chats[server]?.stopInstance(session) } finally { pending.finish() }
        }
    }
}
