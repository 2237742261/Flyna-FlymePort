package io.github.mangi.flyna.ui

import android.content.ActivityNotFoundException
import androidx.annotation.StringRes
import androidx.compose.animation.CapturedAnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.mangi.flyna.BuildConfig
import io.github.mangi.flyna.R
import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.config.OutsideTapCloseMode
import io.github.mangi.flyna.framework.FrameworkConnectionIssue
import io.github.mangi.flyna.framework.FrameworkConnectionState
import io.github.mangi.flyna.framework.FrameworkConnectionStatus
import io.github.mangi.flyna.platform.DisplayCornerGeometry
import io.github.mangi.flyna.ui.component.captureBackdrop
import io.github.mangi.flyna.ui.component.rememberSurfaceBackdrop
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.All
import top.yukonga.miuix.kmp.icon.glass.FlipRight
import top.yukonga.miuix.kmp.icon.glass.GameConsole
import top.yukonga.miuix.kmp.icon.glass.IcSmallWindow
import top.yukonga.miuix.kmp.icon.glass.Info
import top.yukonga.miuix.kmp.icon.glass.Layers
import top.yukonga.miuix.kmp.icon.glass.LengthConversion
import top.yukonga.miuix.kmp.icon.glass.Link
import top.yukonga.miuix.kmp.icon.glass.Power
import top.yukonga.miuix.kmp.icon.glass.RotateLeft
import top.yukonga.miuix.kmp.icon.glass.SettingsOutline
import top.yukonga.miuix.kmp.icon.glass.SmallWindowFold
import top.yukonga.miuix.kmp.icon.glass.ZoomRing
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun ControlScreen(
    state: FrameworkConnectionState,
    onModuleEnabledChange: (Boolean) -> Unit,
    onCornerSidesChange: (Boolean, Boolean) -> Unit,
    onCornerArcLengthChange: (Int) -> Unit,
    onCornerArcWidthChange: (Int) -> Unit,
    onOutsideTapCloseModeChange: (OutsideTapCloseMode) -> Unit,
    onHandleSwipeUpToMiniEnabledChange: (Boolean) -> Unit,
    onPauseInLandscapeChange: (Boolean) -> Unit,
    onPauseInGameModeChange: (Boolean) -> Unit,
    onRequestScopes: () -> Unit,
    onNavigateToPinnedApps: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val contentBackdrop = rememberSurfaceBackdrop()
    val pageBackdrop = rememberSurfaceBackdrop()
    var cornerSideDropdownExpanded by remember { mutableStateOf(false) }
    var outsideTapDropdownExpanded by remember { mutableStateOf(false) }
    var dropdownBackdropActive by remember { mutableStateOf(false) }
    val anyDropdownExpanded = cornerSideDropdownExpanded || outsideTapDropdownExpanded
    LaunchedEffect(anyDropdownExpanded) {
        if (anyDropdownExpanded) {
            dropdownBackdropActive = true
        } else if (dropdownBackdropActive) {
            delay(350.milliseconds)
            dropdownBackdropActive = false
        }
    }
    val pageBackdropActive = anyDropdownExpanded || dropdownBackdropActive
    val contentUnderTopBar by remember(listState, scrollBehavior) {
        computedStateOf {
            listState.canScrollBackward || scrollBehavior.state.overscrollOffset < -1f
        }
    }
    val onOverscrollOffsetChanged: (Float) -> Unit = remember(scrollBehavior) {
        { scrollBehavior.state.overscrollOffset = it }
    }
    val featuresEnabled = state.canChangeSettings && state.settings.enabled
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val cornerGeometry = remember(context, configuration) {
        DisplayCornerGeometry.read(
            context,
            ModulePreferences.DEFAULT_CORNER_ARC_LENGTH_DP,
            ModulePreferences.DEFAULT_CORNER_ARC_WIDTH_DP,
        )
    }
    val pixelsPerDp =
        cornerGeometry?.let { it.thickness / ModulePreferences.DEFAULT_CORNER_ARC_WIDTH_DP }
            ?: LocalDensity.current.density
    val arcLengthRange = remember(cornerGeometry, pixelsPerDp) {
        val maxDp = cornerGeometry?.maxArcLengthDp(pixelsPerDp) ?: ModulePreferences.MAX_CORNER_ARC_LENGTH_DP
        ModulePreferences.MIN_CORNER_ARC_LENGTH_DP..maxDp
    }
    val previewState = remember {
        CornerTriggerPreviewState(
            initialLengthDp = state.settings.cornerArcLengthDp.coerceIn(arcLengthRange),
            initialWidthDp = state.settings.cornerArcWidthDp,
        )
    }
    previewState.syncConfirmed(
        confirmedLengthDp = state.settings.cornerArcLengthDp.coerceIn(arcLengthRange),
        confirmedWidthDp = state.settings.cornerArcWidthDp,
    )
    LaunchedEffect(featuresEnabled) {
        if (!featuresEnabled) previewState.dismiss()
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val windowWidth = maxWidth
        val isWideScreen = windowWidth >= WideWindowMinWidth
        Scaffold(
            modifier =
                Modifier
                    .fillMaxSize()
                    .captureBackdrop(if (pageBackdropActive) pageBackdrop else null),
            popupHost = {},
            contentWindowInsets =
                WindowInsets.systemBars
                    .union(WindowInsets.displayCutout)
                    .union(WindowInsets.ime),
            topBar = {
                GlassTopAppBar(
                    title = stringResource(R.string.app_name),
                    isContentScrolled = contentUnderTopBar,
                    expandable = !isWideScreen,
                    progressiveBlur = contentBackdrop != null,
                    backdrop = contentBackdrop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current
            val safeStart = innerPadding.calculateStartPadding(layoutDirection)
            val safeEnd = innerPadding.calculateEndPadding(layoutDirection)
            val safeWidth = (windowWidth - safeStart - safeEnd).coerceAtLeast(0.dp)
            val centeredSide = maxOf(ScreenHorizontalMargin, (safeWidth - ScreenContentMaxWidth) / 2)
            Box(modifier = Modifier.fillMaxSize().captureBackdrop(contentBackdrop)) {
                LazyColumn(
                    state = listState,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .consumeWindowInsets(innerPadding)
                            .scrollEndHaptic()
                            .overScrollVertical(onOffsetChanged = onOverscrollOffsetChanged)
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding =
                        PaddingValues(
                            start = safeStart + centeredSide,
                            top = innerPadding.calculateTopPadding() + ScreenTopSpacing,
                            end = safeEnd + centeredSide,
                            bottom = innerPadding.calculateBottomPadding() + ScreenBottomSpacing,
                        ),
                    overscrollEffect = null,
                ) {
                    item(key = "runtime") {
                        RuntimeCard(
                            state = state,
                            onModuleEnabledChange = onModuleEnabledChange,
                            onRequestScopes = onRequestScopes,
                        )
                    }
                    item(key = "settings_title") {
                        SectionTitle(stringResource(R.string.section_gesture_title))
                    }
                    item(key = "settings") {
                        SettingsCard(
                            state = state,
                            featuresEnabled = featuresEnabled,
                            arcLengthRange = arcLengthRange,
                            pageBackdrop = pageBackdrop,
                            onCornerSideDropdownExpandedChange = { cornerSideDropdownExpanded = it },
                            onCornerSidesChange = onCornerSidesChange,
                            onCornerArcLengthChange = onCornerArcLengthChange,
                            onArcLengthPreviewUpdate = previewState::updateLengthPreview,
                            onArcLengthPreviewFinish = previewState::finishLengthPreview,
                            onCornerArcWidthChange = onCornerArcWidthChange,
                            onArcWidthPreviewUpdate = previewState::updateWidthPreview,
                            onArcWidthPreviewFinish = previewState::finishWidthPreview,
                            onNavigateToPinnedApps = onNavigateToPinnedApps,
                        )
                    }
                    item(key = "window_interaction_title") {
                        SectionTitle(stringResource(R.string.section_window_title))
                    }
                    item(key = "window_interaction") {
                        WindowInteractionCard(
                            state = state,
                            featuresEnabled = featuresEnabled,
                            pageBackdrop = pageBackdrop,
                            onOutsideTapDropdownExpandedChange = { outsideTapDropdownExpanded = it },
                            onOutsideTapCloseModeChange = onOutsideTapCloseModeChange,
                            onHandleSwipeUpToMiniEnabledChange =
                                onHandleSwipeUpToMiniEnabledChange,
                        )
                    }
                    item(key = "environment_title") {
                        SectionTitle(stringResource(R.string.section_environment_title))
                    }
                    item(key = "environment") {
                        EnvironmentCard(
                            state = state,
                            featuresEnabled = featuresEnabled,
                            onPauseInLandscapeChange = onPauseInLandscapeChange,
                            onPauseInGameModeChange = onPauseInGameModeChange,
                        )
                    }
                    item(key = "about_title") {
                        SectionTitle(stringResource(R.string.section_about_title))
                    }
                    item(key = "about") { AboutCard() }
                }
            }
        }
        CornerTriggerPreview(
            state = previewState,
            geometry = cornerGeometry,
            leftEnabled = state.settings.leftCornerEnabled,
            rightEnabled = state.settings.rightCornerEnabled,
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    SmallTitle(
        text = text,
        modifier = Modifier.semantics { heading() },
        insideMargin = SectionTitleMargin,
    )
}

@Composable
private fun EnvironmentCard(
    state: FrameworkConnectionState,
    featuresEnabled: Boolean,
    onPauseInLandscapeChange: (Boolean) -> Unit,
    onPauseInGameModeChange: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = CardSpacing)) {
        SwitchPreference(
            checked = state.settings.pauseInLandscape,
            onCheckedChange = onPauseInLandscapeChange,
            title = stringResource(R.string.pause_in_landscape_title),
            summary = stringResource(R.string.pause_in_landscape_summary),
            enabled = featuresEnabled,
            startAction = { PreferenceIcon(MiuixIcons.Glass.RotateLeft, featuresEnabled) },
        )
        SwitchPreference(
            checked = state.settings.pauseInGameMode,
            onCheckedChange = onPauseInGameModeChange,
            title = stringResource(R.string.pause_in_game_mode_title),
            summary = stringResource(R.string.pause_in_game_mode_summary),
            enabled = featuresEnabled,
            startAction = { PreferenceIcon(MiuixIcons.Glass.GameConsole, featuresEnabled) },
        )
    }
}

@Composable
private fun WindowInteractionCard(
    state: FrameworkConnectionState,
    featuresEnabled: Boolean,
    pageBackdrop: LayerBackdrop?,
    onOutsideTapDropdownExpandedChange: (Boolean) -> Unit,
    onOutsideTapCloseModeChange: (OutsideTapCloseMode) -> Unit,
    onHandleSwipeUpToMiniEnabledChange: (Boolean) -> Unit,
) {
    val modes = OutsideTapCloseMode.entries
    val items =
        listOf(
            stringResource(R.string.outside_tap_mode_disabled),
            stringResource(R.string.outside_tap_mode_single),
            stringResource(R.string.outside_tap_mode_double),
        )
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = CardSpacing)) {
        GlassDropdownPreference(
            onSelectedIndexChange = { index ->
                modes.getOrNull(index)?.let(onOutsideTapCloseModeChange)
            },
            items = items,
            selectedIndex = modes.indexOf(state.settings.outsideTapCloseMode),
            title = stringResource(R.string.outside_tap_close_title),
            backdrop = pageBackdrop,
            summary = stringResource(R.string.outside_tap_close_summary),
            enabled = featuresEnabled,
            startAction = { PreferenceIcon(MiuixIcons.Glass.IcSmallWindow, featuresEnabled) },
            onExpandedChange = onOutsideTapDropdownExpandedChange,
        )
        SwitchPreference(
            checked = state.settings.handleSwipeUpToMiniEnabled,
            onCheckedChange = onHandleSwipeUpToMiniEnabledChange,
            title = stringResource(R.string.handle_swipe_up_to_mini_title),
            summary = stringResource(R.string.handle_swipe_up_to_mini_summary),
            enabled = featuresEnabled,
            startAction = { PreferenceIcon(MiuixIcons.Glass.SmallWindowFold, featuresEnabled) },
        )
    }
}

