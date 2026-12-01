package io.github.hipotures.subdicta.watch

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import io.github.hipotures.subdicta.R
import io.github.hipotures.subdicta.SubdictaApp.Companion.TAG
import io.github.hipotures.subdicta.dictate.DictateActivity

/**
 * The floating mic button over the current app. Disappears by itself after
 * [TIMEOUT_MS]; a tap opens [DictateActivity] for the screenshot. Main thread only.
 *
 * Samsung's screenshot toolbar (window "SmartCapture") covers the whole screen
 * above every app overlay for a few seconds and swallows the first tap. So any
 * touch outside the button restarts the timeout: the first tap closes the
 * toolbar, the second one reaches the button.
 */
class MicOverlay(context: Context) {
    private val ctx: Context = context.createWindowContext(
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        null,
    )
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val autoHide = Runnable { hide() }
    private var view: View? = null
    private var path: String? = null

    fun show(screenshot: String) {
        if (!Settings.canDrawOverlays(ctx)) {
            Log.w(TAG, "no overlay permission; not showing the mic button")
            return
        }
        path = screenshot
        if (view == null) {
            val v = button()
            runCatching { wm.addView(v, params()) }
                .onSuccess { view = v }
                .onFailure { Log.w(TAG, "overlay addView failed", it) }
        }
        restartTimeout()
    }

    private fun restartTimeout() {
        main.removeCallbacks(autoHide)
        main.postDelayed(autoHide, TIMEOUT_MS)
    }

    fun hide() {
        main.removeCallbacks(autoHide)
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }

    private fun button(): View = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_mic)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(16)
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xE6D32F2F.toInt())
        }
        contentDescription = "Describe screenshot"
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) restartTimeout()
            false
        }
        setOnClickListener {
            Log.i(TAG, "mic tapped for $path")
            val target = path
            hide()
            if (target != null) DictateActivity.start(ctx, target)
        }
    }

    private fun params() = WindowManager.LayoutParams(
        dp(64), dp(64),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        x = dp(16)
    }

    private fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    companion object {
        const val TIMEOUT_MS = 4_000L
    }
}
