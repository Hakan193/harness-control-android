package io.harnesscontrol.app.chat

import java.io.File
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 0.9.5 package "Medien": the page of a chat with the tabs pictures, files and links. */
enum class MediaTab { IMAGES, VIDEOS, FILES, LINKS }

/** A picture or a file of the chat with the message it came with ([itemId] is the entry of the chat: "Im Chat zeigen" goes there). */
class MediaItem(val itemId: String, val ts: Double, val sender: Sender, val senderId: String?, val att: Attachment)

/** An address from the text of a message. */
class LinkEntry(val itemId: String, val ts: Double, val sender: Sender, val senderId: String?, val url: String, val host: String)

/** The pictures of one month, newest first; [month] null: no time known for them. */
class MonthGroup(val month: YearMonth?, val images: List<MediaItem>)

/** [months] and [videoMonths]: the pictures and the videos grouped by month; [extCounts]: the endings of the files with their numbers (the filter row). */
class MediaData(
    val images: List<MediaItem>, val months: List<MonthGroup>, val videos: List<MediaItem>, val videoMonths: List<MonthGroup>,
    val files: List<MediaItem>, val extCounts: List<ExtCount>, val links: List<LinkEntry>,
)

/** Where an attachment belongs on the page: the one place that decides. A type that starts with image or video decides; else the ending (a file with a general or wrong type, `.MP4` in capitals); else it is a file. */
enum class MediaClass { IMAGE, VIDEO, FILE }

private val IMAGE_EXT = setOf("jpg", "png", "gif", "webp", "heic", "heif", "bmp", "avif")
private val VIDEO_EXT = setOf("mp4", "mov", "mkv", "webm", "avi", "3gp", "m4v", "mpg", "mpeg", "wmv")
private val DOUBLE_EXT = setOf("gz", "bz2", "xz", "zst", "lz")

fun mediaClass(name: String, mime: String?): MediaClass {
    val m = mime.orEmpty().trim().lowercase()
    if (m.startsWith("image/")) return MediaClass.IMAGE
    if (m.startsWith("video/")) return MediaClass.VIDEO
    return when (fileExt(name)) { in IMAGE_EXT -> MediaClass.IMAGE; in VIDEO_EXT -> MediaClass.VIDEO; else -> MediaClass.FILE }
}

/**
 * The ending of a file name in lower case, for the filter: `Plan.PDF` -> "pdf", `a.tar.gz` -> "tar.gz" (one ending), `x.jpeg` -> "jpg" (counts with `.jpg`). Null when there is none:
 * no dot, a name that only starts with a dot (`.env`), a dot at the end, or text after the last dot that is no ending (blanks, signs, longer than 10 characters).
 */
fun fileExt(name: String): String? {
    val n = name.trim(); val dot = n.lastIndexOf('.')
    if (dot <= 0 || dot == n.length - 1) return null
    val ext = n.substring(dot + 1).lowercase()
    if (ext.length > 10 || !ext.all { it in 'a'..'z' || it in '0'..'9' }) return null
    if (ext in DOUBLE_EXT && n.substring(0, dot).lowercase().endsWith(".tar")) return "tar.$ext"
    return if (ext == "jpeg") "jpg" else ext
}

/** The text of the filter button "Ohne Endung" in a selection is the empty string. */
const val NO_EXT = ""

class ExtCount(val ext: String, val count: Int)

/** What the service says about a file the phone does not have yet: the file ([Ok]), not there any more ([Gone]: the service keeps files seven days) or no answer ([Offline]). */
sealed interface FileFetch {
    class Ok(val file: File) : FileFetch
    object Gone : FileFetch
    object Offline : FileFetch
}

/** The service answers 404 for a file it has dropped (or never had); every other failure is "cannot tell now", never "gone". */
fun fetchFailure(what: String): FileFetch = if (what == "http404") FileFetch.Gone else FileFetch.Offline

enum class FileKind { PDF, DOCUMENT, SHEET, SLIDES, ARCHIVE, AUDIO, VIDEO, CODE, TEXT, APK, OTHER }

private val BY_EXT: Map<String, FileKind> = buildMap {
    put("pdf", FileKind.PDF)
    listOf("doc", "docx", "odt", "rtf").forEach { put(it, FileKind.DOCUMENT) }
    listOf("xls", "xlsx", "ods", "csv").forEach { put(it, FileKind.SHEET) }
    listOf("ppt", "pptx", "odp").forEach { put(it, FileKind.SLIDES) }
    listOf("zip", "tar", "gz", "tgz", "7z", "rar", "bz2", "xz").forEach { put(it, FileKind.ARCHIVE) }
    listOf("mp3", "wav", "m4a", "ogg", "oga", "flac", "aac", "opus").forEach { put(it, FileKind.AUDIO) }
    listOf("mp4", "mov", "mkv", "webm", "avi", "3gp").forEach { put(it, FileKind.VIDEO) }
    listOf("kt", "java", "py", "js", "ts", "json", "xml", "yaml", "yml", "sh", "c", "cpp", "h", "rs", "go", "html", "css", "sql", "diff", "patch").forEach { put(it, FileKind.CODE) }
    listOf("txt", "md", "log").forEach { put(it, FileKind.TEXT) }
    put("apk", FileKind.APK)
}

