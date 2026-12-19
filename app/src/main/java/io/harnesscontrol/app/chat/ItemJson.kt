package io.harnesscontrol.app.chat

import org.json.JSONArray
import org.json.JSONObject

/** One conversation entry as JSON: the form in the history file and in the backup. */
object ItemJson {
    private fun strings(a: JSONArray?) = a?.let { x -> (0 until x.length()).map { x.getString(it) } } ?: emptyList()

    fun encode(i: Item): JSONObject = when (i) {
        is TextItem -> JSONObject().put("kind", "text").put("id", i.id).put("ts", i.ts).put("sender", i.sender.name).put("text", i.text).also { o ->
            i.senderId?.let { o.put("by", it) }
            i.attachment?.let { a -> o.put("att", JSONObject().put("name", a.name).put("path", a.remotePath).put("size", a.size).put("way", a.way.name).also { j -> a.fileId?.let { j.put("fid", it) }; a.mime?.let { j.put("mime", it) }; if (a.caption.isNotEmpty()) j.put("cap", a.caption) }) }
        }
        is NoteItem -> JSONObject().put("kind", "note").put("id", i.id).put("ts", i.ts).put("code", i.code).put("reason", i.reason)
        is CardItem -> JSONObject().put("kind", "card").put("id", i.id).put("ts", i.ts)
            .put(
                "card",
                JSONObject().put("session", i.card.session).put("cardKind", i.card.kind).put("title", i.card.title).put("context", JSONArray(i.card.context))
                    .put("multi", i.card.multi).put("custom", i.card.allowCustom).put("terminal", i.card.fromTerminal).put("actionable", i.card.actionable)
                    .put("options", JSONArray().also { a -> i.card.options.forEach { a.put(JSONObject().put("id", it.id).put("label", it.label).put("role", it.role.name).put("checked", it.checked)) } }),
            ).also { o ->
                i.resolution?.let { r -> o.put("res", JSONObject().put("by", r.by).put("selected", JSONArray(r.selected)).put("custom", r.custom ?: JSONObject.NULL)) }
            }
    }

    fun decode(o: JSONObject): Item = when (o.getString("kind")) {
        "text" -> TextItem(
            o.getString("id"), o.getDouble("ts"), Sender.valueOf(o.getString("sender")), o.getString("text"),
            o.optJSONObject("att")?.let { Attachment(it.getString("name"), it.getString("path"), it.getLong("size"), Way.valueOf(it.getString("way")), if (it.has("fid")) it.getString("fid") else null, if (it.has("mime")) it.getString("mime") else null, it.optString("cap")) },
            if (o.has("by")) o.getString("by") else null,
        )
        "card" -> {
            val c = o.getJSONObject("card")
            val opts = c.getJSONArray("options")
            CardItem(
                o.getString("id"), o.getDouble("ts"),
                Card(
                    o.getString("id"), c.getString("session"), c.getString("cardKind"), c.getString("title"), strings(c.optJSONArray("context")),
                    (0 until opts.length()).map { opts.getJSONObject(it).let { p -> CardOption(p.getString("id"), p.getString("label"), OptionRole.valueOf(p.getString("role")), p.getBoolean("checked")) } },
                    c.getBoolean("multi"), c.getBoolean("custom"), c.getBoolean("terminal"),
                    c.optBoolean("actionable", !c.getBoolean("terminal")), // histories of older versions have no such field: a screen-read card was display only
                ),
                o.optJSONObject("res")?.let { Resolution(it.getString("by"), strings(it.optJSONArray("selected")), if (it.isNull("custom")) null else it.getString("custom")) },
            )
        }
        "note" -> NoteItem(o.getString("id"), o.getDouble("ts"), o.getString("code"), o.optString("reason"))
        else -> throw IllegalArgumentException("unknown kind")
    }
}
