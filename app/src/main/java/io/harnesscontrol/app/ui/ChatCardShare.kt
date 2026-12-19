package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.ApprovalWords
import io.harnesscontrol.app.chat.Card
import io.harnesscontrol.app.chat.Resolution
import io.harnesscontrol.app.chat.SecretGuard
import io.harnesscontrol.app.chat.letterOf

/**
 * Feinschliff 7 (cards): a card is text like any message, so it can be copied and shared: the question (with the readable lines of an approval: tool, command), the lettered options,
 * and, if it was answered, the answer ([allowed] / [denied] for an approval, else the chosen options or the own text). A secret in it is masked like in every text that leaves the app.
 */
fun cardShareText(card: Card, res: Resolution?, allowed: String = "erlaubt", denied: String = "abgelehnt", answer: String = "Antwort"): String {
    val lines = ArrayList<String>()
    lines += card.title
    lines += ApprovalWords.readableContext(card)
    card.options.forEachIndexed { i, o -> if (ApprovalWords.toolOf(card) == null) lines += letterOf(i) + ") " + o.label }
    if (res != null) {
        val chosen = res.selected.mapNotNull { id ->
            ApprovalWords.choiceOf(card, id)?.let { if (it) allowed else denied }
                ?: card.options.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { letterOf(it) + ") " + card.options[it].label }
        } + listOfNotNull(res.custom?.takeIf { it.isNotBlank() })
        if (chosen.isNotEmpty()) lines += "$answer: " + chosen.joinToString(", ")
    }
    val text = lines.joinToString("\n")
    return SecretGuard.find(text).let { if (it.isEmpty()) text else SecretGuard.replace(text, it, "GEHEIMNIS") }
}
