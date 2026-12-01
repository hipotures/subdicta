package io.github.hipotures.subdicta.watch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.hipotures.subdicta.MainActivity
import io.github.hipotures.subdicta.R
import io.github.hipotures.subdicta.SubdictaApp.Companion.TAG
import io.github.hipotures.subdicta.ffi.isScreenshot
import io.github.hipotures.subdicta.subdicta
import java.io.File

/**
 * Foreground service: watches MediaStore images and, for each new screenshot,
 * shows the floating mic button ([MicOverlay]).
 *
 * MediaStore notifies several times per file (insert while pending, update when
 * published, rescans); each notification only schedules a short, debounced
 * query of the newest images, and every screenshot path is handled once.
 */
class ScreenshotService : Service() {
    private val thread = HandlerThread("screenshot-watch").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private lateinit var overlay: MicOverlay

    /** Screenshots already handled (bounded, oldest dropped). */
    private val seen = LinkedHashSet<String>()

    /** Screenshots taken before the watcher started are not offered. */
    private val startedAtSec = System.currentTimeMillis() / 1000

    private val scan = Runnable { scanNewest() }

    private val observer = object : ContentObserver(worker) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            worker.removeCallbacks(scan)
            worker.postDelayed(scan, DEBOUNCE_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        overlay = MicOverlay(this)
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        Log.i(TAG, "watching screenshots")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(observer)
        thread.quitSafely()
        main.post { overlay.hide() }
        super.onDestroy()
        Log.i(TAG, "stopped watching")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun scanNewest() {
        val since = maxOf(System.currentTimeMillis() / 1000 - WINDOW_SEC, startedAtSec)
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DATE_ADDED} >= ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(since.toString()))
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.MediaColumns.DATE_ADDED))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, 5)
        }
        @Suppress("DEPRECATION") // DATA: the real path, which Rust needs
        val projection = arrayOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
        )
        // Pending (still being written) rows are excluded by default: a
        // screenshot shows up here once it is complete.
        val found = runCatching {
            contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, args, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        // Subdicta's own captures already carry their note.
                        if (c.getString(3) == packageName) continue
                        val path = c.getString(0) ?: run {
                            val rel = c.getString(1) ?: return@run null
                            val name = c.getString(2) ?: return@run null
                            @Suppress("DEPRECATION")
                            File(Environment.getExternalStorageDirectory(), rel + name).path
                        }
                        if (path != null) add(path)
                    }
                }
            }.orEmpty()
        }.getOrElse {
            Log.w(TAG, "MediaStore query failed", it)
            emptyList()
        }
        // Oldest first, so the newest screenshot ends up on the button.
        for (path in found.asReversed()) {
            if (path in seen || !isScreenshot(path) || File(path).length() == 0L) continue
            remember(path)
            Log.i(TAG, "new screenshot $path")
            subdicta.prefs.addRecent(path)
            main.post { overlay.show(path) }
        }
    }

    private fun remember(path: String) {
        seen.add(path)
        if (seen.size > SEEN_MAX) seen.remove(seen.first())
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Subdicta is listening")
            .setContentText("After a screenshot a mic button shows for 4 s.")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "watch"
        private const val NOTIFICATION_ID = 1
        private const val DEBOUNCE_MS = 300L
        private const val WINDOW_SEC = 30L
        private const val SEEN_MAX = 200

        fun createChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL, "Screenshot watcher", NotificationManager.IMPORTANCE_MIN),
            )
        }

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, ScreenshotService::class.java))
            }.onFailure { Log.w(TAG, "cannot start the watcher", it) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenshotService::class.java))
        }
    }
}
