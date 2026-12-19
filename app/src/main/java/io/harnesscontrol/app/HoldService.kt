package io.harnesscontrol.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.harnesscontrol.app.voice.auto.AutoLink
import io.harnesscontrol.app.voice.auto.MediaKeys

/**
 * Foreground service with two jobs. 1: while a terminal is open it keeps the process alive, so Android does not
 * stop the connection when the screen goes off or the app is in the background. The session itself lives in [io.harnesscontrol.app.ui.Sessions].
 * 2: while the automatic (hands-free) mode runs it is the reason the microphone may stay open with the screen off (service type "microphone"), it shows
 * a notification with the button "Auto off", and it holds the media session that gets the keys of the steering wheel and Bluetooth ([MediaKeys]).
 * It ends when neither job is left.
 */
class HoldService : Service() {
    private var hold = false
    private var auto = false
    private var keys: MediaKeys? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_AUTO_ON -> auto = true
            ACTION_AUTO_OFF -> auto = false
            ACTION_HOLD_OFF -> hold = false
            ACTION_AUTO_BUTTON -> { AutoLink.off(); return START_NOT_STICKY }
            else -> hold = true
        }
        autoActive = auto
        if (!hold && !auto) { keys?.release(); keys = null; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.hold_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(if (auto) R.string.hold_text_auto else R.string.hold_text)) // no server name: it would show on the lock screen
            .setContentIntent(open)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        if (auto) b.addAction(0, getString(R.string.hold_auto_off), PendingIntent.getService(this, 1, Intent(this, HoldService::class.java).setAction(ACTION_AUTO_BUTTON), PendingIntent.FLAG_IMMUTABLE))
        val n: Notification = b.build()
        // Android 14: the microphone may only be used in the background by a service of the type "microphone", and only if the permission is already granted
        // (the chat screen asks for it before it calls autoOn); without it the system refuses and the service runs with its old type.
        if (Build.VERSION.SDK_INT >= 34) {
            val base = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (auto) try { startForeground(ID, n, base or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) } catch (_: SecurityException) { startForeground(ID, n, base) } else startForeground(ID, n, base)
        } else startForeground(ID, n)
        if (auto && keys == null) keys = MediaKeys(this, { AutoLink.phase() }, { AutoLink.press(it) })
        if (!auto) { keys?.release(); keys = null }
        return START_NOT_STICKY
    }

    override fun onDestroy() { keys?.release(); keys = null; autoActive = false; super.onDestroy() }

    companion object {
        private const val CHANNEL = "session"
        private const val ID = 1
        private const val ACTION_AUTO_ON = "io.harnesscontrol.app.AUTO_ON"
        private const val ACTION_AUTO_OFF = "io.harnesscontrol.app.AUTO_OFF"
        private const val ACTION_HOLD_OFF = "io.harnesscontrol.app.HOLD_OFF"
        private const val ACTION_AUTO_BUTTON = "io.harnesscontrol.app.AUTO_BUTTON"

        /** True while the automatic mode needs the service: [stop] then only gives up the connection job. */
        @Volatile var autoActive = false; private set

        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, HoldService::class.java))
        fun stop(ctx: Context) {
            if (autoActive) ctx.startService(Intent(ctx, HoldService::class.java).setAction(ACTION_HOLD_OFF))
            else ctx.stopService(Intent(ctx, HoldService::class.java))
        }

        /** The automatic mode starts / ends: call after the microphone permission is granted. */
        fun autoOn(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, HoldService::class.java).setAction(ACTION_AUTO_ON))
        fun autoOff(ctx: Context) { if (autoActive) ctx.startService(Intent(ctx, HoldService::class.java).setAction(ACTION_AUTO_OFF)) }
    }
}
