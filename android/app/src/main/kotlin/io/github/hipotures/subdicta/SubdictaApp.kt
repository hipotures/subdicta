package io.github.hipotures.subdicta

import android.app.Application
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import io.github.hipotures.subdicta.ffi.writePatch
import io.github.hipotures.subdicta.watch.ScreenshotService
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class SubdictaApp : Application() {
    val prefs: Prefs by lazy { Prefs(this) }

    /** File writes, one at a time, off the main thread. */
    val io: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "subdicta-io") }

    private val main = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        ScreenshotService.createChannel(this)
    }

    /**
     * Saves [text] as a B-Ring metadata patch (`<screenshot>.xmp` next to the
     * screenshot, written by Rust); the screenshot itself is not touched, so
     * B-Ring does not upload it twice. The patch is announced to MediaStore so
     * sync apps notice it. Runs after the dictation dialog has already closed;
     * the result is a toast.
     */
    fun saveDescription(path: String, text: String) {
        io.execute {
            val result = runCatching {
                val patch = writePatch(path, packageName, text)
                prefs.setDescription(path, text)
                MediaScannerConnection.scanFile(this, arrayOf(patch), null, null)
                Log.i(TAG, "patch written $patch")
            }
            result.exceptionOrNull()?.let { Log.e(TAG, "patch for $path", it) }
            main.post {
                val msg = result.fold({ "Description saved" }, { "Not saved: ${it.message}" })
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    companion object {
        const val TAG = "Subdicta"
    }
}

val Context.subdicta: SubdictaApp get() = applicationContext as SubdictaApp
