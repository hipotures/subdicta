package io.github.hipotures.subdicta.capture

import kotlin.math.abs

/**
 * The arithmetic of a long (scrolling) screenshot, on fingerprints only, so
 * it runs anywhere (tested on the JVM). [LongShot] turns bitmaps into [Rows]
 * and draws the result.
 *
 * Each row is cut into [Rows.strips] vertical strips with a hash each. Between
 * two screens a and b (b scrolled down) the page moved up by d rows:
 * b[k] == a[k + d]. Things that stay put over the content (a floating button,
 * a see-through bar) spoil some strips, so a shift is judged by the share of
 * matching strips, and single-colour strips (no evidence) are not counted.
 */
object Stitch {
    class Rows(val strips: Int, val hash: LongArray, val flat: BooleanArray) {
        val size get() = hash.size / strips

        /** All strips of row [y] equal row [y2] of [other]. */
        fun same(y: Int, other: Rows, y2: Int): Boolean =
            (0 until strips).all { hash[y * strips + it] == other.hash[y2 * strips + it] }
    }

    /** Rows equal at the same place from the top, at most [limit]. */
    fun fixedTop(a: Rows, b: Rows, limit: Int): Int {
        var n = 0
        while (n < limit && n < a.size && a.same(n, b, n)) n++
        return n
    }

    /** Rows equal at the same place from the bottom, at most [limit]. */
    fun fixedBottom(a: Rows, b: Rows, limit: Int): Int {
        var n = 0
        while (n < limit && n < a.size && a.same(a.size - 1 - n, b, b.size - 1 - n)) n++
        return n
    }

    /** The rows [top, bottom) are the same in both: nothing scrolled. */
    fun same(a: Rows, b: Rows, top: Int, bottom: Int): Boolean = (top until bottom).all { a.same(it, b, it) }

    /**
     * How far the content in [top, bottom) moved up from [a] to [b], or null
     * if no shift matches well. Among the best shifts the one nearest
     * [expected] (the swipe's length) wins, which settles repeating patterns.
     */
    fun offset(a: Rows, b: Rows, top: Int, bottom: Int, expected: Int): Int? {
        val s = a.strips
        val n = bottom - top
        val scores = DoubleArray(n)
        var best = 0.0
        for (d in 1 until n - MIN_OVERLAP) {
            var match = 0
            var counted = 0
            for (k in top until bottom - d) {
                val bi = k * s
                val ai = (k + d) * s
                for (j in 0 until s) {
                    if (b.flat[bi + j] && a.flat[ai + j]) continue
                    counted++
                    if (b.hash[bi + j] == a.hash[ai + j]) match++
                }
            }
            if (match < MIN_EVIDENCE) continue
            scores[d] = match.toDouble() / counted
            if (scores[d] > best) best = scores[d]
        }
        if (best < MIN_SCORE) return null
        return (1 until n).filter { scores[it] >= best - NEAR_BEST }.minByOrNull { abs(it - expected) }
    }

    /**
     * Where the stitching boundary goes: above things stuck over the bottom
     * of the content (a floating button, a see-through bar), so they appear
     * once, at the end, not in every piece. Rows of [a] near [bottom] that do
     * not reappear [d] rows higher in [b] are such things; only the lowest
     * [ZONE] of the content is looked at.
     */
    fun boundary(a: Rows, b: Rows, top: Int, bottom: Int, d: Int): Int {
        val from = maxOf(top + d, bottom - ((bottom - top) * ZONE).toInt())
        val dirty = (from until bottom).firstOrNull { !a.same(it, b, it - d) } ?: return bottom
        return maxOf(top + d, dirty - MARGIN)
    }

    /**
     * The pieces of the result, as (screen index, first row, end row): all of
     * the first screen above [bottom], then the [offsets] new rows of each
     * next screen, then the rest of the last one.
     */
    fun pieces(height: Int, bottom: Int, offsets: List<Int>): List<Triple<Int, Int, Int>> = buildList {
        add(Triple(0, 0, bottom))
        offsets.forEachIndexed { i, d -> add(Triple(i + 1, bottom - d, bottom)) }
        if (bottom < height) add(Triple(offsets.size, bottom, height))
    }

    private const val MIN_OVERLAP = 48
    private const val MIN_SCORE = 0.6
    private const val NEAR_BEST = 0.02
    private const val MIN_EVIDENCE = 64
    private const val ZONE = 0.35
    private const val MARGIN = 6
}
