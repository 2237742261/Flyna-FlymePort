package io.github.mangi.flyna.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class ModuleRunState {
    Running,
    Warning,
    Stopped,
}

@Immutable
internal data class ActionPalette(
    val container: Color,
    val content: Color,
)

/** 集中管理模块运行态、作用域徽章与语义按钮配色，禁止在屏幕中散落硬编码色值。 */
internal object StatusColors {
    val neutral: Color
        @Composable @ReadOnlyComposable
        get() = if (LocalAppDarkMode.current) Gray400Dark else Gray500Light

    val danger: Color
        @Composable @ReadOnlyComposable
        get() = if (LocalAppDarkMode.current) Red300Dark else Red600Light

    val warning: Color
        @Composable @ReadOnlyComposable
        get() = if (LocalAppDarkMode.current) Amber300Dark else Amber700Light

    val healthy: Color
        @Composable @ReadOnlyComposable
        get() = if (LocalAppDarkMode.current) Green300Dark else Green600Light

    @Composable
    @ReadOnlyComposable
    fun runState(state: ModuleRunState): Color = when (state) {
        ModuleRunState.Running ->
            if (LocalAppMonetEnabled.current) MiuixTheme.colorScheme.primary else healthy
        ModuleRunState.Warning -> warning
        ModuleRunState.Stopped -> danger
    }

    @Composable
    @ReadOnlyComposable
    fun runStateContainer(state: ModuleRunState): Color {
        val isDark = LocalAppDarkMode.current
        return when (state) {
            ModuleRunState.Running ->
                if (LocalAppMonetEnabled.current) {
                    MiuixTheme.colorScheme.secondaryContainer
                } else if (isDark) {
                    Color(0xFF1A3825)
                } else {
                    Color(0xFFDFFAE4)
                }
            ModuleRunState.Warning -> if (isDark) Color(0xFF3A3420) else Color(0xFFFFF8E1)
            ModuleRunState.Stopped -> if (isDark) Color(0xFF3A2020) else Color(0xFFFDE8E8)
        }
    }

    @Composable
    @ReadOnlyComposable
    fun stopButtonPalette(): ActionPalette {
        val isDark = LocalAppDarkMode.current
        return ActionPalette(
            container = if (isDark) Color(0xFF3A1B1B) else Color(0xFFFDE8E8),
            content = if (isDark) Color(0xFFEF5350) else Color(0xFFE53935),
        )
    }

    @Composable
    @ReadOnlyComposable
    fun warningContainer(): Color =
        if (LocalAppDarkMode.current) Color(0xFF3A3420) else Color(0xFFFFF8E1)

    private val Green300Dark = Color(0xFF81C784)
    private val Green600Light = Color(0xFF4CAF50)
    private val Amber300Dark = Color(0xFFF9A825)
    private val Amber700Light = Color(0xFFFFB300)
    private val Red300Dark = Color(0xFFEF9A9A)
    private val Red600Light = Color(0xFFE53935)
    private val Gray400Dark = Color(0xFFBDBDBD)
    private val Gray500Light = Color(0xFF9E9E9E)
}
