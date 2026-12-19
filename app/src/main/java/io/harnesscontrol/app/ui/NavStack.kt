package io.harnesscontrol.app.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

private val NAV_EASING = CubicBezierEasing(0.22f, 0.4f, 0f, 1f)

/**
 * 0.9.2 F3: the screens with motion. A deeper page pushes in from the right while the page below moves a quarter away and dims; Back (button or edge swipe) reverses it, and with the swipe the
 * system's preview follows the finger (predictive back: the transition is sought, not played). The pages themselves are made by [content]; [onBack] is told where an accepted back swipe leads.
 * [haptic]: one tick when a back swipe is accepted. [animated] false (switch off, or "remove animations" of the system): the page is changed at once.
 */
@Composable
fun NavStack(screen: Screen, animated: Boolean, haptic: Boolean, onBack: (Screen) -> Unit, content: @Composable (Screen) -> Unit) {
    val key = navKeyOf(screen)
    val screens = remember { HashMap<NavKey, Screen>() }
    screens[key] = screen // the page that is leaving keeps the object it was made from
    val state = remember { SeekableTransitionState(key) }
    val transition = rememberTransition(state, label = "nav")
    LaunchedEffect(key, animated) {
        if (state.currentState == key && state.targetState == key) return@LaunchedEffect
        if (animated) { io.harnesscontrol.app.chat.UiMotion.moveFor(NAV_MS.toLong()); state.animateTo(key, tween(NAV_MS, easing = NAV_EASING)) } else state.snapTo(key) // 0.9.5: events of the stream wait until the page has arrived
    }
    val feel = LocalHapticFeedback.current
    val back = backTarget(screen)
    PredictiveBackHandler(enabled = back != null) { progress ->
        val to = back!!; val toKey = navKeyOf(to)
        screens.getOrPut(toKey) { to }
        try {
            if (animated) progress.collect { io.harnesscontrol.app.chat.UiMotion.moveFor(120); state.seekTo(it.progress, toKey) } else progress.collect { }
            if (haptic) feel.performHapticFeedback(HapticFeedbackType.GestureEnd)
            onBack(to) // the LaunchedEffect above plays the rest from where the finger left it
        } catch (e: CancellationException) {
            state.snapTo(key)
            throw e
        }
    }
    val parallax = with(LocalDensity.current) { PARALLAX_DP.dp.roundToPx() }
    transition.AnimatedContent(
        transitionSpec = {
            val linear = tween<androidx.compose.ui.unit.IntOffset>(NAV_MS, easing = LinearEasing) // the pace comes from the fraction (animateTo above), so that a finger and the animation agree
            val fade = tween<Float>(NAV_MS, easing = LinearEasing)
            when (navDirection(initialState, targetState)) {
                NavDirection.PUSH -> (slideInHorizontally(linear) { it }) togetherWith (slideOutHorizontally(linear) { -(it * PUSH_AWAY).toInt() } + fadeOut(fade, targetAlpha = 0.55f))
                NavDirection.POP -> ContentTransform(slideInHorizontally(linear) { -parallax } + fadeIn(fade, initialAlpha = 0.55f), slideOutHorizontally(linear) { it }, targetContentZIndex = -1f)
                NavDirection.FADE -> fadeIn(tween(180)) togetherWith fadeOut(tween(120))
            }
        },
        contentKey = { it },
    ) { k -> content(screens[k] ?: screen) }
}

/** 0.9.2 F5: a row of the list that slides to its new place and fades in and out (unless the switch is off or the system asks for less motion). */
@Composable
fun androidx.compose.foundation.lazy.LazyItemScope.rowMotion(): androidx.compose.ui.Modifier {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return if (io.harnesscontrol.app.core.motionOn(ctx, io.harnesscontrol.app.core.FunktionSchalterB.UEBERGAENGE)) androidx.compose.ui.Modifier.animateItem() else androidx.compose.ui.Modifier
}
