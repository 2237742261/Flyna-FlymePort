package io.github.mangi.flyna.ui.screen.home

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.flyna.R
import io.github.mangi.flyna.apps.SelectableEntry
import io.github.mangi.flyna.config.OutsideTapCloseMode
import io.github.mangi.flyna.framework.FrameworkConnectionState
import io.github.mangi.flyna.ui.component.AdaptiveTopAppBar
import io.github.mangi.flyna.ui.component.LocalTopBarStartInset
import io.github.mangi.flyna.ui.component.TopBarBackdropProvider
import io.github.mangi.flyna.ui.component.captureBackdrop
import io.github.mangi.flyna.ui.component.horizontalCutoutPadding
import io.github.mangi.flyna.ui.component.overScrollVertical
import io.github.mangi.flyna.ui.component.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

internal val LocalHomeCardHorizontalPadding = staticCompositionLocalOf { PaddingValues(horizontal = 12.dp) }

@Composable
internal fun HomeScreen(
    state: FrameworkConnectionState,
    apps: List<SelectableEntry>,
    sidebarEntries: List<SelectableEntry>,
    bottomPadding: Dp = 0.dp,
    onToggleModule: (Boolean) -> Unit,
    onRequestScopes: () -> Unit,
    onCornerSidesChange: (Boolean, Boolean) -> Unit,
    onOutsideTapCloseModeChange: (OutsideTapCloseMode) -> Unit,
    onOpenPinnedApps: () -> Unit,
    onOpenGestureSettings: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        popupHost = {},
        topBar = {
            TopBarBackdropProvider(backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.app_name),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { innerPadding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isTablet = (maxWidth - LocalTopBarStartInset.current()) >= 960.dp
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .captureBackdrop(backdrop)
                    .horizontalCutoutPadding()
                    .scrollEndHaptic()
                    .overScrollVertical(scrollBehavior)
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding(),
                    bottom = bottomPadding,
                ),
                overscrollEffect = null,
            ) {
                if (isTablet) {
                    item(key = "tablet_dashboard") {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CompositionLocalProvider(
                                LocalHomeCardHorizontalPadding provides PaddingValues(start = 12.dp, end = 6.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    StatusSectionContent(
                                        state = state,
                                        onToggleModule = onToggleModule,
                                        onRequestScopes = onRequestScopes,
                                        onCornerSidesChange = onCornerSidesChange,
                                        onOutsideTapCloseModeChange = onOutsideTapCloseModeChange,
                                    )
                                }
                            }
                            CompositionLocalProvider(
                                LocalHomeCardHorizontalPadding provides PaddingValues(start = 6.dp, end = 12.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    OverviewCardsContent(
                                        state = state,
                                        apps = apps,
                                        sidebarEntries = sidebarEntries,
                                        onOpenPinnedApps = onOpenPinnedApps,
                                        onOpenGestureSettings = onOpenGestureSettings,
                                    )
                                }
                            }
                        }
                    }
                    scopeStatusItems(
                        state = state,
                        onRequestScopes = onRequestScopes,
                    )
                } else {
                    statusSection(
                        state = state,
                        onToggleModule = onToggleModule,
                        onRequestScopes = onRequestScopes,
                        onCornerSidesChange = onCornerSidesChange,
                        onOutsideTapCloseModeChange = onOutsideTapCloseModeChange,
                    )
                    overviewSection(
                        state = state,
                        apps = apps,
                        sidebarEntries = sidebarEntries,
                        onOpenPinnedApps = onOpenPinnedApps,
                        onOpenGestureSettings = onOpenGestureSettings,
                        onRequestScopes = onRequestScopes,
                    )
                }
                item(key = "home_bottom_spacer") {
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}
