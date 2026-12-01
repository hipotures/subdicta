package io.github.hipotures.subdicta

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.net.toUri

/** Everything the app needs from Android, each with a check and a way to the right settings screen. */
object Perms {
    enum class Kind { MIC, OVERLAY, FILES, NOTIFICATIONS, BATTERY }

    data class Item(val kind: Kind, val label: String, val required: Boolean, val granted: Boolean)

    fun all(context: Context): List<Item> = listOf(
        Item(Kind.MIC, "Mikrofon", true, runtime(context, Manifest.permission.RECORD_AUDIO)),
        Item(Kind.OVERLAY, "Wyświetlanie nad innymi aplikacjami", true, Settings.canDrawOverlays(context)),
        Item(Kind.FILES, "Dostęp do wszystkich plików", true, Environment.isExternalStorageManager()),
        Item(Kind.NOTIFICATIONS, "Powiadomienia", false, notifications(context)),
        Item(Kind.BATTERY, "Bez optymalizacji baterii", false, battery(context)),
    )

    fun runtime(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun notifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            runtime(context, Manifest.permission.POST_NOTIFICATIONS)

    private fun battery(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    /** The runtime permission behind [kind], or null for the special-access ones. */
    @SuppressLint("InlinedApi")
    fun runtimePermission(kind: Kind): String? = when (kind) {
        Kind.MIC -> Manifest.permission.RECORD_AUDIO
        Kind.NOTIFICATIONS ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null
        else -> null
    }

    /** Opens the settings screen for [kind]. */
    @SuppressLint("BatteryLife") // the watcher has to survive in the background
    fun openSettings(context: Context, kind: Kind) {
        val pkg = "package:${context.packageName}".toUri()
        val (intent, fallback) = when (kind) {
            Kind.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg) to
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
            Kind.FILES -> Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg) to
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            Kind.BATTERY -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg) to
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            Kind.MIC, Kind.NOTIFICATIONS -> appDetails(context) to appDetails(context)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(fallback)
        }
    }

    fun appDetails(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
}
