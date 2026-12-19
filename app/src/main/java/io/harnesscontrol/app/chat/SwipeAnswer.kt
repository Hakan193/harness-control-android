package io.harnesscontrol.app.chat

import io.harnesscontrol.app.voice.auto.isDangerous

/** Which swipe may answer which card: right = allow, left = deny, only on a yes/no card. What the auto mode counts as dangerous is never allowed by a swipe (only denied). */
object SwipeAnswer {
    /** The option a swipe answers with, or null when this swipe may not answer [card]. */
    fun optionFor(card: Card, right: Boolean): CardOption? {
        if (layoutOf(card) != CardLayout.YES_NO) return null
        if (right && isDangerous(card)) return null
        return card.options.firstOrNull { it.role == if (right) OptionRole.ALLOW else OptionRole.DENY }
    }

    /** True when a right swipe is refused only because of the danger (the screen then says why). */
    fun refusedAsDangerous(card: Card, right: Boolean): Boolean = right && layoutOf(card) == CardLayout.YES_NO && isDangerous(card)
}
