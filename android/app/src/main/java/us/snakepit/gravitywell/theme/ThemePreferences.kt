package us.snakepit.gravitywell.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Non-secret local UI preference backing Gravity Well's selected visual theme preset
 * (`obsidian`, `gravity-well`, `antigravity-dark`, `antigravity-light`).
 * Zero credentials or tokens are ever stored here.
 */
class ThemePreferences private constructor(
    private val prefs: SharedPreferences?,
    initialDefault: AppTheme = AppTheme.OBSIDIAN,
) {
    private val _appTheme = MutableStateFlow(
        prefs?.getString(KEY_APP_THEME, null)
            ?.let { AppTheme.fromStorageValue(it) }
            ?: initialDefault,
    )
    val appTheme: StateFlow<AppTheme> = _appTheme.asStateFlow()

    val currentTheme: AppTheme
        get() = _appTheme.value

    fun setTheme(theme: AppTheme) {
        prefs?.edit { putString(KEY_APP_THEME, theme.storageValue) }
        _appTheme.value = theme
    }

    fun reload() {
        val raw = prefs?.getString(KEY_APP_THEME, null) ?: return
        _appTheme.value = AppTheme.fromStorageValue(raw)
    }

    companion object {
        private const val PREFS_NAME = "gravity_well_ui_prefs"
        private const val KEY_APP_THEME = "app_theme"

        @Volatile
        private var instance: ThemePreferences? = null

        fun get(context: Context): ThemePreferences {
            val existing = instance
            if (existing != null) return existing
            return synchronized(this) {
                instance ?: run {
                    val sp = context.applicationContext.getSharedPreferences(
                        PREFS_NAME,
                        Context.MODE_PRIVATE,
                    )
                    ThemePreferences(sp).also { instance = it }
                }
            }
        }

        fun inMemory(initialTheme: AppTheme = AppTheme.OBSIDIAN): ThemePreferences =
            ThemePreferences(prefs = null, initialDefault = initialTheme)
    }
}
