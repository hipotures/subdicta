package io.github.hipotures.subdicta

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import io.github.hipotures.subdicta.capture.CaptureService

/** Everything the app needs from Android, each with a check and a way to the right settings screen. */
object Perms {
    enum class Kind { CAPTURE, MIC, FILES, LOCATION, OVERLAY, NOTIFICATIONS, BATTERY }

    data class Item(val kind: Kind, val label: String, val hint: String?, val required: Boolean, val granted: Boolean)

    /** What the current settings need: capture always, location if on, the legacy watcher's if on. */
    fun all(context: Context, prefs: Prefs): List<Item> = buildList {
        add(Item(Kind.CAPTURE, "Screenshot service", "Accessibility: takes the screenshot", true, CaptureService.enabled(context)))
        add(Item(Kind.MIC, "Microphone", "Dictation", true, runtime(context, Manifest.permission.RECORD_AUDIO)))
        add(Item(Kind.FILES, "All files access", "Writes into DCIM/Screenshots", true, Environment.isExternalStorageManager()))
        if (prefs.location) add(Item(Kind.LOCATION, "Location", "GPS in the file's EXIF", false, location(context)))
        if (prefs.listening) {
            add(Item(Kind.OVERLAY, "Display over other apps", "Legacy: mic button", true, Settings.canDrawOverlays(context)))
            add(Item(Kind.NOTIFICATIONS, "Notifications", "Legacy: watcher notice", false, notifications(context)))
            add(Item(Kind.BATTERY, "Unrestricted battery", "Legacy: watcher stays alive", false, battery(context)))
        }
    }

    fun runtime(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun location(context: Context): Boolean =
        runtime(context, Manifest.permission.ACCESS_FINE_LOCATION) || runtime(context, Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun notifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            runtime(context, Manifest.permission.POST_NOTIFICATIONS)

    private fun battery(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    /** The runtime permissions behind [kind] (asked together), or null for the special-access ones. */
    @SuppressLint("InlinedApi")
    fun runtimePermissions(kind: Kind): Array<String>? = when (kind) {
        Kind.MIC -> arrayOf(Manifest.permission.RECORD_AUDIO)
        Kind.LOCATION -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        Kind.NOTIFICATIONS ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else null
        else -> null
    }

    /** Opens the settings screen for [kind]. */
    @SuppressLint("BatteryLife") // the legacy watcher has to survive in the background
    fun openSettings(context: Context, kind: Kind) {
        val pkg = "package:${context.packageName}".toUri()
        val (intent, fallback) = when (kind) {
            Kind.CAPTURE -> accessibilityDetails(context) to Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            Kind.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg) to
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
            Kind.FILES -> Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg) to
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            Kind.BATTERY -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg) to
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            Kind.MIC, Kind.NOTIFICATIONS, Kind.LOCATION -> appDetails(context) to appDetails(context)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(fallback)
        }
    }

    /** The service's own page in accessibility settings (not public API; falls back to the list). */
    private fun accessibilityDetails(context: Context): Intent =
        Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(
            Intent.EXTRA_COMPONENT_NAME,
            ComponentName(context, CaptureService::class.java).flattenToString(),
        )

    fun appDetails(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
}
