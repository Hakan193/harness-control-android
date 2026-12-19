package io.harnesscontrol.app.overview

import io.harnesscontrol.app.sessions.inSh

/**
 * What the server light shows besides disk, memory and load. [service] is what `systemctl --user is-active hc-channeld` said ("active", "failed" ...), null if the server has no such unit.
 * [dockerRestarting] and [dockerFailed] count containers that restart in a loop and containers that ended with an error code; null if docker is not there (or not allowed for this user).
 * Containers that ended with code 0 are finished jobs and are not counted.
 */
data class Health(val service: String?, val dockerRestarting: Int?, val dockerFailed: Int?) {
    val serviceOk get() = service == null || service == "active"
    val dockerOk get() = (dockerRestarting ?: 0) == 0 && (dockerFailed ?: 0) == 0
}

/** Reads only: asks systemd of the user about the channel service (only if its unit exists) and docker about stopped and restarting containers (only if docker is installed and may be used). */
val HEALTH_COMMAND: String = inSh(
    "[ -n \"\$XDG_RUNTIME_DIR\" ] || export XDG_RUNTIME_DIR=/run/user/\$(id -u); echo SVC; if systemctl --user cat hc-channeld >/dev/null 2>&1; then systemctl --user is-active hc-channeld 2>/dev/null; fi; " +
        "echo DOCKER; if command -v docker >/dev/null 2>&1; then if o=\$(docker ps -a --filter status=exited --filter status=restarting --format '{{.Status}}' 2>/dev/null); then echo OK; echo \"\$o\"; else echo DENIED; fi; else echo NONE; fi; true",
)

private val EXIT_CODE = Regex("^Exited \\((\\d+)\\)")

/** Never null: a part the server did not answer stays null in the result. */
fun parseHealth(output: String): Health {
    val lines = output.lines().map { it.trim() }
    val a = lines.indexOf("SVC"); val b = lines.indexOf("DOCKER")
    val service = if (a >= 0) lines.subList(a + 1, if (b > a) b else lines.size).firstOrNull { it.isNotEmpty() } else null
    var restarting: Int? = null; var failed: Int? = null
    if (b >= 0 && b + 1 < lines.size && lines[b + 1] == "OK") {
        val st = lines.subList(b + 2, lines.size).filter { it.isNotEmpty() }
        restarting = st.count { it.startsWith("Restarting") }
        failed = st.count { s -> EXIT_CODE.find(s)?.groupValues?.get(1)?.let { it != "0" } == true }
    }
    return Health(service, restarting, failed)
}
