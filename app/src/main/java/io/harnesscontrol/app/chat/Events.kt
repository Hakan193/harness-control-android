package io.harnesscontrol.app.chat

import org.json.JSONArray
import org.json.JSONObject

/**
 * What the screens know about the channel service. Nothing in the UI reads the wire format: [ChannelProtocol] turns bytes into
 * these types and these types into commands, so a new card format means a new [ChannelProtocol], not new screens.
 */
/** ENDED: the session is over (Claude was left with /exit, the tmux session is gone); how the service reports it is still open (see [KanalV1.state]). */
enum class RunState { WORKING, WAITING, DONE, IDLE, ENDED }

enum class Sender { USER, ASSISTANT }

enum class OptionRole { ALLOW, DENY, NONE }

class CardOption(val id: String, val label: String, val role: OptionRole = OptionRole.NONE, val checked: Boolean = false)

/**
 * A question with answers. [multi]: tick several, then send. [allowCustom]: the user may write an own answer.
 * [fromTerminal]: the service read it off the terminal screen (fallback), the card says so.
 */
class Card(
    val id: String,
    val session: String,
    val kind: String,
    val title: String,
    val context: List<String>,
    val options: List<CardOption>,
    val multi: Boolean,
    val allowCustom: Boolean,
    val fromTerminal: Boolean,
    /** False: the card only shows what waits in the terminal (screen reading, `actionable:false`); the app never answers it, it opens the terminal. */
    val actionable: Boolean = true,
    /** Set for kind `secret` (source `secret`): what to write where; the vault part of the app answers it (package D). */
    val secret: SecretAsk? = null,
)

/**
 * A `request_secret` card (PROTOKOLL.md 7g): the AI asks for the variable [name] in the file [target] (a real path on the server). The app asks the user,
 * writes the value itself over its own connection and tells the service only the outcome ([SECRET_STATUSES]); the request id [request] is for the service's journal.
 */
class SecretAsk(val request: String, val name: String, val target: String)

/** What the app may report to the service after it handled an approved [SecretAsk] (the service adds denied and timeout itself). */
val SECRET_STATUSES = setOf("ok", "failed", "missing", "cancelled")

class Resolution(val by: String, val selected: List<String>, val custom: String?)

/**
 * [title], [description], [picture] are the owner's profile of the instance, absent on services that do not send them.
 * [approvals]: "relay" = tool approvals can be answered from the phone, "terminal" = only in the terminal, null = the service does not say.
 * [stateKnown]: the channel has reported a state of this instance (hook events), so the status light is not a guess.
 */
class Instance(
    val name: String, val tool: String, val state: RunState, val channel: Boolean, val hasTerminal: Boolean, val title: String? = null, val description: String? = null,
    val picture: ByteArray? = null, val subagents: Int? = null, val approvals: String? = null, val stateKnown: Boolean = false,
    /** The folder the session works in, as the service knows it (to start it again after it ended). */
    val cwd: String? = null,
) {
    fun with(state: RunState = this.state, subagents: Int? = this.subagents, stateKnown: Boolean = this.stateKnown) =
        Instance(name, tool, state, channel, hasTerminal, title, description, picture, subagents, approvals, stateKnown, cwd)
}

sealed interface ChannelEvent {
    /** Snapshot of everything open when the stream starts. */
    class Snapshot(val seq: Long, val instances: List<Instance>, val cards: List<Card>) : ChannelEvent
    class InstanceChanged(val seq: Long, val instance: Instance) : ChannelEvent
    /** [outcome] (0.9.2, W2): "failed" or "aborted" when the turn ended without the normal end, else null. [ts] (0.9.5): the service's time of the event, 0 if it gave none; the end of a session shows it. */
    class StateChanged(val seq: Long, val session: String, val state: RunState, val subagents: Int? = null, val outcome: String? = null, val ts: Double = 0.0) : ChannelEvent

