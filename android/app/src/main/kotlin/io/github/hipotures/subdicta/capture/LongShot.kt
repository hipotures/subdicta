package io.github.hipotures.subdicta.capture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Rect
import android.util.Log
import android.view.Display
import io.github.hipotures.subdicta.BuildConfig
import io.github.hipotures.subdicta.CropMode
import io.github.hipotures.subdicta.SubdictaApp.Companion.TAG
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * A long screenshot: from the screen already captured, swipe the app up by
 * about half a screen, take the next screen, find how far the content really
 * moved (from the pixels, [Stitch]) and keep only the new rows; until the
 * page stops moving, a limit is reached or the screens no longer match.
 *
 * The swipe is slow and held still before lifting the finger, so the page
 * does not fling on. Runs on its own thread; the service's callbacks on main.
 */
class LongShot(private val service: AccessibilityService, private val first: Capture) {
    /** Why scrolling stopped, for the user. */
    var stop = Stop.LIMIT
        private set

    enum class Stop(val message: String) {
        LIMIT("Long screenshot: the length limit was reached"),
        END("end of page"),
        STILL("Long screenshot: the screen did not move"),
        MISMATCH("Long screenshot: the next screen did not fit onto the previous one"),
        GESTURE("Long screenshot: the swipe was refused"),
        SCREENSHOT("Long screenshot: a screenshot failed"),
    }

