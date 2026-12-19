package io.harnesscontrol.app.ui

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.harnesscontrol.app.MainActivity
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatNotifier

/** Feinschliff 24: the tile of the quick settings. A tap opens the app in the chat opened last, or in the chat list when there is none (same way in as a tap on a notification). */
class ChatTile : TileService() {
    override fun onStartListening() {
        val t = qsTile ?: return
        t.state = Tile.STATE_INACTIVE
        t.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = getString(if (LastChat.load(this) != null) R.string.fs_t_tile_last else R.string.fs_t_tile_list)
        t.updateTile()
    }

    override fun onClick() {
        val open = Intent(this, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        LastChat.load(this)?.let { open.putExtra(ChatNotifier.EXTRA_SERVER, it.serverId).putExtra(ChatNotifier.EXTRA_SESSION, it.session) }
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else @Suppress("DEPRECATION") startActivityAndCollapse(open)
    }
}
