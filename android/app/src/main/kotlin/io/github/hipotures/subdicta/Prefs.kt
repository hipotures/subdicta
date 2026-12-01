package io.github.hipotures.subdicta

import android.content.Context
import androidx.core.content.edit

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("subdicta", Context.MODE_PRIVATE)

    /** The user's switch: the watcher should run (also after reboot / reinstall). */
    var listening: Boolean
        get() = sp.getBoolean(KEY_LISTENING, false)
        set(value) = sp.edit { putBoolean(KEY_LISTENING, value) }

    /** Paths of the last detected screenshots, newest first. */
    val recent: List<String>
        get() = sp.getString(KEY_RECENT, "").orEmpty().lines().filter { it.isNotBlank() }

    @Synchronized
    fun addRecent(path: String) {
        val list = (listOf(path) + recent.filter { it != path }).take(RECENT_MAX)
        sp.edit { putString(KEY_RECENT, list.joinToString("\n")) }
    }

    private companion object {
        const val KEY_LISTENING = "listening"
        const val KEY_RECENT = "recent"
        const val RECENT_MAX = 5
    }
}
