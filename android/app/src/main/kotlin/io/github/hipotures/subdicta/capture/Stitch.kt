package io.github.hipotures.subdicta.capture

import kotlin.math.abs

/**
 * The arithmetic of a long (scrolling) screenshot, on fingerprints only, so
 * it runs anywhere (tested on the JVM). [LongShot] turns bitmaps into [Rows]
 * and draws the result.
 *
 * Each row is cut into [Rows.strips] vertical strips with a hash each. Between
 * two screens a and b (b scrolled down) the page moved up by d rows:
 * b[k] == a[k + d]. Things over the content (a floating button, a text
 * field, a see-through bar) spoil some strips, so a shift is judged by
 * matching strips, not whole rows.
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

    /**
     * How far the content in [top, bottom) moved up from [a] to [b]: 0 when
     * nothing moved, null when no shift fits.
     *
     * Strips equal at the same place in both screens are things standing
     * over the content (bars, a floating button, a text field) and are not
     * counted; neither are single-colour ones. The shift with the most
     * matching strips wins, if enough of the compared strips match; among
     * shifts nearly as good, the one nearest [expected] (the swipe's length),
     * which settles repeating patterns.
     */
    fun offset(a: Rows, b: Rows, top: Int, bottom: Int, expected: Int): Int? {
        val s = a.strips
        val still = BooleanArray(a.hash.size) { a.hash[it] == b.hash[it] }
        var moving = 0
        for (i in top * s until bottom * s) if (!still[i] && !(a.flat[i] && b.flat[i])) moving++
        if (moving < MIN_EVIDENCE) return 0

        val n = bottom - top
        val matches = IntArray(n)
        val ratios = DoubleArray(n)
        for (d in 1 until n - MIN_OVERLAP) {
            var match = 0
            var counted = 0
            for (k in top until bottom - d) {
                val bi = k * s
                val ai = (k + d) * s
                for (j in 0 until s) {
                    if (still[bi + j] || still[ai + j]) continue
                    if (b.flat[bi + j] && a.flat[ai + j]) continue
                    counted++
                    if (b.hash[bi + j] == a.hash[ai + j]) match++
                }
            }
            matches[d] = match
            ratios[d] = if (counted == 0) 0.0 else match.toDouble() / counted
        }
        val good = (1 until n).filter { ratios[it] >= MIN_RATIO }
        val best = good.maxOfOrNull { matches[it] } ?: return null
        if (best < MIN_EVIDENCE) return null
        return good.filter { matches[it] >= best * NEAR_BEST }.minByOrNull { abs(it - expected) }
    }

    /**
     * Where the stitching boundary goes: above things stuck over the bottom
     * of the content (a text field, a floating button, a fade), so they
     * appear once, at the end, not in every piece. Rows of [a] near [bottom]
     * that do not reappear [d] rows higher in [b] are such things; only the
     * lowest [ZONE] of the content is looked at.
     */
    fun boundary(a: Rows, b: Rows, top: Int, bottom: Int, d: Int): Int {
        val from = maxOf(top + d, bottom - ((bottom - top) * ZONE).toInt())
        val dirty = (from until bottom).firstOrNull { !a.same(it, b, it - d) } ?: return bottom
        return maxOf(top + d, dirty - MARGIN)
    }

    /**
     * The first row of [b] below things over the top of the content (a
     * see-through bar): rows that do not reappear [d] rows lower in [a].
     * New rows must come from below it. [bottom] is the stitching boundary
     * ([boundary]), so what stands over the bottom of [a] does not count.
     */
    fun clearTop(a: Rows, b: Rows, top: Int, bottom: Int, d: Int): Int {
        val to = minOf(bottom - d, top + ((bottom - top) * ZONE).toInt())
        val dirty = (to - 1 downTo top).firstOrNull { !b.same(it, a, it + d) } ?: return top
        return dirty + 1 + MARGIN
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
    private const val MIN_RATIO = 0.3
    private const val NEAR_BEST = 0.9
    private const val MIN_EVIDENCE = 64
    private const val ZONE = 0.35
    private const val MARGIN = 6
}
