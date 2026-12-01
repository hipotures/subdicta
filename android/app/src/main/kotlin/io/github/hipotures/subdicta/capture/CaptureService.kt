package io.github.hipotures.subdicta.capture

import android.Manifest
import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import io.github.hipotures.subdicta.CropMode
import io.github.hipotures.subdicta.Perms
import io.github.hipotures.subdicta.SubdictaApp.Companion.TAG
import io.github.hipotures.subdicta.dictate.DictateActivity
import io.github.hipotures.subdicta.subdicta
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Takes the screenshots: an accessibility service, because that is the only
 * way for an app to get the screen as pixels in memory
 * ([takeScreenshot]) without a per-capture consent dialog. Also knows the
 * windows on screen, so it can name the source app and find the status and
 * navigation bars to crop away.
 *
 * Triggered by the accessibility button / shortcut and by the Quick Settings
 * tile ([CaptureTileService]).
 */
class CaptureService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var lastShot = 0L
    private val buttonCallback = object : AccessibilityButtonController.AccessibilityButtonCallback() {
        override fun onClicked(controller: AccessibilityButtonController) = capture(BUTTON_DELAY_MS)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        accessibilityButtonController.registerAccessibilityButtonCallback(buttonCallback)
        Log.i(TAG, "capture service connected")
        // An update has just dropped the shortcuts: put back the chosen ones.
        // (Again a little later, in case the system clears them after binding.)
        Shortcuts.apply(this)
        main.postDelayed({ Shortcuts.apply(this) }, 3_000)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        accessibilityButtonController.unregisterAccessibilityButtonCallback(buttonCallback)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    /** From the tile: the shade is open over the app, so close it first. */
    fun captureFromShade() {
        performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        capture(SHADE_DELAY_MS)
    }

    fun capture(delayMs: Long) {
        main.postDelayed({ shoot() }, delayMs)
    }

    private fun shoot() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastShot < MIN_INTERVAL_MS) return
        lastShot = now
        val at = ZonedDateTime.now().truncatedTo(ChronoUnit.SECONDS)
        val windows = runCatching { windows.toList() }.getOrDefault(emptyList())
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val bitmap = result.hardwareBuffer.use { buffer ->
                    Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                }
                if (bitmap == null) {
                    toast("Screenshot failed")
                    return
                }
                start(bitmap, at, windows)
            }

            override fun onFailure(errorCode: Int) {
                Log.w(TAG, "takeScreenshot failed: $errorCode")
                toast(
                    if (errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) "This app does not allow screenshots"
                    else "Screenshot failed ($errorCode)",
                )
            }
        })
    }

    private fun start(full: Bitmap, at: ZonedDateTime, windows: List<AccessibilityWindowInfo>) {
        val prefs = subdicta.prefs
        val app = windows.appWindow()
        val pkg = app?.root?.packageName?.toString()
        val label = pkg?.let { p ->
            runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() }.getOrNull()
        }
        val screen = Rect(0, 0, full.width, full.height)
        val noBars = withoutSystemBars(screen, windows)
        val appRect = Rect(noBars).apply {
            val b = Rect().also { app?.getBoundsInScreen(it) }
            if (app != null && !intersect(b)) set(noBars)
        }
        val crops = mapOf(CropMode.NONE to screen, CropMode.SYSTEM_BARS to noBars, CropMode.APP_WINDOW to appRect)
        val capture = Capture(
            id = SystemClock.elapsedRealtimeNanos(),
            full = full,
            at = at,
            sourceApp = pkg,
            sourceAppLabel = label,
            crops = crops,
            crop = prefs.crop,
            format = prefs.format,
            quality = prefs.jpegQuality,
            location = if (prefs.location) location() else CompletableFuture.completedFuture(null),
        )
        if (prefs.ocr) capture.ocr = Ocr.recognize(capture.cropped())
        Capture.put(capture)
        Log.i(TAG, "captured ${full.width}x${full.height} from $pkg; crops $crops")
        DictateActivity.startCapture(this, capture.id)
    }

    /**
     * Long screenshot of a capture whose sheet has just gone away: scroll and
     * stitch on a worker thread, then the sheet again with the result.
     */
    fun longShot(id: Long) {
        val first = Capture.get(id) ?: return
        Thread({
            Thread.sleep(SHEET_GONE_MS)
            val shot = LongShot(this, first)
            val long = runCatching { shot.run() }
                .onFailure { Log.e(TAG, "long shot", it) }.getOrDefault(first)
            if (long !== first) {
                if (subdicta.prefs.ocr) long.ocr = Ocr.recognizeTall(long.cropped(), first.full.height)
                Capture.put(long)
            }
            main.post {
                if (long === first) toast(shot.stop.message)
                DictateActivity.startCapture(this, id)
            }
        }, "long-shot").start()
    }

    /** The app the user is looking at: the focused/active application window. */
    private fun List<AccessibilityWindowInfo>.appWindow(): AccessibilityWindowInfo? {
        val apps = filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root?.packageName != packageName }
        return apps.firstOrNull { it.isFocused } ?: apps.firstOrNull { it.isActive } ?: apps.firstOrNull()
    }

    /**
     * [screen] minus the status and navigation bars that are showing: system
     * windows spanning an edge. With a full-screen app they are not there and
     * nothing is cut.
     */
    private fun withoutSystemBars(screen: Rect, windows: List<AccessibilityWindowInfo>): Rect {
        val r = Rect(screen)
        val b = Rect()
        for (w in windows) {
            if (w.type != AccessibilityWindowInfo.TYPE_SYSTEM) continue
            w.getBoundsInScreen(b)
            val wide = b.width() >= screen.width() * 9 / 10 && b.height() < screen.height() / 6
            val tall = b.height() >= screen.height() * 9 / 10 && b.width() < screen.width() / 6
            when {
                wide && b.top <= screen.top -> r.top = maxOf(r.top, b.bottom)
                wide && b.bottom >= screen.bottom -> r.bottom = minOf(r.bottom, b.top)
                tall && b.left <= screen.left -> r.left = maxOf(r.left, b.right)
                tall && b.right >= screen.right -> r.right = minOf(r.right, b.left)
            }
        }
        return if (r.width() > 0 && r.height() > 0) r else Rect(screen)
    }

    /** A current fix if one comes quickly, else a recent last-known one. */
    private fun location(): CompletableFuture<Location?> {
        val out = CompletableFuture<Location?>()
        if (!Perms.runtime(this, Manifest.permission.ACCESS_FINE_LOCATION) &&
            !Perms.runtime(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            out.complete(null)
            return out
        }
        val lm = getSystemService(LocationManager::class.java)
        val provider = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.hasProvider(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            else -> LocationManager.NETWORK_PROVIDER
        }
        val recent = runCatching {
            @Suppress("MissingPermission")
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, provider)
                .mapNotNull { lm.getLastKnownLocation(it) }
                .filter { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < TimeUnit.MINUTES.toNanos(10) }
                .maxByOrNull { it.elapsedRealtimeNanos }
        }.getOrNull()
        runCatching {
            @Suppress("MissingPermission")
            lm.getCurrentLocation(provider, null, mainExecutor) { out.complete(it ?: recent) }
        }.onFailure { out.complete(recent) }
        main.postDelayed({ out.complete(recent) }, LOCATION_TIMEOUT_MS)
        return out
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    companion object {
        private const val MIN_INTERVAL_MS = 333L
        private const val BUTTON_DELAY_MS = 150L
        private const val SHADE_DELAY_MS = 700L
        private const val LOCATION_TIMEOUT_MS = 3_000L
        /** For the sheet (and the keyboard) to close before the first swipe. */
        private const val SHEET_GONE_MS = 700L

        /** The running service, if the user has enabled it. */
        @Volatile var instance: CaptureService? = null
            private set

        fun enabled(context: Context): Boolean {
            val me = ComponentName(context, CaptureService::class.java).flattenToString()
            val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            return list.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
