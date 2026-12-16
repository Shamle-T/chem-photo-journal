package com.shamle.chemphotojournal.core.compare

/**
 * How 1–4 photos are arranged on the compare screen. [rows] lists how many panes sit in each row
 * (top to bottom); [rowWeights] gives each row its share of the height.
 *
 * Portrait phones stack two photos (each gets the full width); landscape puts them side by side.
 * Three photos get one large pane plus two small ones in portrait, three columns in landscape.
 * Four photos are always a 2x2 grid.
 */
data class CompareLayout(val rows: List<Int>, val rowWeights: List<Float>) {
    val paneCount: Int get() = rows.sum()

    companion object {
        const val MIN_PHOTOS = 2
        const val MAX_PHOTOS = 4

        fun forCount(count: Int, landscape: Boolean): CompareLayout = when (count.coerceIn(1, MAX_PHOTOS)) {
            1 -> CompareLayout(listOf(1), listOf(1f))
            2 -> if (landscape) CompareLayout(listOf(2), listOf(1f)) else CompareLayout(listOf(1, 1), listOf(1f, 1f))
            3 -> if (landscape) CompareLayout(listOf(3), listOf(1f)) else CompareLayout(listOf(1, 2), listOf(1.4f, 1f))
            else -> CompareLayout(listOf(2, 2), listOf(1f, 1f))
        }

        /** Parses the `compare/{ids}` route argument; ignores junk and duplicates, keeps at most [MAX_PHOTOS]. */
        fun parseIds(raw: String?): List<Long> =
            raw.orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.distinct().take(MAX_PHOTOS)
    }
}