    /** 0.9.2 W1: the agent starts the tool [tool] ("Bash", "Edit" ...) on [target] (a file name, a description; may be empty, never contents). Not replayed after a reconnect. */
    class ToolStarted(val seq: Long, val session: String, val tool: String, val target: String, val ts: Double = 0.0) : ChannelEvent
    /** [senderId]: the device id of the person who wrote it (shared chats), null for the assistant and on services that do not say. */
    class Message(val seq: Long, val ts: Double, val session: String, val id: String, val sender: Sender, val text: String, val senderId: String? = null, val files: List<FileRef> = emptyList()) : ChannelEvent
    class CardOpened(val seq: Long, val ts: Double, val card: Card) : ChannelEvent
    class CardResolved(val seq: Long, val cardId: String, val session: String, val resolution: Resolution) : ChannelEvent
    /** [summary]: the last answer of the tool (Codex `last_assistant_message`, Claude Stop hook): the reply of a session that has no channel, see [ChatState]. */
    class Done(val seq: Long, val session: String, val summary: String, val ts: Double = 0.0) : ChannelEvent

    /** A hint of the service for the user (PROTOKOLL.md 7b), e.g. code "no_hook_state": Claude reports no status yet. [text] is the service's wording. */
    class Notice(val seq: Long, val session: String, val code: String, val text: String, val ts: Double = 0.0, val reason: String = "") : ChannelEvent

    /** The service forgot the session (the `forget` command of some device, or its own tidying of long-ended sessions, PROTOKOLL.md 3/4): the row goes, the history on this phone stays. */
    class SessionRemoved(val seq: Long, val session: String) : ChannelEvent
}

/** Commands of the app; each one becomes one request body. */
interface ChannelProtocol {
    /** One event line of the stream, or null for anything this app does not know (ignored on purpose, new event types must not break it). */
    fun parse(json: String): ChannelEvent?
    /** [dev]: the device id (PROTOKOLL.md 4a, recognising a repeat), null = not sent. */
    fun message(session: String, text: String, id: String, dev: String? = null): String
    fun choose(cardId: String, selected: List<String>, custom: String?): String
    fun stop(session: String): String

    /** Asks the service to forget a session that is over (it refuses a running one with `still_running`). */
    fun forget(session: String): String

    /** The outcome of an approved `request_secret` card; never carries the value. */
    fun secretResult(cardId: String, status: String): String

    /** Keys typed in the terminal view (never from the chat): the body always says `terminal_view: true`. */
    fun key(session: String, keys: List<String>): String
}

