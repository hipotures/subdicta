package io.github.hipotures.subdicta.capture

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.util.Log
import io.github.hipotures.subdicta.Perms
import io.github.hipotures.subdicta.SubdictaApp.Companion.TAG
import io.github.hipotures.subdicta.subdicta

/**
 * The accessibility shortcuts that trigger a capture, as chosen in Subdicta:
 * the button in the navigation bar and Samsung's side key + volume up.
 *
 * Android drops them when the app is updated, so they are written again
 * whenever the service connects. Writing them needs WRITE_SECURE_SETTINGS,
 * which only adb can grant (`pm grant <pkg> android.permission.WRITE_SECURE_SETTINGS`);
 * without it the switches only open the system settings.
 */
object Shortcuts {
    /** Navigation-bar accessibility button. */
    private const val BUTTON = "accessibility_button_targets"

    /** Samsung: side key + volume up ("direct access"). */
    private const val KEYS = "accessibility_direct_access_target_service"

    fun canWrite(context: Context) = Perms.runtime(context, Manifest.permission.WRITE_SECURE_SETTINGS)

    fun button(context: Context) = has(context, BUTTON)
    fun keys(context: Context) = has(context, KEYS)

    /** Makes the system match the switches in Subdicta. */
    fun apply(context: Context) {
        if (!canWrite(context)) return
        val prefs = context.subdicta.prefs
        set(context, BUTTON, prefs.shortcutButton)
        set(context, KEYS, prefs.shortcutKeys)
    }

    /** The Quick Settings tiles, in order. */
    private const val TILES = "sysui_qs_tiles"

    private fun tileSpec(context: Context) = "custom(${ComponentName(context, CaptureTileService::class.java).flattenToShortString()})"

    private fun tiles(context: Context): List<String> =
        Settings.Secure.getString(context.contentResolver, TILES).orEmpty().split(',').filter(String::isNotBlank)

    /** Is the Screenshot tile in Quick Settings? */
    fun tile(context: Context): Boolean {
        val full = "custom(${ComponentName(context, CaptureTileService::class.java).flattenToString()})"
        return tiles(context).any { it == tileSpec(context) || it == full }
    }

    /** Adds the tile at the end of the panel, or removes it. */
    fun setTile(context: Context, on: Boolean) {
        if (!canWrite(context) || tile(context) == on) return
        val full = "custom(${ComponentName(context, CaptureTileService::class.java).flattenToString()})"
        val others = tiles(context).filterNot { it == tileSpec(context) || it == full }
        val wanted = if (on) others + tileSpec(context) else others
        runCatching { Settings.Secure.putString(context.contentResolver, TILES, wanted.joinToString(",")) }
            .onSuccess { Log.i(TAG, "tile ${if (on) "added" else "removed"}") }
            .onFailure { Log.w(TAG, "cannot write $TILES", it) }
    }

    private fun me(context: Context) = ComponentName(context, CaptureService::class.java).flattenToString()

    private fun list(context: Context, key: String): List<String> =
        Settings.Secure.getString(context.contentResolver, key).orEmpty().split(':').filter(String::isNotBlank)

    private fun has(context: Context, key: String) = list(context, key).any { it.equals(me(context), ignoreCase = true) }

    private fun set(context: Context, key: String, on: Boolean) {
        val others = list(context, key).filterNot { it.equals(me(context), ignoreCase = true) }
        val wanted = if (on) others + me(context) else others
        if (wanted == list(context, key)) return
        runCatching { Settings.Secure.putString(context.contentResolver, key, wanted.joinToString(":")) }
            .onSuccess { Log.i(TAG, "shortcut $key ${if (on) "on" else "off"}") }
            .onFailure { Log.w(TAG, "cannot write $key", it) }
    }
}
