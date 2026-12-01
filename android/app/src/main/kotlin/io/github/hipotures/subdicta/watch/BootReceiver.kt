package io.github.hipotures.subdicta.watch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.hipotures.subdicta.subdicta

/** Restarts the watcher after a reboot or an app update (`adb install -r`), if it was on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                if (context.subdicta.prefs.listening) ScreenshotService.start(context)
        }
    }
}
