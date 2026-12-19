package io.harnesscontrol.app.chat

/** What a notification may be about. Terminal output, state changes, "done" and the echo of our own text are never one of these. */
enum class NoticeKind { REPLY, CHOICE, DONE }

/** The answer buttons a notification may carry for a card (yes/no only; see [quickAnswer]). */
class CardAction(val cardId: String, val allowId: String, val denyId: String)

/** [text] (the message, or the question of a card with [options]) is for the private version of the notification only ([notificationModel]); the public version never shows it, and a push does not carry it. */
class Notice(val kind: NoticeKind, val session: String, val act: CardAction? = null, val text: String = "", val options: List<String> = emptyList(), val roles: List<OptionRole> = emptyList())

/** The options of a notice as the notification says them: the two answers of a relay approval card in the words of the app ([allow], [deny]; the service writes its own language), any other label as it came. */
fun noticeOptions(n: Notice, allow: String, deny: String): List<String> =
    n.options.mapIndexed { i, label -> when (n.roles.getOrNull(i)) { OptionRole.ALLOW -> allow; OptionRole.DENY -> deny; else -> label } }

/** [OptionRole.ALLOW] / [OptionRole.DENY] only for the two answers of a relay approval card (see [ApprovalWords]); every other option has no role here, so its label stays. */
private fun relayRoles(card: Card): List<OptionRole> = card.options.map { o -> if (ApprovalWords.isAllow(card, o)) OptionRole.ALLOW else if (ApprovalWords.isDeny(card, o)) OptionRole.DENY else OptionRole.NONE }
private fun choiceNotice(card: Card) = Notice(NoticeKind.CHOICE, card.session, quickAnswer(card), questionText(card), card.options.map { it.label }, relayRoles(card))

private val READ_ONLY = setOf("Read", "Glob", "Grep", "LS")
private val SECRET_WORDS = listOf(".env", ".ssh", "id_rsa", "id_ed25519", "id_ecdsa", "secret", "credential", "token", "password", "passwd", "shadow", ".pem", ".key", ".aws", ".gnupg", ".netrc", "kubeconfig")
private val SHELL_OK = Regex("^(ls|pwd|date|whoami|wc|git status|git diff|git log|git branch|git show)( [A-Za-z0-9_./=:@%+,~-]+)*$")
private val COMMAND = Regex(""""command"\s*:\s*"([^"\\]*)"""")
/** The line the service writes for a Bash card (`readable_request`); it cuts a command at [SERVICE_CUT] characters. */
private val READABLE_COMMAND = Regex("^Befehl ausführen: (.*)$", RegexOption.MULTILINE)
private const val SERVICE_CUT = 240

/**
 * The yes/no buttons a notification may carry for [card], or null (then the notification only opens the app). Only a relay approval card (the service writes "Allow <tool>?") qualifies,
 * and only for tools that read and do not change anything: Read, Glob, Grep, LS, and a short list of harmless shell commands without any special character. Everything unclear is refused:
 * a card read off the terminal screen, a tool that writes, input the service cut off, a path or word that looks like a secret.
 */
fun quickAnswer(card: Card): CardAction? {
    if (!card.actionable || card.fromTerminal || layoutOf(card) != CardLayout.YES_NO) return null
    val tool = ApprovalWords.toolOf(card) ?: return null
    val allow = card.options.firstOrNull { it.role == OptionRole.ALLOW } ?: return null
    val deny = card.options.firstOrNull { it.role == OptionRole.DENY } ?: return null
    val text = card.context.joinToString("\n")
    if (SECRET_WORDS.any { it in text.lowercase() }) return null
    val ok = when (tool) {
        in READ_ONLY -> true
        "Bash" -> (COMMAND.find(text)?.groupValues?.get(1) ?: READABLE_COMMAND.find(text)?.groupValues?.get(1)?.takeIf { it.length < SERVICE_CUT })?.let { SHELL_OK.matches(it) } == true // a command of 240 characters may be cut off: not answered blind
        else -> false
    }
    return if (ok) CardAction(card.id, allow.id, deny.id) else null
}

/**
 * Whether [e], arriving on top of [before], is worth a notification: a new reply of the assistant, or a new open card.
 * Replays (same id again) are not new. The text travels along for the private version of the notification; it shows it unless the user switched that off.
 */
fun noticeFor(before: ChatState, e: ChannelEvent): Notice? = when (e) {
    is ChannelEvent.Message ->
        if (e.sender == Sender.ASSISTANT && before.items(e.session).none { it.id == e.id }) Notice(NoticeKind.REPLY, e.session, text = e.text) else null
    is ChannelEvent.CardOpened ->
        if (before.items(e.card.session).none { it.id == e.card.id }) choiceNotice(e.card) else null
    is ChannelEvent.Snapshot -> e.cards.firstOrNull { c -> before.items(c.session).none { it.id == c.id } }?.let { choiceNotice(it) }
    else -> null
}
