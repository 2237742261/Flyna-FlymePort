package io.github.mangi.flyna.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.mangi.flyna.apps.SelectableEntry
import io.github.mangi.flyna.apps.SidebarCatalogState
import io.github.mangi.flyna.config.OutsideTapCloseMode
import io.github.mangi.flyna.config.PinnedTarget
import io.github.mangi.flyna.framework.FrameworkConnectionState
import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Serializable
internal sealed interface AppRoute : NavKey {
    @Serializable
    data object Settings : AppRoute

    @Serializable
    data object PinnedApps : AppRoute
}

@Composable
internal fun FlynaNavHost(
    state: FrameworkConnectionState,
    apps: List<SelectableEntry>,
    sidebarCatalog: SidebarCatalogState,
    onRefreshCatalog: () -> Unit,
    onCancelCatalog: () -> Unit,
    onModuleEnabledChange: (Boolean) -> Unit,
    onCornerSidesChange: (Boolean, Boolean) -> Unit,
    onCornerArcLengthChange: (Int) -> Unit,
    onCornerArcWidthChange: (Int) -> Unit,
    onOutsideTapCloseModeChange: (OutsideTapCloseMode) -> Unit,
    onHandleSwipeUpToMiniEnabledChange: (Boolean) -> Unit,
    onPauseInLandscapeChange: (Boolean) -> Unit,
    onPauseInGameModeChange: (Boolean) -> Unit,
    onRequestScopes: () -> Unit,
    onPinnedTargetsChange: (List<PinnedTarget>) -> Unit,
) {
    val backStack = rememberNavBackStack<AppRoute>(AppRoute.Settings)
    val popBackStack = remember(backStack) {
        {
            if (backStack.size > 1) {
                backStack.removeLastOrNull()
            }
            Unit
        }
    }
    val navigateToPinnedApps = remember(backStack) {
        {
            if (backStack.lastOrNull() != AppRoute.PinnedApps) {
                backStack.add(AppRoute.PinnedApps)
            }
        }
    }
    val isInMultiWindow = LocalActivity.current?.isInMultiWindowMode == true
    val systemCornerRadius = if (isInMultiWindow) 0.dp else rememberNavSystemCornerRadius()
    val surfaceColor = MiuixTheme.colorScheme.surface
    val effects = remember(systemCornerRadius, surfaceColor) {
        NavDisplayEffects(
            cornerClipRadius = systemCornerRadius,
            backdropColor = surfaceColor,
        )
    }

    // 根 Scaffold 承担全屏弹层宿主，保证页面级 pageBackdrop 不包含浮层自身而触发自采样。
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
    ) {
        NavDisplay(
            backStack = backStack,
            modifier = Modifier.fillMaxSize(),
            onBack = popBackStack,
            effects = effects,
        ) {
            entry<AppRoute.Settings> {
                ControlScreen(
                    state = state,
                    onModuleEnabledChange = onModuleEnabledChange,
                    onCornerSidesChange = onCornerSidesChange,
                    onCornerArcLengthChange = onCornerArcLengthChange,
                    onCornerArcWidthChange = onCornerArcWidthChange,
                    onOutsideTapCloseModeChange = onOutsideTapCloseModeChange,
                    onHandleSwipeUpToMiniEnabledChange =
                        onHandleSwipeUpToMiniEnabledChange,
                    onPauseInLandscapeChange = onPauseInLandscapeChange,
                    onPauseInGameModeChange = onPauseInGameModeChange,
                    onRequestScopes = onRequestScopes,
                    onNavigateToPinnedApps = navigateToPinnedApps,
                )
            }
            entry<AppRoute.PinnedApps> {
                PinnedAppsScreen(
                    state = state,
                    apps = apps,
                    sidebarCatalog = sidebarCatalog,
                    onRefreshCatalog = onRefreshCatalog,
                    onCancelCatalog = onCancelCatalog,
                    onBack = popBackStack,
                    onPinnedTargetsChange = onPinnedTargetsChange,
                )
            }
        }
    }
}