@Composable
private fun RuntimeCard(
    state: FrameworkConnectionState,
    onModuleEnabledChange: (Boolean) -> Unit,
    onRequestScopes: () -> Unit,
) {
    val presentation = frameworkPresentation(state)
    val moduleSummary =
        when {
            state.isUpdating -> stringResource(R.string.module_enabled_summary_updating)
            !state.canChangeSettings && state.status != FrameworkConnectionStatus.Connected ->
                stringResource(R.string.module_enabled_summary_waiting)
            state.missingScopes.isNotEmpty() -> stringResource(R.string.module_enabled_summary_scope)
            state.settings.enabled -> stringResource(R.string.module_enabled_summary_on)
            else -> stringResource(R.string.module_enabled_summary_off)
        }
    val showScopeAction =
        state.status == FrameworkConnectionStatus.Connected && state.missingScopes.isNotEmpty()
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = CardSpacing)) {
        SwitchPreference(
            checked = state.settings.enabled,
            onCheckedChange = onModuleEnabledChange,
            title = stringResource(R.string.module_enabled_title),
            summary = moduleSummary,
            enabled = state.canChangeSettings,
            startAction = {
                PreferenceIcon(MiuixIcons.Glass.Power, state.canChangeSettings)
            },
        )
        BasicComponent(
            title = stringResource(R.string.framework_service_title),
            summary = presentation.summary,
            endActions = {
                Text(
                    text = presentation.label,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.body2,
                )
            },
            startAction = { PreferenceIcon(MiuixIcons.Glass.SettingsOutline) },
        )
        CapturedAnimatedVisibility(visible = showScopeAction) {
            ArrowPreference(
                title = stringResource(R.string.scope_title),
                summary =
                    if (state.isRequestingScope) stringResource(R.string.scope_requesting)
                    else if (state.issue == FrameworkConnectionIssue.ScopeRequestFailed) {
                        stringResource(R.string.scope_request_failed)
                    } else {
                        stringResource(
                            R.string.scope_missing,
                            state.missingScopes.joinToString(" · "),
                        )
                    },
                onClick = onRequestScopes,
                enabled = state.canRequestScope,
                startAction = { PreferenceIcon(MiuixIcons.Glass.Layers, state.canRequestScope) },
            )
        }
    }
}

