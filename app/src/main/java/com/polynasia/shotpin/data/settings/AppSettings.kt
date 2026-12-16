package com.polynasia.shotpin.data.settings

import android.content.Context
import androidx.core.content.edit
import com.polynasia.shotpin.ui.theme.AccentPalette
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Small app settings in SharedPreferences. Read synchronously at start so the first frame
 * already has the right colors; included in Auto Backup (see res/xml backup rules).
 */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    private val _accentKey = MutableStateFlow(prefs.getString(KEY_ACCENT, null) ?: AccentPalette.DEFAULT_KEY)

    /** Raw stored key; resolving (and falling back for unknown keys) is AccentPalette's job. */
    val accentKey: StateFlow<String> = _accentKey.asStateFlow()

    fun setAccentKey(key: String) {
        prefs.edit { putString(KEY_ACCENT, key) }
        _accentKey.value = key
    }

    companion object {
        /** Must match the file name in the backup rules. */
        const val FILE_NAME = "settings"
        const val KEY_ACCENT = "ui.accent"
    }
}
