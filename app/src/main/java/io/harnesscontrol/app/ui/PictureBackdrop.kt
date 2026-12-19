package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/** 0.9.5: the parts the picture preview and the picture editor have in common. */

/** The mean colour of [b] (opaque ARGB): the picture shrunk to 32 px on its long side, then to one pixel. */
fun averageArgb(b: ImageBitmap): Int {
    val src = b.asAndroidBitmap()
    val k = 32f / maxOf(src.width, src.height).coerceAtLeast(1)
    val small = if (k < 1f) Bitmap.createScaledBitmap(src, (src.width * k).toInt().coerceAtLeast(1), (src.height * k).toInt().coerceAtLeast(1), true) else src
    return Bitmap.createScaledBitmap(small, 1, 1, true).getPixel(0, 0) or (0xFF shl 24)
}

/**
 * What lies behind a picture that does not fill the whole area (another shape than the screen): the picture itself, blown up, strongly blurred and darkened. This is the picture's own mood, no glass of the interface.
 * Below Android 12 the blur does not exist ([PictureRules.blurWorks]); the area is then one calm dark colour taken from the picture.
 */
@Composable
fun PictureBackdrop(bmp: ImageBitmap?, modifier: Modifier = Modifier.fillMaxSize()) {
    val solid = remember(bmp) { bmp?.let { Color(PictureRules.backdropColor(averageArgb(it))) } ?: Color(ThemaWerte.BILDSEITE_GRUND) }
    Box(modifier.background(solid)) {
        if (bmp != null && PictureRules.blurWorks(Build.VERSION.SDK_INT)) {
            Image(bmp, null, Modifier.fillMaxSize().blur(48.dp, BlurredEdgeTreatment.Unbounded), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = ThemaWerte.BILDSEITE_ABDUNKELN)))
        }
    }
}

/**
 * Blocks the screen below while a full-screen layer is up: the layer has a pointer input of its own, so that touches do not reach what lies behind it. It consumes nothing: a layer that consumes every touch after its children
 * cancels their gestures (the picture viewer lost pinch and one-finger moves to it until 0.9.5).
 */
fun Modifier.swallowTouches(): Modifier = pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }

private tailrec fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }

/**
 * White icons in the status bar and the navigation bar, and a navigation bar without its own colour, as long as this is in the composition: the layer is dark and reaches under both bars.
 * What the window had is put back when it goes.
 */
@Composable
fun LightSystemBarIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        val w = view.context.activity()?.window
        val c = w?.let { WindowCompat.getInsetsController(it, view) }
        val lightStatus = c?.isAppearanceLightStatusBars; val lightNav = c?.isAppearanceLightNavigationBars
        val navColor = w?.navigationBarColor
        val enforced = if (Build.VERSION.SDK_INT >= 29) w?.isNavigationBarContrastEnforced else null
        c?.isAppearanceLightStatusBars = false; c?.isAppearanceLightNavigationBars = false
        w?.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) w?.isNavigationBarContrastEnforced = false
        onDispose {
            if (c != null && lightStatus != null) c.isAppearanceLightStatusBars = lightStatus
            if (c != null && lightNav != null) c.isAppearanceLightNavigationBars = lightNav
            if (navColor != null) w?.navigationBarColor = navColor
            if (enforced != null) w?.isNavigationBarContrastEnforced = enforced
        }
    }
}
