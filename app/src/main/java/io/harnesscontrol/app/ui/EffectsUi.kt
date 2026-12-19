package io.harnesscontrol.app.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import io.harnesscontrol.app.core.powerSaveOn

/** 0.9.5: whether the phone is in power-saver mode right now; follows the system's switch while the composable is on the screen. */
@Composable
fun rememberPowerSave(): Boolean {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(powerSaveOn(ctx)) }
    DisposableEffect(ctx) {
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { on = powerSaveOn(c) } }
        ContextCompat.registerReceiver(ctx, r, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        on = powerSaveOn(ctx)
        onDispose { ctx.unregisterReceiver(r) }
    }
    return on
}
