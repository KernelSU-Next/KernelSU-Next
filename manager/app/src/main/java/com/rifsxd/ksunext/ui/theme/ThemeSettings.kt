package com.rifsxd.ksunext.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.materialkolor.PaletteStyle

enum class ThemeMode { SYSTEM, LIGHT, DARK }

object ThemeSettings {
    private const val KEY_MODE = "theme_mode"
    private const val KEY_SEED_COLOR = "theme_seed_color"
    private const val KEY_PALETTE_STYLE = "theme_palette_style"
    private const val KEY_UI_SCALE = "theme_ui_scale"

    const val MIN_UI_SCALE = 0.8f
    const val MAX_UI_SCALE = 1.2f
    const val DEFAULT_UI_SCALE = 1f

    var mode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    var uiScale by mutableStateOf(DEFAULT_UI_SCALE)
        private set

    // null follows the wallpaper (Android 12+) or the built-in colors
    var seedColor by mutableStateOf<Int?>(null)
        private set

    var paletteStyle by mutableStateOf(PaletteStyle.TonalSpot)
        private set

    fun load(context: Context) {
        val prefs = prefs(context)
        mode = ThemeMode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) }
            ?: ThemeMode.SYSTEM
        uiScale = prefs.getFloat(KEY_UI_SCALE, DEFAULT_UI_SCALE)
            .coerceIn(MIN_UI_SCALE, MAX_UI_SCALE)
        seedColor = if (prefs.contains(KEY_SEED_COLOR)) prefs.getInt(KEY_SEED_COLOR, 0) else null
        paletteStyle = PaletteStyle.entries.firstOrNull { it.name == prefs.getString(KEY_PALETTE_STYLE, null) }
            ?: PaletteStyle.TonalSpot
    }

    fun updateUiScale(context: Context, value: Float) {
        uiScale = value.coerceIn(MIN_UI_SCALE, MAX_UI_SCALE)
        prefs(context).edit { putFloat(KEY_UI_SCALE, uiScale) }
    }

    fun updateMode(context: Context, value: ThemeMode) {
        mode = value
        prefs(context).edit { putString(KEY_MODE, value.name) }
        // Lets the splash screen and WebUI follow the choice too
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(UiModeManager::class.java).setApplicationNightMode(
                when (value) {
                    ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                    ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                    ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
                }
            )
        }
    }

    fun updateColors(context: Context, seed: Int?, style: PaletteStyle) {
        seedColor = seed
        paletteStyle = style
        prefs(context).edit {
            if (seed == null) remove(KEY_SEED_COLOR) else putInt(KEY_SEED_COLOR, seed)
            putString(KEY_PALETTE_STYLE, style.name)
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)
}

@Composable
fun isAppInDarkTheme(): Boolean = when (ThemeSettings.mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}
