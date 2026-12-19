package io.harnesscontrol.app.chat

/**
 * 0.9.5: where a text over the limit of the service (20000 characters) goes: a file in the folder of the instance, named after the id of the send, so that a second try of the same send ends at the SAME
 * path and the message to the instance (which holds the path) is the same text; the service then knows the repeat by id and text instead of answering `cid_conflict`.
 */
object LongText {
    sealed interface Plan {
        /** The file of an earlier try of this send is there (same name, same size): use it, do not upload again. */
        data class Reuse(val path: String) : Plan
        /** Upload under [name]. */
        data class Upload(val name: String) : Plan
    }

    /** `text-<id>.txt`; an id the service would not take as a name part (anything outside letters, digits, `_`, `-`) is made harmless. */
    fun name(id: String): String = "text-" + id.map { if (it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-') it else '_' }.joinToString("").take(64).ifEmpty { "x" } + ".txt"

    /** [existing]: what lies in [folder]. A file of the name with another size is not ours: never overwritten, the upload takes the next free name (like [Transfer.freeName]). */
    fun plan(folder: String, id: String, size: Long, existing: List<RemoteFile>): Plan {
        val wanted = name(id)
        val mine = existing.firstOrNull { it.name == wanted && !it.isDir }
        if (mine != null && mine.size == size) return Plan.Reuse("$folder/$wanted")
        if (existing.none { it.name == wanted }) return Plan.Upload(wanted)
        val taken = existing.map { it.name }.toSet(); val dot = wanted.lastIndexOf('.')
        return Plan.Upload((2..10_000).map { wanted.substring(0, dot) + " ($it)" + wanted.substring(dot) }.first { it !in taken })
    }
}
