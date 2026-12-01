package io.github.hipotures.subdicta.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class StitchTest {
    private val strips = 8

    /** A long page: random cells with blank rows here and there. */
    private val page = Array(4000) { y -> LongArray(strips) { if (y % 200 < 30) 0L else Random(y * 31 + it).nextLong() } }

    /**
     * The screen at [scroll]: 100-row app bar, 2000 rows of page, 150-row
     * bottom bar; with [fab], a button fixed over strips 6-7 of rows 1900-2050.
     */
    private fun screen(scroll: Int, fab: Boolean = false, veils: Boolean = false): Stitch.Rows {
        val hash = LongArray(2250 * strips)
        for (y in 0 until 2250) for (j in 0 until strips) {
            hash[y * strips + j] = when {
                y < 100 -> 1_000_000L + y
                y >= 2100 -> 2_000_000L + y
                fab && y in 1900 until 2050 && j >= 6 -> 3_000_000L + y
                // See-through bar at the top, a field with a fade at the bottom: the page shows through.
                veils && (y in 100 until 340 || y in 1600 until 2100) -> page[scroll + y - 100][j] xor 0x5555L
                else -> page[scroll + y - 100][j]
            }
        }
        return Stitch.Rows(strips, hash, BooleanArray(hash.size) { hash[it] == 0L })
    }

    @Test fun findsBarsAndShift() {
        val a = screen(0)
        val b = screen(700)
        assertEquals(100, Stitch.fixedTop(a, b, 750))
        assertEquals(150, Stitch.fixedBottom(a, b, 750))
        assertEquals(700, Stitch.offset(a, b, 100, 2100, 1000))
        assertEquals(2100, Stitch.boundary(a, b, 100, 2100, 700))
    }

    @Test fun floatingButtonIsToleratedAndLeftForTheEnd() {
        val a = screen(0, fab = true)
        val b = screen(700, fab = true)
        assertEquals(700, Stitch.offset(a, b, 100, 2100, 1000))
        assertEquals(1900 - 6, Stitch.boundary(a, b, 100, 2100, 700))
    }

    @Test fun overlaysTopAndBottom() {
        val a = screen(0, veils = true)
        val b = screen(700, veils = true)
        assertEquals(700, Stitch.offset(a, b, 100, 2100, 650))
        assertEquals(1600 - 6, Stitch.boundary(a, b, 100, 2100, 700))
        assertEquals(340 + 6, Stitch.clearTop(a, b, 100, 1600 - 6, 700))
    }

    @Test fun nothingMoved() {
        assertEquals(0, Stitch.offset(screen(1000, fab = true), screen(1000, fab = true), 100, 2100, 700))
    }

    @Test fun unrelatedScreensDoNotMatch() {
        val hash = LongArray(2250 * strips) { Random(10_000 + it).nextLong() }
        val other = Stitch.Rows(strips, hash, BooleanArray(hash.size))
        assertNull(Stitch.offset(screen(0), other, 100, 2100, 1000))
    }

    @Test fun piecesRebuildThePage() {
        val shots = listOf(0, 700, 1400).map { screen(it) }
        val out = Stitch.pieces(2250, 2100, listOf(700, 700))
            .flatMap { (i, from, to) -> (from until to).map { shots[i].hash[it * strips] } }
        assertEquals(100 + 3400 + 150, out.size)
        assertEquals((0 until 100).map { 1_000_000L + it }, out.subList(0, 100))
        assertEquals((0 until 3400).map { page[it][0] }, out.subList(100, 3500))
        assertEquals((2100 until 2250).map { 2_000_000L + it }, out.subList(3500, 3650))
    }
}
