package io.harnesscontrol.app.chat

import org.json.JSONObject

/** What a push says: the kind, the instance, and for a choice the id of the card. Never a text: the service sends none in this mode. */
class PushNote(val kind: NoticeKind, val session: String, val card: String?)

private const val MAX_PUSH = 2_000
private val PLAIN_ID = Regex("[A-Za-z0-9._:-]{1,64}")

/** The body of a push of the service (`{"v":1,"kind":"message|done|choice","session":"...","card":"..."}`); null for anything else, which is then dropped without a notification. */
fun parsePush(bytes: ByteArray): PushNote? {
    if (bytes.isEmpty() || bytes.size > MAX_PUSH) return null
    val o = try { JSONObject(bytes.toString(Charsets.UTF_8)) } catch (_: Exception) { return null }
    if (o.optInt("v", 0) != 1) return null
    val kind = when (o.optString("kind")) { "message" -> NoticeKind.REPLY; "done" -> NoticeKind.DONE; "choice" -> NoticeKind.CHOICE; else -> return null }
    val session = o.optString("session")
    if (session.isEmpty() || session.length > 64 || session.any { it.isISOControl() }) return null
    return PushNote(kind, session, o.optString("card").takeIf { !o.isNull("card") && PLAIN_ID.matches(it) })
}
