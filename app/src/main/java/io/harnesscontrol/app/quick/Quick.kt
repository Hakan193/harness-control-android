package io.harnesscontrol.app.quick

import io.harnesscontrol.app.sessions.inSh
import io.harnesscontrol.app.sessions.shq
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A button of an instance: [label] on the button, [text] what it types into the session; [enter]: press Enter after it. */
data class QuickCommand(val id: String, val label: String, val text: String, val enter: Boolean = true) {
    companion object {
        const val MAX_LABEL = 30
        const val MAX_TEXT = 8_000
    }
}

/** `/compact` as the commands list of the chat sends it (typed into the terminal; as a chat message Claude only reads it as text). */
val COMPACT = QuickCommand("compact", "/compact", "/compact")

/**
 * The text as it is pasted into a terminal program: without control characters, so that it cannot end the paste early (ESC [201~), move the cursor or press keys.
 * Line breaks and tabs stay. C0 (except \n and \t), DEL, ESC and C1 are removed.
 */
fun pasteSafe(text: String): String = text.filter { c -> c == '\n' || c == '\t' || !(c.code < 0x20 || c.code == 0x7f || c.code in 0x80..0x9f) }

/**
 * Types [text] into the tmux session: it is put into a tmux buffer and pasted with the bracketed-paste markers (`paste-buffer -p`), so a program like Claude Code
 * takes it as one paste and does not react to every line break; then Enter, if wanted. Session, socket, buffer name and text are quoted.
 */
fun sendCommand(socket: String, session: String, text: String, enter: Boolean, bufferId: String): String {
    require(Regex("[A-Za-z0-9]{1,20}").matches(bufferId)) { "bad buffer id" }
    val t = shq("=$session:"); val b = shq("hcq$bufferId"); val s = shq(socket)
    val enterStep = if (enter) " && sleep 0.3 && tmux -L $s send-keys -t $t Enter" else ""
    return inSh("tmux -L $s set-buffer -b $b -- ${shq(pasteSafe(text))} && tmux -L $s paste-buffer -p -d -b $b -t $t$enterStep && echo HC_SENT || echo HC_FAILED")
}

fun sent(output: String) = output.lines().any { it.trim() == "HC_SENT" }

/** The buttons per instance, saved in a file of the app. The key is the chat key of the instance ([io.harnesscontrol.app.core.chatKey]), so it survives a restore. */
class QuickStore(private val file: File) {
    private val map = LinkedHashMap<String, List<QuickCommand>>()

    init {
        try {
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); map[o.getString("instance")] = items(o.getJSONArray("items")) }
        } catch (_: Exception) {
            // no file yet or damaged: no buttons
        }
    }

    @Synchronized fun of(instance: String): List<QuickCommand> = map[instance].orEmpty()
    @Synchronized fun all(): Map<String, List<QuickCommand>> = map.toMap()

    @Synchronized fun put(instance: String, c: QuickCommand) {
        val cur = of(instance)
        map[instance] = if (cur.any { it.id == c.id }) cur.map { if (it.id == c.id) c else it } else cur + c
        save()
    }

    @Synchronized fun remove(instance: String, id: String) { map[instance] = of(instance).filter { it.id != id }; if (map[instance]!!.isEmpty()) map.remove(instance); save() }

    /** Adds what is not there yet (by id); returns how many buttons were added. For a restored backup. */
    @Synchronized fun merge(incoming: Map<String, List<QuickCommand>>): Int {
        var n = 0
        for ((k, list) in incoming) for (c in list) if (of(k).none { it.id == c.id }) { map[k] = of(k) + c; n++ }
        if (n > 0) save()
        return n
    }

    private fun save() {
        file.parentFile?.mkdirs()
        file.writeText(JSONArray().also { a -> map.forEach { (k, v) -> a.put(JSONObject().put("instance", k).put("items", toJson(v))) } }.toString())
    }

    companion object {
        fun toJson(v: List<QuickCommand>) = JSONArray().also { a -> v.forEach { a.put(JSONObject().put("id", it.id).put("label", it.label).put("text", it.text).put("enter", it.enter)) } }
        fun items(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it).let { o -> QuickCommand(o.getString("id"), o.getString("label"), o.getString("text"), o.optBoolean("enter", true)) } }
    }
}
