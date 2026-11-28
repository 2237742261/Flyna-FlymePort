package io.github.mangi.flyna.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.mangi.flyna.ui.theme.SupportedPaletteStyles
import io.github.mangi.flyna.ui.theme.ThemeAccentColor
import io.github.mangi.flyna.ui.theme.ThemeColorMode
import io.github.mangi.flyna.ui.theme.ThemeConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

/** 模块 App 本地外观与界面偏好；独立于 Hook 进程读取的 RemotePreferences。 */
internal class AppearancePreferences(context: Context) {
    private val preferences: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val mutableThemeConfig = MutableStateFlow(readThemeConfig())
    val themeConfig: StateFlow<ThemeConfig> = mutableThemeConfig.asStateFlow()

    private val mutableNavRailExpanded = MutableStateFlow(
        preferences.getBoolean(KEY_NAV_RAIL_EXPANDED, false),
    )
    val navRailExpanded: StateFlow<Boolean> = mutableNavRailExpanded.asStateFlow()

    fun updateThemeConfig(next: ThemeConfig) {
        if (next == mutableThemeConfig.value) return
        mutableThemeConfig.value = next
        preferences.edit {
            putString(KEY_COLOR_MODE, next.colorMode.storageValue)
            putBoolean(KEY_USE_MONET, next.useMonet)
            putString(KEY_PALETTE_STYLE, next.paletteStyle.name)
            putString(KEY_ACCENT_COLOR, next.accentColor.storageValue)
            putBoolean(KEY_PURE_BLACK, next.pureBlack)
            putBoolean(KEY_BLUR_ENABLED, next.blurEnabled)
        }
    }

    fun setNavRailExpanded(expanded: Boolean) {
        if (expanded == mutableNavRailExpanded.value) return
        mutableNavRailExpanded.value = expanded
        preferences.edit { putBoolean(KEY_NAV_RAIL_EXPANDED, expanded) }
    }

    private fun readThemeConfig(): ThemeConfig {
        val styleName = preferences.getString(KEY_PALETTE_STYLE, ThemePaletteStyle.TonalSpot.name)
        val paletteStyle = SupportedPaletteStyles.firstOrNull { it.name == styleName }
            ?: ThemePaletteStyle.TonalSpot
        return ThemeConfig(
            colorMode = ThemeColorMode.fromStorage(preferences.getString(KEY_COLOR_MODE, null)),
            useMonet = preferences.getBoolean(KEY_USE_MONET, false),
            paletteStyle = paletteStyle,
            accentColor = ThemeAccentColor.fromStorage(preferences.getString(KEY_ACCENT_COLOR, null)),
            pureBlack = preferences.getBoolean(KEY_PURE_BLACK, false),
            blurEnabled = preferences.getBoolean(KEY_BLUR_ENABLED, true),
        )
    }

    private companion object {
        const val PREFS_NAME = "flyna_appearance"
        const val KEY_COLOR_MODE = "color_mode"
        const val KEY_USE_MONET = "use_monet"
        const val KEY_PALETTE_STYLE = "palette_style"
        const val KEY_ACCENT_COLOR = "accent_color"
        const val KEY_PURE_BLACK = "pure_black"
        const val KEY_BLUR_ENABLED = "blur_enabled"
        const val KEY_NAV_RAIL_EXPANDED = "nav_rail_expanded"
    }
}
