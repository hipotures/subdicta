package io.github.hipotures.subdicta

import android.app.Application
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import io.github.hipotures.subdicta.ffi.writeDescription
import io.github.hipotures.subdicta.watch.ScreenshotService
import java.io.File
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
     * Writes [text] into the screenshot's XMP (Rust), bumps its mtime and has
     * MediaStore rescan it, so the gallery and backup apps see the new version.
     * Runs after the dictation dialog has already closed; the result is a toast.
     */
    fun saveDescription(path: String, text: String) {
        io.execute {
            val result = runCatching {
                writeDescription(path, text)
                // The write already moved the mtime; make sure even if FUSE kept it.
                File(path).setLastModified(System.currentTimeMillis())
                MediaScannerConnection.scanFile(this, arrayOf(path), null, null)
            }
            result.exceptionOrNull()?.let { Log.e(TAG, "write $path", it) }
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
