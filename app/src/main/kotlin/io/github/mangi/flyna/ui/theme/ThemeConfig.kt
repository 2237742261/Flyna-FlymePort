package io.github.mangi.flyna.ui.theme

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import io.github.mangi.flyna.R
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

@Immutable
internal data class ThemeConfig(
    val colorMode: ThemeColorMode = ThemeColorMode.System,
    val useMonet: Boolean = false,
    val paletteStyle: ThemePaletteStyle = ThemePaletteStyle.TonalSpot,
    val accentColor: ThemeAccentColor = ThemeAccentColor.Default,
    val pureBlack: Boolean = false,
    val blurEnabled: Boolean = true,
) {
    /** 深浅色判定的唯一事实源。 */
    fun resolveIsDark(systemDark: Boolean): Boolean = when (colorMode) {
        ThemeColorMode.Light -> false
        ThemeColorMode.Dark -> true
        ThemeColorMode.System -> systemDark
    }
}

internal enum class ThemeColorMode(val storageValue: String) {
    System("system"),
    Light("light"),
    Dark("dark"),
    ;

    companion object {
        fun fromStorage(value: String?): ThemeColorMode =
            entries.firstOrNull { it.storageValue == value } ?: System
    }
}

internal enum class ThemeAccentColor(
    val storageValue: String,
    val seedColor: Color?,
    @param:StringRes val labelRes: Int,
) {
    Default("default", null, R.string.theme_accent_system),
    Blue("blue", Color(0xFF3482FF), R.string.theme_accent_blue),
    Purple("purple", Color(0xFF6750A4), R.string.theme_accent_purple),
    Pink("pink", Color(0xFFB0006D), R.string.theme_accent_pink),
    Red("red", Color(0xFFBA1A1A), R.string.theme_accent_red),
    Orange("orange", Color(0xFFB65D00), R.string.theme_accent_orange),
    Green("green", Color(0xFF006D3B), R.string.theme_accent_green),
    Teal("teal", Color(0xFF006A6A), R.string.theme_accent_teal),
    ;

    companion object {
        fun fromStorage(value: String?): ThemeAccentColor =
            entries.firstOrNull { it.storageValue == value } ?: Default
    }
}

internal val SupportedPaletteStyles: List<ThemePaletteStyle> = listOf(
    ThemePaletteStyle.TonalSpot,
    ThemePaletteStyle.Neutral,
    ThemePaletteStyle.Vibrant,
    ThemePaletteStyle.Expressive,
    ThemePaletteStyle.Monochrome,
)

@StringRes
internal fun ThemePaletteStyle.labelRes(): Int = when (this) {
    ThemePaletteStyle.TonalSpot -> R.string.theme_palette_tonal_spot
    ThemePaletteStyle.Neutral -> R.string.theme_palette_neutral
    ThemePaletteStyle.Vibrant -> R.string.theme_palette_vibrant
    ThemePaletteStyle.Expressive -> R.string.theme_palette_expressive
    ThemePaletteStyle.Monochrome -> R.string.theme_palette_monochrome
    else -> R.string.theme_palette_tonal_spot
}
