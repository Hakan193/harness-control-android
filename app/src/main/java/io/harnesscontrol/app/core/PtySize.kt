package io.harnesscontrol.app.core

/** Character cells of a terminal: columns x rows. */
data class PtySize(val cols: Int, val rows: Int) {
    companion object {
        /** What the server assumes until the screen has told it otherwise. Only a fallback. */
        val FALLBACK = PtySize(80, 24)

        /** The terminal library's own rule: whole cells that fit, at least one. */
        fun fit(widthPx: Int, heightPx: Int, cellWidthPx: Float, cellHeightPx: Float): PtySize {
            require(cellWidthPx > 0f && cellHeightPx > 0f) { "cell size must be positive" }
            return PtySize(
                (widthPx / cellWidthPx).toInt().coerceAtLeast(1),
                (heightPx / cellHeightPx).toInt().coerceAtLeast(1),
            )
        }
    }
}
