package io.github.hipotures.subdicta

import android.content.Context
import androidx.core.content.edit

/** How a capture is encoded. */
enum class CaptureFormat(val label: String, val ext: String, val mime: String, val tag: String) {
    WEBP("WebP lossless", "webp", "image/webp", "webp-lossless"),
    PNG("PNG", "png", "image/png", "png"),
    JPEG("JPEG", "jpg", "image/jpeg", "jpeg"),
}

/** What of the screen a capture keeps. */
enum class CropMode(val label: String, val tag: String) {
    NONE("Full screen", "none"),
    SYSTEM_BARS("No status/nav bars", "system-bars"),
    APP_WINDOW("App window only", "app-window"),
}

/** Buttons the bar under the dictation field can show. */
enum class BarAction(val label: String) {
    CROP("Crop"),
    LANGUAGE("Language"),
    SHARE("Share"),
    EDIT("Edit"),
    COPY_TEXT("Copy text"),
    LONG("Long screenshot"),
    DISCARD("Discard"),
}

enum class ThemeChoice(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark"), COFFEE("Coffee") }

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("subdicta", Context.MODE_PRIVATE)

    private inline fun <reified E : Enum<E>> enumPref(key: String, default: E): E =
        runCatching { enumValueOf<E>(sp.getString(key, null) ?: default.name) }.getOrDefault(default)

    var format: CaptureFormat
        get() = enumPref(KEY_FORMAT, CaptureFormat.WEBP)
        set(v) = sp.edit { putString(KEY_FORMAT, v.name) }

    /** JPEG quality, 1–100. */
    var jpegQuality: Int
        get() = sp.getInt(KEY_QUALITY, 92)
        set(v) = sp.edit { putInt(KEY_QUALITY, v.coerceIn(1, 100)) }

    var crop: CropMode
        get() = enumPref(KEY_CROP, CropMode.SYSTEM_BARS)
        set(v) = sp.edit { putString(KEY_CROP, v.name) }

    var ocr: Boolean
        get() = sp.getBoolean(KEY_OCR, true)
        set(v) = sp.edit { putBoolean(KEY_OCR, v) }

    var location: Boolean
        get() = sp.getBoolean(KEY_LOCATION, true)
        set(v) = sp.edit { putBoolean(KEY_LOCATION, v) }

    /** Put each saved screenshot on the clipboard, ready to paste. */
    var clipboard: Boolean
        get() = sp.getBoolean(KEY_CLIPBOARD, true)
        set(v) = sp.edit { putBoolean(KEY_CLIPBOARD, v) }

    /** Speech recognition on the phone (offline, punctuation) instead of Google's online service. */
    var onDeviceSpeech: Boolean
        get() = sp.getBoolean(KEY_ON_DEVICE_SPEECH, false)
        set(v) = sp.edit { putBoolean(KEY_ON_DEVICE_SPEECH, v) }

    /** Capture from the accessibility button in the navigation bar. */
    var shortcutButton: Boolean
        get() = sp.getBoolean(KEY_SHORTCUT_BUTTON, true)
        set(v) = sp.edit { putBoolean(KEY_SHORTCUT_BUTTON, v) }

    /** Capture from Samsung's side key + volume up. */
    var shortcutKeys: Boolean
        get() = sp.getBoolean(KEY_SHORTCUT_KEYS, true)
        set(v) = sp.edit { putBoolean(KEY_SHORTCUT_KEYS, v) }

    /**
     * Is the Screenshot tile in Quick Settings? Apps may not read the tile
     * list, so the tile reports it itself (added / removed / panel opened).
     */
    var tileAdded: Boolean
        get() = sp.getBoolean(KEY_TILE_ADDED, false)
        set(v) = sp.edit { putBoolean(KEY_TILE_ADDED, v) }

    /** Dictation languages (BCP 47), the first is the default. */
    var languages: List<String>
        get() = sp.getString(KEY_LANGUAGES, "pl-PL, en-US").orEmpty()
            .split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("pl-PL") }
        set(v) = sp.edit { putString(KEY_LANGUAGES, v.joinToString(", ")) }

    /** Buttons added in an update are shown until the user changes the choice. */
    var barActions: Set<BarAction>
        get() {
            val saved = sp.getStringSet(KEY_BAR, null) ?: return DEFAULT_BAR
            val known = sp.getStringSet(KEY_BAR_KNOWN, null) ?: OLD_BAR
            return BarAction.entries.filter { it.name in saved || (it.name !in known && it in DEFAULT_BAR) }.toSet()
        }
        set(v) = sp.edit {
            putStringSet(KEY_BAR, v.map { it.name }.toSet())
            putStringSet(KEY_BAR_KNOWN, BarAction.entries.map { it.name }.toSet())
        }

    var theme: ThemeChoice
        get() = enumPref(KEY_THEME, ThemeChoice.SYSTEM)
        set(v) = sp.edit { putString(KEY_THEME, v.name) }

    /** Legacy mode: watch the system's own screenshots and offer a patch. */
    var listening: Boolean
        get() = sp.getBoolean(KEY_LISTENING, false)
        set(value) = sp.edit { putBoolean(KEY_LISTENING, value) }

    /** Paths of the last screenshots, newest first. */
    val recent: List<String>
        get() = sp.getString(KEY_RECENT, "").orEmpty().lines().filter { it.isNotBlank() }

    @Synchronized
    fun addRecent(path: String) {
        val list = (listOf(path) + recent.filter { it != path }).take(RECENT_MAX)
        sp.edit { putString(KEY_RECENT, list.joinToString("\n")) }
    }

    /** The description saved for a screenshot (the patch file goes away once B-Ring takes it). */
    fun description(path: String): String? = sp.getString(KEY_DESC + path, null)

    @Synchronized
    fun setDescription(path: String, text: String) {
        val keep = recent.map { KEY_DESC + it }.toSet() + (KEY_DESC + path)
        sp.edit {
            // Only descriptions of listed screenshots are kept.
            sp.all.keys.filter { it.startsWith(KEY_DESC) && it !in keep }.forEach { remove(it) }
            putString(KEY_DESC + path, text)
        }
    }

    private companion object {
        const val KEY_DESC = "desc:"
        const val KEY_FORMAT = "format"
        const val KEY_QUALITY = "jpeg_quality"
        const val KEY_CROP = "crop"
        const val KEY_OCR = "ocr"
        const val KEY_LOCATION = "location"
        const val KEY_CLIPBOARD = "clipboard"
        const val KEY_ON_DEVICE_SPEECH = "on_device_speech"
        const val KEY_SHORTCUT_BUTTON = "shortcut_button"
        const val KEY_SHORTCUT_KEYS = "shortcut_keys"
        const val KEY_TILE_ADDED = "tile_added"
        const val KEY_LANGUAGES = "languages"
        const val KEY_BAR = "bar_actions"
        const val KEY_BAR_KNOWN = "bar_actions_known"
        private val DEFAULT_BAR = setOf(BarAction.CROP, BarAction.LANGUAGE, BarAction.SHARE, BarAction.LONG, BarAction.DISCARD)
        /** The buttons there were before the list of known ones was kept. */
        private val OLD_BAR = setOf("CROP", "LANGUAGE", "SHARE", "EDIT", "COPY_TEXT", "DISCARD")
        const val KEY_THEME = "theme"
        const val KEY_LISTENING = "listening"
        const val KEY_RECENT = "recent"
        const val RECENT_MAX = 5
    }
}
