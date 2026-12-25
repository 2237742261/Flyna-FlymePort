package io.github.mangi.flyna.ui.screen.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.with
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.flyna.R
import io.github.mangi.flyna.apps.SelectableEntry
import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.framework.FrameworkConnectionState
import io.github.mangi.flyna.framework.FrameworkConnectionStatus
import io.github.mangi.flyna.ui.component.CardItem
import io.github.mangi.flyna.ui.component.groupedCardItems
import io.github.mangi.flyna.ui.theme.StatusColors
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

internal fun LazyListScope.overviewSection(
    state: FrameworkConnectionState,
    apps: List<SelectableEntry>,
    sidebarEntries: List<SelectableEntry>,
    onOpenPinnedApps: () -> Unit,
    onOpenGestureSettings: () -> Unit,
    onRequestScopes: () -> Unit,
) {
    item(key = "home_overview_title") {
        SmallTitle(
            text = stringResource(R.string.home_overview_title),
            modifier = Modifier.semantics { heading() },
            insideMargin = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
        )
    }
    item(key = "home_overview_cards") {
        OverviewDualCards(
            state = state,
            apps = apps,
            sidebarEntries = sidebarEntries,
            onOpenPinnedApps = onOpenPinnedApps,
            onOpenGestureSettings = onOpenGestureSettings,
            horizontalPadding = LocalHomeCardHorizontalPadding.current,
        )
    }
    item(key = "home_interaction_summary") {
        InteractionSummaryCard(
            state = state,
            onClick = onOpenGestureSettings,
            horizontalPadding = LocalHomeCardHorizontalPadding.current,
        )
    }
    scopeStatusItems(
        state = state,
        onRequestScopes = onRequestScopes,
    )
}

@Composable
internal fun OverviewCardsContent(
    state: FrameworkConnectionState,
    apps: List<SelectableEntry>,
    sidebarEntries: List<SelectableEntry>,
    onOpenPinnedApps: () -> Unit,
    onOpenGestureSettings: () -> Unit,
    horizontalPadding: PaddingValues = LocalHomeCardHorizontalPadding.current,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SmallTitle(
            text = stringResource(R.string.home_overview_title),
            modifier = Modifier.semantics { heading() },
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp).let {
                PaddingValues(
                    start = horizontalPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr) + 16.dp,
                    top = 8.dp,
                    end = 16.dp,
                    bottom = 8.dp,
                )
            },
        )
        OverviewDualCards(
            state = state,
            apps = apps,
            sidebarEntries = sidebarEntries,
            onOpenPinnedApps = onOpenPinnedApps,
            onOpenGestureSettings = onOpenGestureSettings,
            horizontalPadding = horizontalPadding,
        )
        InteractionSummaryCard(
            state = state,
            onClick = onOpenGestureSettings,
            horizontalPadding = horizontalPadding,
        )
    }
}

