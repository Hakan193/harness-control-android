package io.harnesscontrol.app.core

import android.content.Context
import android.provider.Settings

/** 0.9.2: "reduce motion". The system setting "remove animations" (or the animator scale set to 0 in the developer options) is the user's wish: no sliding, no moving clock. */
fun motionReduced(animatorScale: Float): Boolean = animatorScale == 0f

fun motionReduced(ctx: Context): Boolean = motionReduced(Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f))

/** Motion is shown when its switch is on (page "Funktionen") and the system does not ask for less. */
fun motionOn(switchOn: Boolean, reduced: Boolean): Boolean = switchOn && !reduced

/**
 * 0.9.5: "reduce effects", one switch, on from the factory (switchable). With it on, what only decorates stops while the phone is in power-saver mode (the movement of the clock: the dial stands at the right
 * time and the hands move once a minute); with it off, the effects run as always. The system setting "remove animations" is a separate wish and still wins ([motionReduced]).
 */
fun effectsReduced(switchOn: Boolean, powerSave: Boolean): Boolean = switchOn && powerSave

fun powerSaveOn(ctx: Context): Boolean = (ctx.getSystemService(android.os.PowerManager::class.java))?.isPowerSaveMode == true

fun motionOn(ctx: Context, schluessel: String): Boolean = motionOn(FunktionSchalterB.an(ctx, schluessel), motionReduced(ctx))
