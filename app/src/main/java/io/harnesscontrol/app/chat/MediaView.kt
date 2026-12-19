package io.harnesscontrol.app.chat

import io.harnesscontrol.app.keys.TextStore

/** 0.9.5 "Medien": how pictures and files are laid out: big tiles (2 side by side), small tiles (4 or more), or a list. Links are always a list. */
enum class MediaView { BIG, SMALL, LIST }

object MediaViewRules {
    /** Pictures and videos: small tiles, files: list (the default); links: list. */
    fun default(tab: MediaTab): MediaView = if (tab == MediaTab.IMAGES || tab == MediaTab.VIDEOS) MediaView.SMALL else MediaView.LIST

    /** The name of the preference (and of the backup key "hc.<name>"); null for links, they have no choice. */
    fun prefKey(tab: MediaTab): String? = when (tab) { MediaTab.IMAGES -> "media_view_images"; MediaTab.VIDEOS -> "media_view_videos"; MediaTab.FILES -> "media_view_files"; MediaTab.LINKS -> null }

    /** Every preference name of this kind, for the backup. */
    val prefKeys: List<String> = MediaTab.entries.mapNotNull { prefKey(it) }

    /** What is stored becomes a view only if it is one of the three names; anything else (an old or a damaged value) is the default. */
    fun parse(raw: String?, tab: MediaTab): MediaView = if (tab == MediaTab.LINKS) MediaView.LIST else MediaView.entries.firstOrNull { it.name == raw } ?: default(tab)

    fun isValid(raw: Any?): Boolean = MediaView.entries.any { it.name == raw }

    /** Tiles side by side for a width in dp: big 2 (3 from 600 dp), small 4 on a phone and more on a wide screen (one per about 100 dp), list 1. */
    fun columns(view: MediaView, widthDp: Int): Int = when (view) {
        MediaView.LIST -> 1
        MediaView.BIG -> if (widthDp >= 600) 3 else 2
        MediaView.SMALL -> (widthDp / 100).coerceAtLeast(4)
    }

    /** Where the entry [anchor] is in the new order of [keys]; the top if it is not there. */
    fun anchorIndex(keys: List<String>, anchor: String?): Int = keys.indexOf(anchor).coerceAtLeast(0)

    /**
     * The keys that mark the place in a grid: an entry stands for itself, a month header for the first entry after it. So the place survives a change to a view without headers
     * (the header on top becomes its first entry), and in a view with headers [anchorIndex] still finds the header first (the first index with that key).
     */
    fun anchorKeys(keys: List<String>, isHeader: List<Boolean>): List<String> {
        val out = ArrayList(keys); var next: String? = null
        for (i in keys.indices.reversed()) if (!isHeader[i]) next = keys[i] else next?.let { out[i] = it }
        return out
    }

    /** The month header that stays on top while the row at index [top] is at the top: the last header at or above it; null if there is none. */
    fun stickyHeader(isHeader: List<Boolean>, top: Int): Int? {
        for (i in minOf(top, isHeader.lastIndex) downTo 0) if (isHeader[i]) return i
        return null
    }
}

/** The choice per tab, kept in the preferences ("media_view_images", "media_view_files"; text "BIG" / "SMALL" / "LIST"). */
class MediaViewStore(private val store: TextStore) {
    fun get(tab: MediaTab): MediaView = MediaViewRules.parse(MediaViewRules.prefKey(tab)?.let { store.get(it) }, tab)

    fun set(tab: MediaTab, view: MediaView) { MediaViewRules.prefKey(tab)?.let { store.put(it, view.name) } }
}

/**
 * Keeps the place in a grid when the number of columns changes (another view, a turn of the phone): the entry that was at the top stays at the top.
 * [seen] is told the first visible index while the user scrolls; once [columns] changes, what the layout then reports is a rounding of the new rows and is not taken ([settling]) until [done].
 */
class PlaceKeeper {
    var anchor: String? = null
        private set
    var settling = false
        private set
    private var cols = -1

    fun seen(index: Int, keys: List<String>) { if (!settling) anchor = keys.getOrNull(index) }

    fun columns(n: Int) { if (cols != -1 && cols != n) settling = true; cols = n }

    /** The index to scroll to after the change; null if nothing was seen yet. */
    fun restoreIndex(keys: List<String>): Int? = anchor?.let { MediaViewRules.anchorIndex(keys, it) }

    fun done() { settling = false }
}
