package org.opira.mobile.theme

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.opira.mobile.platform.PreferenceStorage

/**
 * Supported display appearance modes for the mobile application.
 */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK;

    companion object {
        fun fromString(value: String?): ThemeMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: SYSTEM
    }
}

private const val KEY_THEME_MODE = "opira_theme_mode"

/**
 * Service managing reactive application theme mode with persistent key-value storage.
 */
class ThemeManager(
    private val preferenceStorage: PreferenceStorage,
) {
    private val _themeMode: MutableStateFlow<ThemeMode>
    val themeMode: StateFlow<ThemeMode>

    init {
        val saved = preferenceStorage.getString(KEY_THEME_MODE)
        val initial = ThemeMode.fromString(saved)
        _themeMode = MutableStateFlow(initial)
        themeMode = _themeMode.asStateFlow()
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        preferenceStorage.setString(KEY_THEME_MODE, mode.name)
    }

    fun toggleDarkMode(currentIsDark: Boolean) {
        val nextMode = if (currentIsDark) ThemeMode.LIGHT else ThemeMode.DARK
        setThemeMode(nextMode)
    }
}