@Composable
private fun SettingsCard(
    state: FrameworkConnectionState,
    featuresEnabled: Boolean,
    arcLengthRange: IntRange,
    pageBackdrop: LayerBackdrop?,
    onCornerSideDropdownExpandedChange: (Boolean) -> Unit,
    onCornerSidesChange: (Boolean, Boolean) -> Unit,
    onCornerArcLengthChange: (Int) -> Unit,
    onCornerArcWidthChange: (Int) -> Unit,
    onArcLengthPreviewUpdate: (Int) -> Unit,
    onArcLengthPreviewFinish: () -> Unit,
    onArcWidthPreviewUpdate: (Int) -> Unit,
    onArcWidthPreviewFinish: () -> Unit,
    onNavigateToPinnedApps: () -> Unit,
) {
    val selectedSideIndex =
        when {
            state.settings.leftCornerEnabled && !state.settings.rightCornerEnabled -> 1
            !state.settings.leftCornerEnabled && state.settings.rightCornerEnabled -> 2
            else -> 0
        }
    val sideItems =
        listOf(
            stringResource(R.string.corner_trigger_side_both),
            stringResource(R.string.corner_trigger_side_left),
            stringResource(R.string.corner_trigger_side_right),
        )
    val appsSummary =
        when {
            !state.settings.pinsSaved -> stringResource(R.string.radial_apps_recent_summary)
            state.settings.pinnedTargets.isEmpty() -> stringResource(R.string.radial_apps_empty_summary)
            else -> stringResource(R.string.radial_apps_count_summary, state.settings.pinnedTargets.size)
        }
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = CardSpacing)) {
        GlassDropdownPreference(
            onSelectedIndexChange = { index ->
                when (index) {
                    0 -> onCornerSidesChange(true, true)
                    1 -> onCornerSidesChange(true, false)
                    2 -> onCornerSidesChange(false, true)
                }
            },
            items = sideItems,
            selectedIndex = selectedSideIndex,
            title = stringResource(R.string.corner_trigger_side_title),
            backdrop = pageBackdrop,
            summary = stringResource(R.string.corner_trigger_side_summary),
            enabled = featuresEnabled,
            startAction = { PreferenceIcon(MiuixIcons.Glass.FlipRight, featuresEnabled) },
            onExpandedChange = onCornerSideDropdownExpandedChange,
        )
        DpSliderPreference(
            icon = MiuixIcons.Glass.LengthConversion,
            confirmedValue = state.settings.cornerArcLengthDp,
            isUpdating = state.isUpdating,
            enabled = featuresEnabled,
            title = stringResource(R.string.corner_trigger_range_title),
            valueRange = arcLengthRange,
            onPreviewUpdate = onArcLengthPreviewUpdate,
            onPreviewFinish = onArcLengthPreviewFinish,
            onCommit = onCornerArcLengthChange,
        )
        DpSliderPreference(
            icon = MiuixIcons.Glass.ZoomRing,
            confirmedValue = state.settings.cornerArcWidthDp,
            isUpdating = state.isUpdating,
            enabled = featuresEnabled,
            title = stringResource(R.string.corner_arc_width_title),
            valueRange = ModulePreferences.MIN_CORNER_ARC_WIDTH_DP..ModulePreferences.MAX_CORNER_ARC_WIDTH_DP,
            onPreviewUpdate = onArcWidthPreviewUpdate,
            onPreviewFinish = onArcWidthPreviewFinish,
            onCommit = onCornerArcWidthChange,
        )
        ArrowPreference(
            title = stringResource(R.string.radial_apps_title),
            summary = appsSummary,
            onClick = onNavigateToPinnedApps,
            enabled = featuresEnabled,
            startAction = { PreferenceIcon(MiuixIcons.Glass.All, featuresEnabled) },
        )
    }
}

