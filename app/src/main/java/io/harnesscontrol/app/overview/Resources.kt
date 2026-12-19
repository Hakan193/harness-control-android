package io.harnesscontrol.app.overview

import io.harnesscontrol.app.sessions.inSh

/** Disk (the filesystem of the home folder), memory and load of a server, in the units the system gives them (kB). */
data class Resources(
    val diskTotalKb: Long, val diskUsedKb: Long, val diskAvailKb: Long, val diskPercent: Int, val diskMount: String,
    val memTotalKb: Long, val memAvailKb: Long, val load1: Double, val load5: Double, val load15: Double, val cpus: Int,
) {
    val memUsedPercent get() = if (memTotalKb > 0) ((memTotalKb - memAvailKb) * 100 / memTotalKb).toInt().coerceIn(0, 100) else 0

    /** Load per processor: 1.0 means every processor is busy. */
    val loadPerCpu get() = if (cpus > 0) load1 / cpus else load1
}

/** Reads `df`, `/proc/meminfo`, `/proc/loadavg` and the processor count; nothing is written and nothing is quoted because nothing variable goes in. */
val RESOURCES_COMMAND: String = inSh(
    "echo DF; df -Pk \"\$HOME\" 2>/dev/null | tail -n 1; echo MEM; grep -E '^(MemTotal|MemAvailable):' /proc/meminfo 2>/dev/null; echo LOAD; cat /proc/loadavg 2>/dev/null; echo CPU; (nproc 2>/dev/null || grep -c '^processor' /proc/cpuinfo 2>/dev/null); true",
)

/** Null if the output has no usable numbers (not Linux, or the commands are missing). */
fun parseResources(output: String): Resources? {
    val lines = output.lines().map { it.trimEnd() }
    fun section(name: String, next: String?): List<String> {
        val a = lines.indexOf(name); if (a < 0) return emptyList()
        val b = if (next == null) lines.size else lines.indexOf(next).let { if (it < 0) lines.size else it }
        return lines.subList(a + 1, b).filter { it.isNotBlank() }
    }
    val df = section("DF", "MEM").firstOrNull()?.let { Regex("^(.+?)\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)%\\s+(.*)$").find(it) } ?: return null
    val mem = section("MEM", "LOAD").mapNotNull { l -> Regex("^(\\w+):\\s+(\\d+)\\s*kB").find(l)?.let { it.groupValues[1] to it.groupValues[2].toLong() } }.toMap()
    val load = section("LOAD", "CPU").firstOrNull()?.split(Regex("\\s+"))?.take(3)?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 3 } ?: return null
    val cpus = section("CPU", null).firstOrNull()?.trim()?.toIntOrNull() ?: 0
    return Resources(
        df.groupValues[2].toLong(), df.groupValues[3].toLong(), df.groupValues[4].toLong(), df.groupValues[5].toInt(), df.groupValues[6],
        mem["MemTotal"] ?: return null, mem["MemAvailable"] ?: return null, load[0], load[1], load[2], cpus,
    )
}