/** The kind of a file by its ending, else by its type. */
fun fileKind(name: String, mime: String?): FileKind {
    BY_EXT[name.substringAfterLast('.', "").lowercase()]?.let { return it }
    val m = mime.orEmpty().lowercase()
    return when {
        m == "application/pdf" -> FileKind.PDF
        m.startsWith("audio/") -> FileKind.AUDIO
        m.startsWith("video/") -> FileKind.VIDEO
        m == "application/zip" || m == "application/x-tar" || m == "application/gzip" -> FileKind.ARCHIVE
        m == "application/vnd.android.package-archive" -> FileKind.APK
        m.startsWith("text/") -> FileKind.TEXT
        else -> FileKind.OTHER
    }
}

/** The type for sharing several files at once: the common one, else its group (all images), else everything. */
fun commonMime(mimes: List<String?>): String {
    val m = mimes.map { it?.takeIf { x -> '/' in x } ?: "*/*" }.distinct()
    return when {
        m.size == 1 -> m[0]
        m.map { it.substringBefore('/') }.distinct().size == 1 -> m[0].substringBefore('/') + "/*"
        else -> "*/*"
    }
}

fun monthLabel(m: YearMonth, locale: Locale): String = DateTimeFormatter.ofPattern("LLLL yyyy", locale).format(m)

/** The day of a message in the language of the phone; empty if no time is known. */
fun mediaDate(ts: Double, zone: ZoneId = ZoneId.systemDefault(), @Suppress("UNUSED_PARAMETER") locale: Locale = Locale.getDefault()): String =
    if (ts <= 0) "" else io.harnesscontrol.app.core.TimeFormat.dateShort(Instant.ofEpochMilli((ts * 1000).toLong()).atZone(zone).toLocalDate()) // 0.9.5: dates go through TimeFormat (RulesTest), German whatever the phone's language

object MediaIndex {
    /** How long the message stays marked after "Im Chat zeigen". */
    const val FLASH_MS = 1800L

    /**
     * Everything the page shows, made from the whole chat in one pass (call it off the main thread for a long chat). Newest first = the chat from its end.
     * Pictures and files need the id the service gave them (without it the phone cannot fetch them; those of the old way are in "Serverordner").
     */
    fun of(items: List<Item>, zone: ZoneId = ZoneId.systemDefault()): MediaData {
        val texts = items.asReversed().filterIsInstance<TextItem>()
        val all = texts.mapNotNull { t -> t.attachment?.takeIf { it.fileId != null }?.let { MediaItem(t.id, t.ts, t.sender, t.senderId, it) } }
        val by = all.groupBy { mediaClass(it.att.name, it.att.mime) }
        val images = by[MediaClass.IMAGE].orEmpty(); val videos = by[MediaClass.VIDEO].orEmpty(); val files = by[MediaClass.FILE].orEmpty()
        return MediaData(images, months(images, zone), videos, months(videos, zone), files, extCounts(files), texts.flatMap { linksOf(it) })
    }

    private fun linksOf(t: TextItem): List<LinkEntry> {
        val text = t.attachment?.caption ?: t.text
        if (text.isEmpty()) return emptyList()
        return LinkRules.urlsIn(splitQuote(text).second).map { LinkEntry(t.id, t.ts, t.sender, t.senderId, it, LinkRules.hostOf(it).orEmpty()) }
    }

    /** Consecutive pictures of the same month form a group; a picture without time takes the month of its older neighbour (else of the next newer one). */
    fun months(images: List<MediaItem>, zone: ZoneId): List<MonthGroup> {
        val keys = images.map { if (it.ts > 0) YearMonth.from(Instant.ofEpochMilli((it.ts * 1000).toLong()).atZone(zone)) else null }.toMutableList()
        var older: YearMonth? = null
        for (i in keys.indices.reversed()) { if (keys[i] == null) keys[i] = older else older = keys[i] } // images are newest first: the older neighbour is the next one
        var newer: YearMonth? = null
        for (i in keys.indices) { if (keys[i] == null) keys[i] = newer else newer = keys[i] }
        val out = ArrayList<MonthGroup>()
        var from = 0
        for (i in 1..images.size) if (i == images.size || keys[i] != keys[from]) { out += MonthGroup(keys[from], images.subList(from, i)); from = i }
        return out
    }

    /** The endings of [files] with their numbers: the most frequent first, equal numbers alphabetical, "no ending" last among equals. */
    fun extCounts(files: List<MediaItem>): List<ExtCount> =
        files.groupingBy { fileExt(it.att.name) ?: NO_EXT }.eachCount().map { ExtCount(it.key, it.value) }
            .sortedWith(compareByDescending<ExtCount> { it.count }.thenBy { it.ext == NO_EXT }.thenBy { it.ext })

    /** An ending that is gone from the chat falls out of the selection. */
    fun pruneSelection(selected: Set<String>, counts: List<ExtCount>): Set<String> = selected.filter { s -> counts.any { it.ext == s } }.toSet()

    /** The files whose name contains every word of [query] (case ignored) AND whose ending is one of [exts]; no query: all by name, no endings: all endings. */
    fun filterFiles(files: List<MediaItem>, query: String, exts: Set<String> = emptySet()): List<MediaItem> =
        files.filter { (exts.isEmpty() || (fileExt(it.att.name) ?: NO_EXT) in exts) && matchesSearch(query, it.att.name, null) }

    /** The place of an entry in the chat (oldest = 0), null if the chat no longer has it. */
    fun chatIndexOf(items: List<Item>, itemId: String): Int? = items.indexOfFirst { it.id == itemId }.takeIf { it >= 0 }
}
