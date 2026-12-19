package io.harnesscontrol.app.voice.auto

import io.harnesscontrol.app.chat.Card

private val DANGER = Regex(
    "(lösch|entfern|überschreib|zurücksetz|beend|abschalt|herunterfahr|produktion|bypass|" +
        "delet|remov|overwrit|\\brm\\b|\\bdrop\\b|\\bkill\\b|\\bsudo\\b|\\bchmod\\b|\\bchown\\b|\\bmkfs\\b|\\bshutdown\\b|\\breboot\\b|\\bdeploy|production|" +
        "--force|\\s-f\\b|reset --hard|\\bpush\\b|\\bformat\\b|truncate)",
    RegexOption.IGNORE_CASE,
)

/** A question whose "yes" can destroy or publish something: deleting, overwriting, deploying, force, bypass. For these the voice needs a second confirmation. Deliberately broad: a false alarm costs one more word. */
fun isDangerous(card: Card): Boolean = DANGER.containsMatchIn(card.title) || card.context.any { DANGER.containsMatchIn(it) }