    fun run(): Capture {
        val full = first.full
        val w = full.width
        val h = full.height
        // Match only inside the app window: the status bar's clock may change.
        val app = first.crops[CropMode.APP_WINDOW] ?: Rect(0, 0, w, h)
        // A third of the window: enough overlap even with bars and fields over the content.
        val swipe = app.height() / 3

        var prev = full
        var prevRows = rows(full)
        var top = app.top
        var bottom = app.bottom
        /** Rows above it come from every screen; below it only from the last. */
        var cut = bottom
        /** New rows are taken from below it (under a see-through top bar). */
        var clear = top
        val offsets = mutableListOf<Int>()
        val pieces = mutableListOf<Bitmap>()
        var height = h
        while (offsets.size < MAX_FRAMES - 1) {
            if (!swipe(app, swipe)) { stop = Stop.GESTURE; break }
            Thread.sleep(SETTLE_MS)
            val cur = screenshot() ?: run { stop = Stop.SCREENSHOT; null } ?: break
            val curRows = rows(cur)
            if (offsets.isEmpty()) {
                top = maxOf(top, Stitch.fixedTop(prevRows, curRows, h / 3))
                bottom = minOf(bottom, h - Stitch.fixedBottom(prevRows, curRows, h / 3))
                if (bottom - top < MIN_CONTENT) { stop = Stop.STILL; break }
            }
            val d = Stitch.offset(prevRows, curRows, top, bottom, swipe)
            if (d == null) {
                stop = Stop.MISMATCH
                keep(prev, cur)
                break
            }
            if (d == 0) { stop = if (offsets.isEmpty()) Stop.STILL else Stop.END; break }
            if (offsets.isEmpty()) {
                cut = Stitch.boundary(prevRows, curRows, top, bottom, d)
                clear = Stitch.clearTop(prevRows, curRows, top, cut, d)
            }
            if (cut - d < clear) { stop = Stop.MISMATCH; keep(prev, cur); break }
            if (height + d > MAX_HEIGHT) { stop = Stop.LIMIT; break }
            offsets += d
            height += d
            pieces += Bitmap.createBitmap(cur, 0, cut - d, w, d)
            if (prev !== full) prev.recycle()
            prev = cur
            prevRows = curRows
        }
        Log.i(TAG, "long shot: ${offsets.size + 1} screens, offsets $offsets, content $top..$bottom, new rows $clear..$cut, stop: $stop")
        if (offsets.isEmpty()) return first

        val out = Bitmap.createBitmap(w, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(full, Rect(0, 0, w, cut), Rect(0, 0, w, cut), null)
        var y = cut
        for (p in pieces) {
            canvas.drawBitmap(p, 0f, y.toFloat(), null)
            y += p.height
            p.recycle()
        }
        canvas.drawBitmap(prev, Rect(0, cut, w, h), Rect(0, y, w, y + h - cut), null)
        if (prev !== full) prev.recycle()

        val extra = height - h
        return Capture(
            id = first.id,
            full = out,
            at = first.at,
            sourceApp = first.sourceApp,
            sourceAppLabel = first.sourceAppLabel,
            crops = first.crops.mapValues { (_, r) -> Rect(r.left, r.top, r.right, r.bottom + if (r.bottom >= cut) extra else 0) },
            crop = first.crop,
            format = first.format,
            quality = first.quality,
            location = first.location,
            frames = offsets.size + 1,
        ).also { it.draft = first.draft }
    }

    /** Row fingerprints in strips, ignoring the side edges (scroll bars come and go). */
    private fun rows(b: Bitmap): Stitch.Rows {
        val w = b.width
        val from = w * 3 / 100
        val to = w - w * 5 / 100
        val step = (to - from) / STRIPS
        val line = IntArray(w)
        val hash = LongArray(b.height * STRIPS)
        val flat = BooleanArray(b.height * STRIPS)
        for (y in 0 until b.height) {
            b.getPixels(line, 0, w, 0, y, w, 1)
            for (j in 0 until STRIPS) {
                val x0 = from + j * step
                var hsh = -0x340d631b7bdddcdbL
                var same = true
                val p0 = line[x0]
                for (x in x0 until x0 + step) {
                    val p = line[x]
                    hsh = (hsh xor p.toLong()) * 0x100000001b3L
                    if (p != p0) same = false
                }
                hash[y * STRIPS + j] = hsh
                flat[y * STRIPS + j] = same
            }
        }
        return Stitch.Rows(STRIPS, hash, flat)
    }

    /** The two screens that did not fit, for looking into it (debug builds keep the last pair). */
    private fun keep(a: Bitmap, b: Bitmap) {
        if (!BuildConfig.DEBUG) return
        runCatching {
            val dir = File(service.cacheDir, "longshot").apply { mkdirs() }
            for ((name, bmp) in listOf("a.png" to a, "b.png" to b)) {
                File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    /** Swipe up by [distance] in the middle of [area], then hold still and lift. */
    private fun swipe(area: Rect, distance: Int): Boolean {
        val x = area.exactCenterX()
        val y0 = area.top + area.height() * 3 / 4f
        val y1 = y0 - distance
        val move = GestureDescription.StrokeDescription(Path().apply { moveTo(x, y0); lineTo(x, y1) }, 0, SWIPE_MS, true)
        val hold = move.continueStroke(Path().apply { moveTo(x, y1); lineTo(x, y1) }, 0, HOLD_MS, false)
        val done = CompletableFuture<Boolean>()
        val second = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { done.complete(true) }
            override fun onCancelled(g: GestureDescription?) { done.complete(false) }
        }
        val firstCb = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) {
                // Straight away: the finger stays down until the next part comes.
                if (!service.dispatchGesture(GestureDescription.Builder().addStroke(hold).build(), second, null)) done.complete(false)
            }
            override fun onCancelled(g: GestureDescription?) { done.complete(false) }
        }
        service.mainExecutor.execute {
            if (!service.dispatchGesture(GestureDescription.Builder().addStroke(move).build(), firstCb, null)) done.complete(false)
        }
        return runCatching { done.get(SWIPE_MS + HOLD_MS + 2_000, TimeUnit.MILLISECONDS) }.getOrDefault(false)
    }

    private fun screenshot(): Bitmap? {
        repeat(3) {
            val out = CompletableFuture<Bitmap?>()
            var retry = false
            service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    out.complete(result.hardwareBuffer.use { buffer ->
                        Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    })
                }

                override fun onFailure(errorCode: Int) {
                    Log.w(TAG, "long shot: takeScreenshot failed: $errorCode")
                    retry = errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT
                    out.complete(null)
                }
            })
            val b = runCatching { out.get(5, TimeUnit.SECONDS) }.getOrNull()
            if (b != null || !retry) return b
            Thread.sleep(400)
        }
        return null
    }

    companion object {
        /** Screens at most, and the height a WebP can hold. */
        const val MAX_FRAMES = 20
        const val MAX_HEIGHT = 16_383
        private const val STRIPS = 8
        private const val MIN_CONTENT = 300
        private const val SWIPE_MS = 700L
        private const val HOLD_MS = 250L
        /** For the page (and an overscroll stretch) to come to rest. */
        private const val SETTLE_MS = 450L
    }
}
