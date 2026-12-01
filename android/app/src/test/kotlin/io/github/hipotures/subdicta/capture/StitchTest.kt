package io.github.hipotures.subdicta.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StitchTest {
    /** A long page of random rows with blank stretches. */
    private val page = LongArray(4000) { if (it % 200 < 30) 0L else Random(it).nextLong() }

    /** The screen at [scroll]: 100-row app bar, 2000 rows of page, 150-row bottom bar. */
    private fun screen(scroll: Int): Stitch.Rows {
        val h = LongArray(2250) { y ->
            when {
                y < 100 -> 1_000_000L + y
                y >= 2100 -> 2_000_000L + y
                else -> page[scroll + y - 100]
            }
        }
        return Stitch.Rows(h, BooleanArray(h.size) { h[it] == 0L })
    }

    @Test fun findsBarsAndShift() {
        val a = screen(0)
        val b = screen(700)
        assertEquals(100, Stitch.fixedTop(a, b, 750))
        assertEquals(150, Stitch.fixedBottom(a, b, 750))
        assertEquals(700, Stitch.offset(a, b, 100, 2100, 1000))
    }

    @Test fun endOfPage() {
        assertTrue(Stitch.same(screen(1000), screen(1000), 100, 2100))
        assertFalse(Stitch.same(screen(1000), screen(990), 100, 2100))
    }

    @Test fun unrelatedScreensDoNotMatch() {
        val other = Stitch.Rows(LongArray(2250) { Random(10_000 + it).nextLong() }, BooleanArray(2250))
        assertNull(Stitch.offset(screen(0), other, 100, 2100, 1000))
    }

    @Test fun piecesRebuildThePage() {
        val shots = listOf(0, 700, 1400).map(::screen)
        val out = Stitch.pieces(2250, 2100, listOf(700, 700))
            .flatMap { (i, from, to) -> (from until to).map { shots[i].hash[it] } }
        assertEquals(100 + 3400 + 150, out.size)
        assertEquals((0 until 100).map { 1_000_000L + it }, out.subList(0, 100))
        assertEquals(page.toList().subList(0, 3400), out.subList(100, 3500))
        assertEquals((2100 until 2250).map { 2_000_000L + it }, out.subList(3500, 3650))
    }
}
