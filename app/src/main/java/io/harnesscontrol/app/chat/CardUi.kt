package io.harnesscontrol.app.chat

/** How a card is drawn. The screen only looks at this and at [CardDraft]; it never looks at where the card came from. */
enum class CardLayout {
    /** Two answers with a yes and a no role: two buttons side by side. */
    YES_NO,

    /** One answer is picked: a button per option, lettered A, B, C. */
    CHOICES,

    /** Several answers may be ticked, then sent together. */
    MULTI,
}

fun layoutOf(card: Card): CardLayout = when {
    card.multi -> CardLayout.MULTI
    card.options.size == 2 && card.options.any { it.role == OptionRole.ALLOW } && card.options.any { it.role == OptionRole.DENY } -> CardLayout.YES_NO
    else -> CardLayout.CHOICES
}

/** A, B, C ... for the n-th option (counting from 0); beyond Z plain numbers. */
fun letterOf(index: Int): String = if (index in 0..25) ('A' + index).toString() else (index + 1).toString()

/** What the user has done to an open card so far. */
class CardDraft(val card: Card) {
    var ticked: Set<String> = card.options.filter { it.checked }.map { it.id }.toSet()
        private set
    var custom: String = ""

    fun toggle(optionId: String) {
        ticked = if (optionId in ticked) ticked - optionId else ticked + optionId
    }

    /** A single-choice card is answered by one tap on an option. */
    fun pick(optionId: String): Answer = Answer(listOf(optionId), null)

    /**
     * The answer for "Send" (several ticked, or the own text); null while there is nothing to send. Ticks and own text together go as one text in the field of the own answer
     * ("Eins; Zwei — eigener Text"): the service takes that field as it is, so the ticks do not get lost.
     */
    fun send(): Answer? {
        val text = custom.trim()
        if (text.isNotEmpty() && card.allowCustom) return Answer(emptyList(), joinedAnswer(if (card.multi) card.options.filter { it.id in ticked }.map { it.label } else emptyList(), text))
        if (card.multi && ticked.isNotEmpty()) return Answer(card.options.map { it.id }.filter { it in ticked }, null)
        return null
    }

    class Answer(val selected: List<String>, val custom: String?)
}

/** Several ticked answers and an own text as one text: "Eins; Zwei — eigener Text"; without ticks just the text. */
fun joinedAnswer(labels: List<String>, own: String): String = if (labels.isEmpty()) own.trim() else labels.joinToString("; ") + " — " + own.trim()

/** What went wrong when answering, as the screen has to say it. */
enum class CardProblem { MENU_CHANGED, ALREADY_ANSWERED, NO_OWN_ANSWER, OFFLINE, TERMINAL_ONLY, OTHER }

/** Maps the service's error (see PROTOKOLL.md section 4) to something to tell the user. */
fun problemOf(result: SendResult): CardProblem? = when {
    result.ok -> null
    result.error == "network" -> CardProblem.OFFLINE
    result.error == "already_resolved" -> CardProblem.ALREADY_ANSWERED
    result.error == "unknown_card" -> CardProblem.ALREADY_ANSWERED
    result.error == "no_custom" -> CardProblem.NO_OWN_ANSWER
    result.error == "terminal_only" -> CardProblem.TERMINAL_ONLY
    result.error == "select_failed" && result.detail?.startsWith("menu_changed") == true -> CardProblem.MENU_CHANGED
    else -> CardProblem.OTHER
}

/** The labels of the options a card was answered with, for the line under an answered card. */
fun answeredLabels(card: Card, res: Resolution): List<String> =
    res.selected.mapNotNull { id -> card.options.firstOrNull { it.id == id }?.label } + listOfNotNull(res.custom)

/** The words of a relay approval card (the service writes "Allow Bash?" with the answers "Yes" and "No" and the input as raw JSON): the screen shows them in the language of the app. */
object ApprovalWords {
    private val TITLE = Regex("^Allow (.+)\\?$")

    /** The tool name of an "Allow <tool>?" title of a permission card, else null. */
    fun toolOf(card: Card): String? = if (card.kind == "permission") TITLE.matchEntire(card.title)?.groupValues?.get(1) else null

    /** True for the two answers of the relay card (ids allow / deny, roles allow / deny). */
    fun isAllow(card: Card, o: CardOption) = toolOf(card) != null && o.id == "allow" && o.role == OptionRole.ALLOW
    fun isDeny(card: Card, o: CardOption) = toolOf(card) != null && o.id == "deny" && o.role == OptionRole.DENY

    /** What an answer id of a relay card means: true = allowed, false = denied, null = not a relay card or another id. */
    fun choiceOf(card: Card, id: String): Boolean? = if (toolOf(card) == null) null else when (id) { "allow" -> true; "deny" -> false; else -> null }

    private val KEYS = mapOf("command" to "Befehl", "description" to "Beschreibung", "file_path" to "Datei", "path" to "Pfad", "url" to "Adresse", "pattern" to "Suchmuster", "content" to "Inhalt", "query" to "Suche", "prompt" to "Auftrag")
    private val PAIR = Regex(""""(\w+)"\s*:\s*("((?:[^"\\]|\\.)*)"?|[^,}\s]+)""")

    private fun unescape(v: String) = v.replace("\\n", "\n").replace("\\t", "\t").replace("\\\"", "\"").replace("\\\\", "\\")

    /**
     * The lines of a relay card as people read them: a line that is a JSON object (what the service passes on of Claude's input; it may be cut off) becomes "Befehl: ..." lines with the
     * names of the fields in German; every other line stays as it is.
     */
    fun readableContext(card: Card): List<String> = if (toolOf(card) == null) card.context else card.context.let { lines ->
        val plain = lines.filter { !it.trim().startsWith("{") }.map { it.trim() }.toSet() // the description comes as a line of its own and again inside the JSON: once is enough
        lines.flatMap { line -> readable(line, plain) }
    }

    private fun readable(line: String, plain: Set<String>): List<String> {
        val t = line.trim()
        return if (!t.startsWith("{")) listOf(line) else {
            val pairs = PAIR.findAll(t).map { m -> (KEYS[m.groupValues[1]] ?: m.groupValues[1]) + ": " + unescape(if (m.groupValues[3].isNotEmpty() || m.groupValues[2].startsWith("\"")) m.groupValues[3] else m.groupValues[2]) }.toList()
            pairs.filter { it.substringAfter(": ").trim() !in plain }.ifEmpty { if (pairs.isEmpty()) listOf(line) else emptyList() }
        }
    }
}
