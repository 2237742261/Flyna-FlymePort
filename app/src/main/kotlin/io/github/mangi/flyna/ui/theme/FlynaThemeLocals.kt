package io.github.mangi.flyna.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize

internal val LocalAppDarkMode = staticCompositionLocalOf { false }
internal val LocalAppMonetEnabled = staticCompositionLocalOf { false }
internal val LocalContainerSize = staticCompositionLocalOf<IntSize?> { null }
internal val LocalPlatformDensity = staticCompositionLocalOf<Density?> { null }