@Composable
private fun OverviewDualCards(
    state: FrameworkConnectionState,
    apps: List<SelectableEntry>,
    sidebarEntries: List<SelectableEntry>,
    onOpenPinnedApps: () -> Unit,
    onOpenGestureSettings: () -> Unit,
    horizontalPadding: PaddingValues,
) {
    val allEntries = remember(apps, sidebarEntries) { apps + sidebarEntries }
    val entryMap = remember(allEntries) { allEntries.associateBy(SelectableEntry::target) }
    val pinnedEntries = remember(state.settings.pinnedTargets, entryMap) {
        state.settings.pinnedTargets.mapNotNull { entryMap[it] }
            .take(ModulePreferences.MAX_OUTER_PINNED_APPS)
    }
    val innerPinnedEntries = remember(state.settings.innerPinnedTargets, entryMap) {
        state.settings.innerPinnedTargets.mapNotNull { entryMap[it] }
            .take(ModulePreferences.MAX_INNER_PINNED_APPS)
    }
    val pinnedTotal = pinnedEntries.size + innerPinnedEntries.size

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontalPadding)
            .padding(bottom = 12.dp)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 触发区域卡：内置底层弧带水印
        Card(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            insideMargin = PaddingValues(0.dp),
            onClick = onOpenGestureSettings,
            showIndication = true,
            pressFeedbackType = PressFeedbackType.Sink,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                CornerArcWatermark(
                    leftEnabled = state.settings.leftCornerEnabled,
                    rightEnabled = state.settings.rightCornerEnabled,
                    arcLengthDp = state.settings.cornerArcLengthDp,
                    arcWidthDp = state.settings.cornerArcWidthDp,
                    modifier = Modifier
                        .matchParentSize()
                        .clipToBounds(),
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.home_trigger_area_title),
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                        )
                        BadgeLabel(
                            text = "${state.settings.cornerArcLengthDp}×${state.settings.cornerArcWidthDp}",
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.dp_value, state.settings.cornerArcLengthDp),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.home_arc_width_value, state.settings.cornerArcWidthDp),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
            }
        }

        // 快捷项卡：已固定应用图标横排预览
        Card(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            insideMargin = PaddingValues(16.dp),
            onClick = onOpenPinnedApps,
            showIndication = true,
            pressFeedbackType = PressFeedbackType.Sink,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.home_pinned_title),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                )
                BadgeLabel(
                    text = stringResource(
                        R.string.home_pinned_count_badge,
                        pinnedTotal,
                        ModulePreferences.MAX_PINNED_APPS,
                    ),
                )
            }
            Spacer(Modifier.height(14.dp))
            when {
                pinnedEntries.isNotEmpty() || innerPinnedEntries.isNotEmpty() -> {
                    PinnedIconsRows(outer = pinnedEntries, inner = innerPinnedEntries)
                }
                state.settings.pinnedTargets.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.home_pinned_more_only),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                else -> {
                    Text(
                        text = "${state.settings.pinnedTargets.size}",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun PinnedIconsRows(outer: List<SelectableEntry>, inner: List<SelectableEntry>) {
    val rows = listOfNotNull(outer.takeIf { it.isNotEmpty() }, inner.takeIf { it.isNotEmpty() })
    if (rows.isEmpty()) return

    var shownRow by remember(outer, inner) { mutableIntStateOf(0) }
    LaunchedEffect(rows.size, outer, inner) {
        shownRow = 0
        if (rows.size > 1) {
            while (true) {
                delay(PINNED_PREVIEW_HOLD_MS)
                shownRow = (shownRow + 1) % rows.size
            }
        }
    }

    val viewportHeight = PINNED_PREVIEW_ICON_DP.dp

    // 单行视窗轮播；图标条沿用原作者的轻微重叠排布（28dp 图标、-5dp 间距）。
    AnimatedContent(
        targetState = shownRow,
        modifier = Modifier
            .fillMaxWidth()
            .height(viewportHeight)
            .clipToBounds(),
        contentAlignment = Alignment.CenterStart,
        transitionSpec = {
            if (targetState > initialState) {
                slideInVertically(
                    animationSpec = tween(PINNED_PREVIEW_SLIDE_MS),
                    initialOffsetY = { it },
                ) + fadeIn(animationSpec = tween(PINNED_PREVIEW_FADE_MS)) togetherWith
                    slideOutVertically(
                        animationSpec = tween(PINNED_PREVIEW_SLIDE_MS),
                        targetOffsetY = { -it },
                    ) + fadeOut(animationSpec = tween(PINNED_PREVIEW_FADE_MS))
            } else {
                slideInVertically(
                    animationSpec = tween(PINNED_PREVIEW_SLIDE_MS),
                    initialOffsetY = { -it },
                ) + fadeIn(animationSpec = tween(PINNED_PREVIEW_FADE_MS)) togetherWith
                    slideOutVertically(
                        animationSpec = tween(PINNED_PREVIEW_SLIDE_MS),
                        targetOffsetY = { it },
                    ) + fadeOut(animationSpec = tween(PINNED_PREVIEW_FADE_MS))
            }.using(SizeTransform(clip = true))
        },
        label = "pinned-shortcut-preview",
    ) { rowIndex ->
        val row = rows[rowIndex.coerceIn(rows.indices)]
        val density = LocalDensity.current
        val iconPx = with(density) { PINNED_PREVIEW_ICON_DP.dp.roundToPx() }
        val overlapPx = with(density) { (-PINNED_PREVIEW_OVERLAP_DP).dp.roundToPx() }
        // Negative Arrangement.spacedBy allows Row children to be measured with reduced width on some
        // Compose versions; manual fixed-size placement guarantees the trailing icon stays circular.
        Layout(
            content = { row.forEach { entry -> PinnedIcon(entry) } },
            modifier = Modifier.fillMaxWidth().height(viewportHeight),
        ) { measurables, constraints ->
            val placeables = measurables.map { it.measure(Constraints.fixed(iconPx, iconPx)) }
            val count = placeables.size
            val desiredStep = iconPx - overlapPx
            // 保留原作 5dp 叠放；若卡片可用宽度不足，就仅增加重叠量，保证最后一个圆形图标完整显示。
            val fittingStep = if (count <= 1) desiredStep else
                ((constraints.maxWidth - iconPx).coerceAtLeast(0)) / (count - 1)
            val step = minOf(desiredStep, fittingStep).coerceAtLeast(1)
            val desiredWidth = if (count == 0) 0 else iconPx + (count - 1) * step
            val layoutWidth = desiredWidth.coerceAtLeast(constraints.minWidth)
                .coerceAtMost(constraints.maxWidth)
            val layoutHeight = iconPx.coerceAtLeast(constraints.minHeight)
                .coerceAtMost(constraints.maxHeight)
            layout(layoutWidth, layoutHeight) {
                placeables.forEachIndexed { index, placeable ->
                    placeable.placeRelative(index * step, 0)
                }
            }
        }
    }
}

private const val PINNED_PREVIEW_HOLD_MS = 2_200L
private const val PINNED_PREVIEW_SLIDE_MS = 380
private const val PINNED_PREVIEW_FADE_MS = 180
private const val PINNED_PREVIEW_ICON_DP = 28
private const val PINNED_PREVIEW_OVERLAP_DP = -5

@Composable
private fun PinnedIcon(entry: SelectableEntry) {
    val ringColor = MiuixTheme.colorScheme.surfaceContainer
    val outlineColor = MiuixTheme.colorScheme.outline.copy(alpha = 0.35f)
    val iconBitmap = remember(entry.icon) { entry.icon.asImageBitmap() }
    Box(
        modifier = Modifier
            .size(PINNED_PREVIEW_ICON_DP.dp)
            .background(ringColor, CircleShape)
            .padding(1.5.dp),
    ) {
        Image(
            bitmap = iconBitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .border(0.5.dp, outlineColor, CircleShape),
        )
    }
}

@Composable
private fun CornerArcWatermark(
    leftEnabled: Boolean,
    rightEnabled: Boolean,
    arcLengthDp: Int,
    arcWidthDp: Int,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MiuixTheme.colorScheme.primary
    val neutralColor = StatusColors.neutral
    val lengthFraction = ((arcLengthDp - ModulePreferences.MIN_CORNER_ARC_LENGTH_DP).toFloat() /
        (ModulePreferences.MAX_CORNER_ARC_LENGTH_DP - ModulePreferences.MIN_CORNER_ARC_LENGTH_DP))
        .coerceIn(0f, 1f)
    val widthFraction = ((arcWidthDp - ModulePreferences.MIN_CORNER_ARC_WIDTH_DP).toFloat() /
        (ModulePreferences.MAX_CORNER_ARC_WIDTH_DP - ModulePreferences.MIN_CORNER_ARC_WIDTH_DP))
        .coerceIn(0f, 1f)

    Canvas(modifier = modifier) {
        val strokeWidth = (4.dp.toPx() + 5.dp.toPx() * widthFraction)
        val arcRadius = 24.dp.toPx()
        val sweep = 36f + 44f * lengthFraction
        val leftColor = if (leftEnabled) primaryColor.copy(alpha = 0.24f) else neutralColor.copy(alpha = 0.14f)
        val rightColor = if (rightEnabled) primaryColor.copy(alpha = 0.24f) else neutralColor.copy(alpha = 0.14f)

        // 左下角弧带示意
        val leftInset = strokeWidth * 0.5f + 2.dp.toPx()
        val leftCenterY = size.height - leftInset - arcRadius
        val leftCenterX = leftInset + arcRadius
        drawArc(
            color = leftColor,
            startAngle = 180f - sweep,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(leftCenterX - arcRadius, leftCenterY - arcRadius),
            size = Size(arcRadius * 2f, arcRadius * 2f),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )

        // 右下角弧带示意
        val rightCenterX = size.width - leftInset - arcRadius
        val rightCenterY = size.height - leftInset - arcRadius
        drawArc(
            color = rightColor,
            startAngle = 0f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(rightCenterX - arcRadius, rightCenterY - arcRadius),
            size = Size(arcRadius * 2f, arcRadius * 2f),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun InteractionSummaryCard(
    state: FrameworkConnectionState,
    onClick: () -> Unit,
    horizontalPadding: PaddingValues,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontalPadding)
            .padding(bottom = 12.dp),
        insideMargin = PaddingValues(vertical = 14.dp, horizontal = 8.dp),
        onClick = onClick,
        showIndication = true,
        pressFeedbackType = PressFeedbackType.Sink,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InteractionCell(
                label = stringResource(R.string.home_interaction_mini),
                enabled = state.settings.handleSwipeUpToMiniEnabled,
                modifier = Modifier.weight(1f),
            )
            VerticalHairline()
            InteractionCell(
                label = stringResource(R.string.home_interaction_landscape),
                enabled = state.settings.pauseInLandscape,
                modifier = Modifier.weight(1f),
            )
            VerticalHairline()
            InteractionCell(
                label = stringResource(R.string.home_interaction_game),
                enabled = state.settings.pauseInGameMode,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun InteractionCell(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(if (enabled) R.string.state_on else R.string.state_off),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
    }
}

@Composable
private fun VerticalHairline() {
    Box(
        modifier = Modifier
            .width(0.5.dp)
            .fillMaxHeight()
            .padding(vertical = 4.dp)
            .background(MiuixTheme.colorScheme.dividerLine),
    )
}

internal fun LazyListScope.scopeStatusItems(
    state: FrameworkConnectionState,
    onRequestScopes: () -> Unit,
    horizontalPadding: PaddingValues = PaddingValues(horizontal = 12.dp),
) {
    val startPad = horizontalPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
    item(key = "home_scope_title") {
        SmallTitle(
            text = stringResource(R.string.scope_section_title),
            modifier = Modifier.semantics { heading() },
            insideMargin = PaddingValues(start = startPad + 16.dp, top = 8.dp, end = 16.dp, bottom = 8.dp),
        )
    }
    val connected = state.status == FrameworkConnectionStatus.Connected
    groupedCardItems(
        keyPrefix = "home_scopes",
        outerHorizontalPadding = startPad,
        outerBottomPadding = 12.dp,
        items = SCOPE_ENTRIES.map { spec ->
            val granted = connected && spec.packageName in state.grantedScopes
            CardItem(spec.packageName) {
                BasicComponent(
                    title = stringResource(spec.titleRes),
                    summary = spec.packageName,
                    endActions = {
                        if (connected) {
                            BadgeLabel(
                                text = stringResource(
                                    if (granted) R.string.scope_granted_badge else R.string.scope_missing_badge,
                                ),
                                contentColor = if (granted) StatusColors.healthy else StatusColors.warning,
                                containerColor = if (granted) {
                                    StatusColors.runStateContainer(io.github.mangi.flyna.ui.theme.ModuleRunState.Running)
                                } else {
                                    StatusColors.warningContainer()
                                },
                            )
                        } else {
                            Text(
                                text = "--",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    },
                    onClick = if (!granted && state.canRequestScope) onRequestScopes else null,
                )
            }
        },
    )
}

@Composable
internal fun BadgeLabel(
    text: String,
    contentColor: Color = MiuixTheme.colorScheme.primary,
    containerColor: Color = MiuixTheme.colorScheme.secondaryContainer,
) {
    Text(
        text = text,
        modifier = Modifier
            .squircleBackground(containerColor, 6.dp)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = contentColor,
        maxLines = 1,
    )
}

private data class ScopeSpec(
    val packageName: String,
    @param:StringRes val titleRes: Int,
)

private val SCOPE_ENTRIES = listOf(
    ScopeSpec("system", R.string.scope_system_label),
    ScopeSpec("com.android.systemui", R.string.scope_systemui_label),
    ScopeSpec("com.android.launcher", R.string.scope_launcher_label),
    ScopeSpec("com.coloros.smartsidebar", R.string.scope_sidebar_label),
)