/** Protocol version 1 of the channel service (see server/PROTOKOLL.md). */
object KanalV1 : ChannelProtocol {
    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k)

    private fun state(s: String?) = when (s) {
        "working" -> RunState.WORKING
        "waiting" -> RunState.WAITING
        "done" -> RunState.DONE
        "ended", "gone" -> RunState.ENDED // ENTWURF: the channel agent is building the event; a state value "ended" (state or session event) is what the app expects
        else -> RunState.IDLE
    }

    private fun instance(o: JSONObject) = Instance(
        o.getString("session"), o.str("tool").orEmpty(), state(o.str("state")), o.optBoolean("channel"), o.str("tmux") != null,
        o.str("title"), o.str("description"), o.str("picture")?.takeIf { it.isNotEmpty() }?.let { try { java.util.Base64.getDecoder().decode(it) } catch (_: Exception) { null } },
        subagents(o), o.str("approvals")?.takeIf { it == "relay" || it == "terminal" }, state(o.str("state")) != RunState.IDLE, // "idle" is what a session starts with: nothing reported yet
        o.str("cwd")?.takeIf { it.startsWith("/") },
    )

    /** Optional: how many subagents or background tasks the instance is waiting for (server/PROTOKOLL.md). Absent or negative: not reported. */
    private fun subagents(o: JSONObject): Int? = if (o.has("subagents") && !o.isNull("subagents")) o.optInt("subagents", -1).takeIf { it >= 0 } else null

    private fun card(o: JSONObject): Card {
        val opts = o.optJSONArray("options") ?: JSONArray()
        return Card(
            o.getString("card"), o.getString("session"), o.str("kind").orEmpty(), o.str("title").orEmpty(),
            o.optJSONArray("context")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            (0 until opts.length()).map {
                val p = opts.getJSONObject(it)
                CardOption(p.getString("id"), p.getString("label"), when (p.str("role")) { "allow" -> OptionRole.ALLOW; "deny" -> OptionRole.DENY; else -> OptionRole.NONE }, p.optBoolean("checked"))
            },
            o.optBoolean("multi"), o.optBoolean("allow_custom"), o.str("source") == "terminal",
            if (o.has("actionable")) o.optBoolean("actionable", true) else o.str("source") != "terminal", // a screen-read card is display only
            o.optJSONObject("secret")?.let { s -> s.str("request")?.let { r -> s.str("name")?.let { n -> s.str("target")?.let { t -> SecretAsk(r, n, t) } } } },
        )
    }

    override fun parse(json: String): ChannelEvent? = try {
        val o = JSONObject(json)
        if (o.optInt("v", 1) != 1) null else {
            val seq = o.optLong("seq", -1)
            val ts = o.optDouble("ts", 0.0)
            when (o.optString("type")) {
                "snapshot" -> ChannelEvent.Snapshot(
                    seq,
                    o.optJSONArray("sessions")?.let { a -> (0 until a.length()).map { instance(a.getJSONObject(it)) } } ?: emptyList(),
                    o.optJSONArray("cards")?.let { a -> (0 until a.length()).map { card(a.getJSONObject(it)) } } ?: emptyList(),
                )
                "session" -> ChannelEvent.InstanceChanged(seq, instance(o))
                "state" -> ChannelEvent.StateChanged(seq, o.getString("session"), state(o.str("state")), subagents(o), o.str("outcome")?.takeIf { it == "failed" || it == "aborted" }, ts)
                "tool" -> ChannelEvent.ToolStarted(seq, o.getString("session"), o.optString("tool"), o.str("target").orEmpty(), ts)
                "message" -> ChannelEvent.Message(seq, ts, o.getString("session"), o.getString("id"), if (o.optString("role") == "user") Sender.USER else Sender.ASSISTANT, o.optString("text"), o.str("sender"), KanalFiles.files(o.optJSONArray("files")))
                "choice" -> ChannelEvent.CardOpened(seq, ts, card(o))
                "choice_resolved" -> ChannelEvent.CardResolved(
                    seq, o.getString("card"), o.getString("session"),
                    Resolution(o.optString("by"), o.optJSONArray("selected")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(), o.str("custom")),
                )
                "done" -> ChannelEvent.Done(seq, o.getString("session"), o.str("summary").orEmpty(), ts)
                "session_removed" -> ChannelEvent.SessionRemoved(seq, o.getString("session"))
                "notice" -> ChannelEvent.Notice(seq, o.getString("session"), o.optString("code"), o.str("text").orEmpty(), ts)
                // PROTOKOLL.md 3: Claude wanted to send a file and the service refused: `code` (file_refused | workdir_refused | quota) and `reason`, never a path
                "file_refused" -> ChannelEvent.Notice(seq, o.optString("session"), o.str("code") ?: "file_refused", "", ts, o.str("reason").orEmpty())
                else -> null
            }
        }
    } catch (_: Exception) {
        null // a line that is not what we expect is skipped, the stream goes on
    }

    override fun message(session: String, text: String, id: String, dev: String?) = JSONObject().put("v", 1).put("type", "message").put("session", session).put("text", text).put("id", id).apply { if (dev != null) put("dev", dev) }.toString()

    override fun choose(cardId: String, selected: List<String>, custom: String?): String {
        val o = JSONObject().put("v", 1).put("type", "choose").put("card", cardId).put("selected", JSONArray(selected))
        if (custom != null) o.put("custom", custom)
        return o.toString()
    }

    override fun stop(session: String) = JSONObject().put("v", 1).put("type", "stop").put("session", session).toString()

    override fun forget(session: String) = JSONObject().put("v", 1).put("type", "forget").put("session", session).toString()

    override fun secretResult(cardId: String, status: String): String {
        require(status in SECRET_STATUSES) { "status the service does not take" }
        return JSONObject().put("v", 1).put("type", "secret_result").put("card", cardId).put("status", status).toString()
    }

    /** The keys the service lets the terminal view send (PROTOKOLL.md 4): arrows, Enter, Escape, Tab, BTab, Space, BSpace, C-c, digits, y, n. */
    val TERMINAL_KEYS: Set<String> = setOf("Up", "Down", "Left", "Right", "Enter", "Escape", "Tab", "BTab", "Space", "BSpace", "C-c", "y", "n") + (0..9).map { it.toString() }

    override fun key(session: String, keys: List<String>): String {
        require(keys.size in 1..10 && keys.all { it in TERMINAL_KEYS }) { "keys the service does not take" }
        return JSONObject().put("v", 1).put("type", "key").put("session", session).put("keys", JSONArray(keys)).put("terminal_view", true).toString()
    }
}