@Composable
private fun DpSliderPreference(
    icon: ImageVector,
    confirmedValue: Int,
    isUpdating: Boolean,
    enabled: Boolean,
    title: String,
    valueRange: IntRange,
    onPreviewUpdate: (Int) -> Unit,
    onPreviewFinish: () -> Unit,
    onCommit: (Int) -> Unit,
) {
    var draftValue by rememberSaveable { mutableFloatStateOf(confirmedValue.coerceIn(valueRange).toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    val currentPreviewFinish by rememberUpdatedState(onPreviewFinish)
    DisposableEffect(Unit) { onDispose { currentPreviewFinish() } }
    LaunchedEffect(confirmedValue, isUpdating, enabled, valueRange) {
        if (!enabled) {
            isDragging = false
            onPreviewFinish()
        }
        if (!isDragging && !isUpdating) draftValue = confirmedValue.coerceIn(valueRange).toFloat()
    }
    SliderPreference(
        value = draftValue,
        onValueChange = { value ->
            isDragging = true
            val draft = value.roundToInt().coerceIn(valueRange)
            draftValue = draft.toFloat()
            onPreviewUpdate(draft)
        },
        title = title,
        startAction = { PreferenceIcon(icon, enabled) },
        valueText = stringResource(R.string.dp_value, draftValue.roundToInt()),
        enabled = enabled,
        valueRange = valueRange.first.toFloat()..valueRange.last.toFloat(),
        steps = (valueRange.last - valueRange.first - 1).coerceAtLeast(0),
        onValueChangeFinished = {
            isDragging = false
            onPreviewFinish()
            val committed = draftValue.roundToInt().coerceIn(valueRange)
            draftValue = committed.toFloat()
            if (committed != confirmedValue) onCommit(committed)
        },
    )
}

@Composable
private fun AboutCard() {
    val uriHandler = LocalUriHandler.current
    Card(modifier = Modifier.fillMaxWidth()) {
        BasicComponent(
            title = stringResource(R.string.app_name),
            summary = stringResource(R.string.about_independent_project),
        )
        BasicComponent(
            title = stringResource(R.string.about_version_title),
            endActions = {
                Text(
                    text = stringResource(
                        R.string.about_version_format,
                        BuildConfig.VERSION_NAME,
                        BuildConfig.VERSION_CODE.toString(),
                    ),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.body2,
                )
            },
            startAction = { PreferenceIcon(MiuixIcons.Glass.Info) },
        )
        ArrowPreference(
            title = stringResource(R.string.about_github_title),
            summary = stringResource(R.string.about_github_summary),
            onClick = {
                try {
                    uriHandler.openUri(GITHUB_REPO_URL)
                } catch (_: IllegalArgumentException) {
                } catch (_: ActivityNotFoundException) {
                }
            },
            startAction = { PreferenceIcon(MiuixIcons.Glass.Link) },
        )
    }
}

@Composable
private fun PreferenceIcon(imageVector: ImageVector, enabled: Boolean = true) {
    Icon(
        imageVector = imageVector,
        contentDescription = null,
        modifier = Modifier.padding(end = 6.dp).size(24.dp),
        tint =
            if (enabled) MiuixTheme.colorScheme.onBackground
            else MiuixTheme.colorScheme.disabledOnSecondaryVariant,
    )
}

@Composable
private fun frameworkPresentation(state: FrameworkConnectionState): FrameworkPresentation =
    when (state.status) {
        FrameworkConnectionStatus.Waiting -> FrameworkPresentation(stringResource(R.string.framework_status_waiting), stringResource(R.string.framework_waiting_summary))
        FrameworkConnectionStatus.Connected -> {
            val unknown = stringResource(R.string.framework_unknown_value)
            FrameworkPresentation(
                stringResource(R.string.framework_status_connected),
                stringResource(
                    R.string.framework_connected_summary,
                    state.frameworkName ?: unknown,
                    state.frameworkVersion ?: unknown,
                    state.apiVersion?.toString() ?: unknown,
                ),
            )
        }
        FrameworkConnectionStatus.Incompatible -> FrameworkPresentation(stringResource(R.string.framework_status_incompatible), stringResource(state.issue.incompatibleSummary()))
        FrameworkConnectionStatus.Error -> FrameworkPresentation(stringResource(R.string.framework_status_error), stringResource(state.issue.errorSummary()))
    }

@StringRes
private fun FrameworkConnectionIssue?.incompatibleSummary(): Int =
    when (this) {
        FrameworkConnectionIssue.ServiceApiTooOld -> R.string.framework_api_too_old_summary
        FrameworkConnectionIssue.RemoteCapabilityMissing -> R.string.framework_remote_missing_summary
        FrameworkConnectionIssue.SystemCapabilityMissing -> R.string.framework_system_missing_summary
        FrameworkConnectionIssue.MultipleServices -> R.string.framework_multiple_services_summary
        else -> R.string.framework_connection_failed_summary
    }

@StringRes
private fun FrameworkConnectionIssue?.errorSummary(): Int =
    when (this) {
        FrameworkConnectionIssue.WriteFailed -> R.string.framework_write_failed_summary
        else -> R.string.framework_connection_failed_summary
    }

private data class FrameworkPresentation(val label: String, val summary: String)

private const val GITHUB_REPO_URL = "https://github.com/Mangi-11/Flyna"

internal val ScreenHorizontalMargin = 12.dp
internal val ScreenContentMaxWidth = 600.dp
internal val WideWindowMinWidth = 600.dp
internal val ScreenTopSpacing = 12.dp
internal val ScreenBottomSpacing = 12.dp
private val CardSpacing = 12.dp
private val SectionTitleMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
