package io.harnesscontrol.app.core

/** The plain-language reason behind a raw connection error text: "timeout", "refused", or null if it is something else. */
fun classifyConnectError(detail: String): String? {
    val d = detail.lowercase()
    return when {
        "refused" in d -> "refused"
        "timed out" in d || "timeoutexception" in d || "timeout" in d -> "timeout"
        else -> null
    }
}
