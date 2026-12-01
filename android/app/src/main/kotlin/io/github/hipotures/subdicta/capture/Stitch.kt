package io.github.hipotures.subdicta.capture

/**
 * The arithmetic of a long (scrolling) screenshot, on row fingerprints only,
 * so it runs anywhere (tested on the JVM). [LongShot] turns bitmaps into
 * [Rows] and draws the result.
 *
 * Between two screens a and b (b scrolled down), the page content moved up
 * by d rows: b[k] == a[k + d] for content rows. Rows that stay put at the top
 * (app bar) and bottom (bottom bar, banner) are not content and are left out
 * of the matching.
 */
object Stitch {
    /** One screen: a hash per row and whether the row is a single colour (no evidence). */
    class Rows(val hash: LongArray, val flat: BooleanArray) {
        val size get() = hash.size
    }

    /** Rows equal at the same place from the top, at most [limit]. */
    fun fixedTop(a: Rows, b: Rows, limit: Int): Int {
        var n = 0
        while (n < limit && n < a.size && a.hash[n] == b.hash[n]) n++
        return n
    }

    /** Rows equal at the same place from the bottom, at most [limit]. */
    fun fixedBottom(a: Rows, b: Rows, limit: Int): Int {
        var n = 0
        while (n < limit && n < a.size && a.hash[a.size - 1 - n] == b.hash[b.size - 1 - n]) n++
        return n
    }

    /** The content rows [top, bottom) are the same in both: nothing scrolled. */
    fun same(a: Rows, b: Rows, top: Int, bottom: Int): Boolean =
        (top until bottom).all { a.hash[it] == b.hash[it] }

    /**
     * How far the content in [top, bottom) moved up from [a] to [b], or null
     * if no shift matches well. Among good shifts the one nearest [expected]
     * (the gesture's length) wins, which settles repeating patterns.
     */
    fun offset(a: Rows, b: Rows, top: Int, bottom: Int, expected: Int): Int? {
        val n = bottom - top
        var best: Int? = null
        for (d in 1 until n - MIN_OVERLAP) {
            val overlap = n - d
            var match = 0
            var evidence = 0
            for (k in 0 until overlap) {
                if (b.hash[top + k] == a.hash[top + k + d]) {
                    match++
                    if (!b.flat[top + k]) evidence++
                }
            }
            if (match < overlap * MIN_MATCH || evidence < MIN_EVIDENCE) continue
            if (best == null || kotlin.math.abs(d - expected) < kotlin.math.abs(best - expected)) best = d
        }
        return best
    }

    /**
     * The pieces of the result, as (screen index, first row, end row): all of
     * the first screen above [bottom], then the [offsets] new rows of each
     * next screen, then the fixed bottom of the last one.
     */
    fun pieces(height: Int, bottom: Int, offsets: List<Int>): List<Triple<Int, Int, Int>> = buildList {
        add(Triple(0, 0, bottom))
        offsets.forEachIndexed { i, d -> add(Triple(i + 1, bottom - d, bottom)) }
        if (bottom < height) add(Triple(offsets.size, bottom, height))
    }

    private const val MIN_OVERLAP = 48
    private const val MIN_MATCH = 0.97
    private const val MIN_EVIDENCE = 16
}
