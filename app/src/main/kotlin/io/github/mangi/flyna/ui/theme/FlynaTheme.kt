package io.github.mangi.flyna.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import io.github.mangi.flyna.ui.component.LocalBlurEnabled
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemeController

@Composable
internal fun FlynaTheme(
    themeConfig: ThemeConfig = ThemeConfig(),
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = themeConfig.resolveIsDark(systemDark)
    val colorSchemeMode = when {
        !themeConfig.useMonet && themeConfig.colorMode == ThemeColorMode.Light -> ColorSchemeMode.Light
        !themeConfig.useMonet && themeConfig.colorMode == ThemeColorMode.Dark -> ColorSchemeMode.Dark
        !themeConfig.useMonet -> ColorSchemeMode.System
        themeConfig.colorMode == ThemeColorMode.Light -> ColorSchemeMode.MonetLight
        themeConfig.colorMode == ThemeColorMode.Dark -> ColorSchemeMode.MonetDark
        else -> ColorSchemeMode.MonetSystem
    }
    val controller = remember(
        colorSchemeMode,
        themeConfig.accentColor,
        themeConfig.paletteStyle,
        isDark,
    ) {
        ThemeController(
            colorSchemeMode = colorSchemeMode,
            keyColor = themeConfig.accentColor.seedColor,
            colorSpec = ThemeColorSpec.Spec2025,
            paletteStyle = themeConfig.paletteStyle,
            isDark = isDark,
        )
    }
    val rawColors = controller.currentColors()
    val themedColors = remember(rawColors, isDark, themeConfig.useMonet, themeConfig.pureBlack) {
        if (themeConfig.useMonet && themeConfig.pureBlack && isDark) {
            rawColors.copy(
                background = Color.Black,
                surface = Color.Black,
            )
        } else {
            rawColors
        }
    }

    MiuixTheme(colors = themedColors) {
        val currentDensity = LocalDensity.current
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val containerSize = IntSize(constraints.maxWidth, constraints.maxHeight)
            CompositionLocalProvider(
                LocalAppDarkMode provides isDark,
                LocalAppMonetEnabled provides themeConfig.useMonet,
                LocalBlurEnabled provides themeConfig.blurEnabled,
                LocalContainerSize provides containerSize,
                LocalPlatformDensity provides currentDensity,
                LocalContentColor provides MiuixTheme.colorScheme.onBackground,
            ) {
                content()
            }
        }
    }
}
