package io.github.mangi.flyna.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mangi.flyna.R
import io.github.mangi.flyna.apps.SelectableEntry
import io.github.mangi.flyna.apps.SidebarCatalogState
import io.github.mangi.flyna.apps.SidebarCatalogStatus
import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.config.PinnedTarget
import io.github.mangi.flyna.config.PinnedTargetCodec
import io.github.mangi.flyna.framework.FrameworkConnectionState
import io.github.mangi.flyna.ui.component.captureBackdrop
import io.github.mangi.flyna.ui.component.rememberSurfaceBackdrop
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SearchBar
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassCardDefaults
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.Add
import top.yukonga.miuix.kmp.icon.glass.ChevronBackward
import top.yukonga.miuix.kmp.icon.glass.Close
import top.yukonga.miuix.kmp.icon.glass.Ok
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun PinnedAppsScreen(
    state: FrameworkConnectionState,
    apps: List<SelectableEntry>,
    sidebarCatalog: SidebarCatalogState,
    onRefreshCatalog: () -> Unit,
    onCancelCatalog: () -> Unit,
    onBack: () -> Unit,
    onPinnedTargetsChange: (List<PinnedTarget>) -> Unit,
) {
    val refreshCatalog by rememberUpdatedState(onRefreshCatalog)
    val cancelCatalog by rememberUpdatedState(onCancelCatalog)
    LifecycleResumeEffect(state.canChangeSettings) {
        if (state.canChangeSettings) refreshCatalog()
        onPauseOrDispose { cancelCatalog() }
    }
    val allEntries = remember(apps, sidebarCatalog.entries) { apps + sidebarCatalog.entries }
    var pickerOpen by remember { mutableStateOf(false) }
    var sheetBackdropActive by remember { mutableStateOf(false) }
    val pageBackdropActive = pickerOpen || sheetBackdropActive
    var pickerQuery by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    val openPicker = remember {
        {
            pickerQuery = ""
            searchExpanded = false
            sheetBackdropActive = true
            pickerOpen = true
        }
    }
    // 拖动或增删后的本地顺序；远端配置回读同步前以它为准，避免列表闪回旧顺序
    var localOrder by remember { mutableStateOf<List<PinnedTarget>?>(null) }
    LaunchedEffect(state.canChangeSettings, state.issue) {
        if (!state.canChangeSettings || state.issue != null) localOrder = null
    }
    var draggingComponent by remember { mutableStateOf<PinnedTarget?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableFloatStateOf(0f) }
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val contentBackdrop = rememberSurfaceBackdrop()
    val pageBackdrop = rememberSurfaceBackdrop()
    val contentUnderTopBar by remember(listState, scrollBehavior) {
        computedStateOf {
            listState.canScrollBackward || scrollBehavior.state.overscrollOffset < -1f
        }
    }
    val onOverscrollOffsetChanged: (Float) -> Unit = remember(scrollBehavior) {
        { scrollBehavior.state.overscrollOffset = it }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= WideWindowMinWidth
        val title = stringResource(R.string.radial_apps_screen_title)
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
                    title = title,
                    isContentScrolled = contentUnderTopBar,
                    expandable = !isWide,
                    progressiveBlur = contentBackdrop != null,
                    backdrop = contentBackdrop,
                    subtitle = stringResource(R.string.radial_apps_screen_subtitle),
                    scrollBehavior = scrollBehavior,
                    navigationIcon = { BackButton(onBack) },
                    actions = {
                        if (state.canChangeSettings) {
                            GlassIconButton(onClick = openPicker) {
                                Icon(
                                    imageVector = MiuixIcons.Glass.Add,
                                    contentDescription = stringResource(R.string.select_apps_action),
                                    modifier = Modifier.size(28.dp),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    },
                )
            },
        ) { innerPadding ->
            val direction = LocalLayoutDirection.current
            val safeStart = innerPadding.calculateStartPadding(direction)
            val safeEnd = innerPadding.calculateEndPadding(direction)
            val safeWidth = (maxWidth - safeStart - safeEnd).coerceAtLeast(0.dp)
            val side = maxOf(ScreenHorizontalMargin, (safeWidth - ScreenContentMaxWidth) / 2)
            val pinned = state.settings.pinnedTargets
            LaunchedEffect(pinned) {
                if (localOrder != null && pinned == localOrder) localOrder = null
            }
            val displayed = localOrder ?: pinned
            val appByComponent = remember(allEntries) { allEntries.associateBy(SelectableEntry::target) }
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
                            start = safeStart + side,
                            top = innerPadding.calculateTopPadding() + ScreenTopSpacing,
                            end = safeEnd + side,
                            bottom = innerPadding.calculateBottomPadding() + ScreenBottomSpacing,
                        ),
                    overscrollEffect = null,
                ) {
                    item(key = "added_intro") {
                        SmallTitle(
                            text =
                                stringResource(
                                    R.string.added_apps_title,
                                    displayed.size,
                                    ModulePreferences.MAX_PINNED_APPS,
                                ),
                            modifier = Modifier.semantics { heading() },
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    item(key = "added") {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            displayed.forEachIndexed { index, component ->
                                key(PinnedTargetCodec.encode(component)) {
                                    AddedAppRow(
                                        component = component,
                                        app = appByComponent[component],
                                        index = index,
                                        enabled = state.canChangeSettings,
                                        draggable = state.canChangeSettings && displayed.size > 1,
                                        dragging = draggingComponent == component,
                                        dragOffsetY = dragOffsetY,
                                        rowHeightPx = rowHeightPx,
                                        onRowHeight = { height ->
                                            if (rowHeightPx != height) rowHeightPx = height
                                        },
                                        onRemove = {
                                            val updated = displayed.filterNot { it == component }
                                            localOrder = updated
                                            onPinnedTargetsChange(updated)
                                        },
                                        onDragStart = {
                                            localOrder = displayed
                                            draggingComponent = component
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { deltaY ->
                                            if (rowHeightPx > 0f) {
                                                dragOffsetY += deltaY
                                                val order =
                                                    (localOrder ?: displayed).toMutableList()
                                                var current = order.indexOf(component)
                                                while (current >= 0 &&
                                                    dragOffsetY > rowHeightPx / 2 &&
                                                    current < order.size - 1
                                                ) {
                                                    order.add(current + 1, order.removeAt(current))
                                                    dragOffsetY -= rowHeightPx
                                                    current++
                                                }
                                                while (current >= 0 &&
                                                    dragOffsetY < -rowHeightPx / 2 &&
                                                    current > 0
                                                ) {
                                                    order.add(current - 1, order.removeAt(current))
                                                    dragOffsetY += rowHeightPx
                                                    current--
                                                }
                                                localOrder = order
                                            }
                                        },
                                        onDragEnd = {
                                            val order = localOrder
                                            draggingComponent = null
                                            dragOffsetY = 0f
                                            if (order != null) {
                                                if (order == pinned) {
                                                    localOrder = null
                                                } else {
                                                    onPinnedTargetsChange(order)
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                            if (displayed.isEmpty()) {
                                BasicComponent(
                                    title = stringResource(R.string.added_apps_empty),
                                    summary = stringResource(R.string.added_apps_empty_summary),
                                    enabled = false,
                                )
                            }
                            BasicComponent(
                                title = stringResource(R.string.select_apps_action),
                                startAction = {
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(44.dp)
                                                .squircleBackground(
                                                    MiuixTheme.colorScheme.secondaryContainer,
                                                    12.dp,
                                                ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = MiuixIcons.Glass.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(24.dp),
                                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                        )
                                    }
                                },
                                onClick = openPicker,
                                onClickLabel = stringResource(R.string.select_apps_action),
                                role = Role.Button,
                                enabled = state.canChangeSettings,
                            )
                        }
                    }
                }
            }
            // 勾选状态跟随 displayed，sheet 内增删即时可见
            val addedSet = remember(displayed) { displayed.toSet() }
            val candidates =
                remember(allEntries, pickerQuery) {
                    if (pickerQuery.isBlank()) {
                        allEntries
                    } else {
                        allEntries.filter {
                            it.label.contains(pickerQuery, ignoreCase = true) ||
                                it.packageName.contains(pickerQuery, ignoreCase = true)
                        }
                    }
                }
            val groups = remember(candidates) {
                listOf(
                    R.string.entry_group_tools to candidates.filter { (it.target as? PinnedTarget.Sidebar)?.kind == PinnedTarget.Kind.Tool },
                    R.string.entry_group_shortcuts to candidates.filter {
                        val kind = (it.target as? PinnedTarget.Sidebar)?.kind
                        kind == PinnedTarget.Kind.Shortcut || kind == PinnedTarget.Kind.AppEntry
                    },
                    R.string.entry_group_cloned_apps to candidates.filter {
                        (it.target as? PinnedTarget.Sidebar)?.kind == PinnedTarget.Kind.CloneApp
                    },
                    R.string.entry_group_apps to candidates.filter { it.target is PinnedTarget.App },
                ).filter { it.second.isNotEmpty() }
            }
            val pickerListState = rememberLazyListState()
            val pickerScrollOffset: () -> Float = remember(pickerListState) {
                {
                    when {
                        pickerListState.layoutInfo.totalItemsCount == 0 -> 0f
                        pickerListState.firstVisibleItemIndex > 0 -> Float.MAX_VALUE
                        else -> pickerListState.firstVisibleItemScrollOffset.toFloat()
                    }
                }
            }
            LaunchedEffect(pickerOpen) {
                if (!pickerOpen) {
                    searchExpanded = false
                    pickerQuery = ""
                } else if (pickerListState.firstVisibleItemIndex != 0 || pickerListState.firstVisibleItemScrollOffset != 0) {
                    pickerListState.scrollToItem(0)
                }
            }
            LaunchedEffect(pickerQuery) {
                if (pickerListState.firstVisibleItemIndex != 0 || pickerListState.firstVisibleItemScrollOffset != 0) {
                    pickerListState.scrollToItem(0)
                }
            }
            val navBarBottom =
                WindowInsets.navigationBars
                    .exclude(WindowInsets.ime)
                    .asPaddingValues()
                    .calculateBottomPadding()
            val keyboard = LocalSoftwareKeyboardController.current
            GlassBottomSheet(
                onDismissRequest = { pickerOpen = false },
                show = pickerOpen,
                backdrop = pageBackdrop,
                insideMargin = DpSize(0.dp, 0.dp),
                progressiveBlur = true,
                title = stringResource(R.string.select_apps_action),
                endAction = {
                    GlassIconButton(
                        onClick = { pickerOpen = false },
                        modifier = Modifier.padding(end = 12.dp),
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Glass.Close,
                            contentDescription = stringResource(R.string.close_action),
                            modifier = Modifier.size(28.dp),
                            tint = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                },
                headerBottomContent = {
                    SearchBar(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        inputField = {
                            InputField(
                                query = pickerQuery,
                                onQueryChange = { pickerQuery = it },
                                onSearch = { keyboard?.hide() },
                                expanded = searchExpanded,
                                onExpandedChange = { searchExpanded = it },
                                label = stringResource(R.string.search_apps_placeholder),
                            )
                        },
                        outsideEndAction = {
                            Text(
                                modifier =
                                    Modifier
                                        .padding(end = 12.dp)
                                        .clickable(
                                            interactionSource = null,
                                            indication = null,
                                            onClick = {
                                                searchExpanded = false
                                                pickerQuery = ""
                                                keyboard?.hide()
                                            },
                                        ),
                                text = stringResource(R.string.cancel_action),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        },
                        expanded = searchExpanded,
                        onExpandedChange = {
                            searchExpanded = it
                            if (!it) pickerQuery = ""
                        },
                    ) {}
                },
                onDismissFinished = { sheetBackdropActive = false },
                scrollOffset = pickerScrollOffset,
            ) { sheetPadding ->
                val cardColor = GlassCardDefaults.color()
                val contentColor = MiuixTheme.colorScheme.onSurfaceContainer
                LazyColumn(
                    state = pickerListState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding =
                        PaddingValues(
                            top = sheetPadding.calculateTopPadding(),
                            bottom = navBarBottom + 16.dp,
                        ),
                    overscrollEffect = null,
                ) {
                    if (sidebarCatalog.status != SidebarCatalogStatus.Ready) {
                        item(key = "sidebar_status") {
                            GlassCard(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp)
                                        .padding(bottom = 8.dp),
                            ) {
                                BasicComponent(
                                    title = stringResource(if (sidebarCatalog.status == SidebarCatalogStatus.Loading) R.string.sidebar_catalog_loading else R.string.sidebar_catalog_unavailable),
                                    summary = stringResource(if (sidebarCatalog.status == SidebarCatalogStatus.Loading) R.string.sidebar_catalog_loading_summary else R.string.sidebar_catalog_retry_summary),
                                    onClick = onRefreshCatalog,
                                    onClickLabel = stringResource(R.string.retry_action),
                                    role = Role.Button,
                                    enabled = state.canChangeSettings && sidebarCatalog.status != SidebarCatalogStatus.Loading,
                                )
                            }
                        }
                    }
                    when {
                        allEntries.isEmpty() ->
                            item(key = "apps_loading") {
                                GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                                    BasicComponent(
                                        title = stringResource(R.string.available_apps_loading),
                                        summary = stringResource(R.string.available_apps_loading_summary),
                                        enabled = false,
                                    )
                                }
                            }
                        candidates.isEmpty() ->
                            item(key = "apps_no_match") {
                                GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                                    BasicComponent(
                                        title = stringResource(R.string.no_matching_apps),
                                        enabled = false,
                                    )
                                }
                            }
                        else -> groups.forEachIndexed { groupIndex, (groupTitle, entries) ->
                            item(key = "group_$groupTitle") {
                                SmallTitle(
                                    text = stringResource(groupTitle),
                                    modifier = Modifier.semantics { heading() },
                                )
                            }
                            itemsIndexed(entries, key = { _, app -> PinnedTargetCodec.encode(app.target) }) { index, app ->
                                val isFirst = index == 0
                                val isLast = index == entries.lastIndex
                                val topRadius = if (isFirst) GlassCardDefaults.CornerRadius else 0.dp
                                val bottomRadius = if (isLast) GlassCardDefaults.CornerRadius else 0.dp
                                val added = app.target in addedSet
                                CompositionLocalProvider(LocalContentColor provides contentColor) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp)
                                                .squircleSurface(
                                                    color = cardColor,
                                                    topStart = topRadius,
                                                    topEnd = topRadius,
                                                    bottomEnd = bottomRadius,
                                                    bottomStart = bottomRadius,
                                                ),
                                    ) {
                                        BasicComponent(
                                            title = app.label,
                                            summary = app.packageName,
                                            startAction = { AppIcon(app) },
                                            endActions =
                                                if (added) {
                                                    {
                                                        Icon(
                                                            imageVector = MiuixIcons.Glass.Ok,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(22.dp),
                                                            tint = MiuixTheme.colorScheme.primary,
                                                        )
                                                    }
                                                } else {
                                                    null
                                                },
                                            onClick = {
                                                val updated =
                                                    if (added) {
                                                        displayed.filterNot { it == app.target }
                                                    } else {
                                                        (displayed + app.target)
                                                            .take(ModulePreferences.MAX_PINNED_APPS)
                                                    }
                                                localOrder = updated
                                                onPinnedTargetsChange(updated)
                                            },
                                            onClickLabel =
                                                stringResource(
                                                    if (added) {
                                                        R.string.remove_named_app_action
                                                    } else {
                                                        R.string.add_named_app_action
                                                    },
                                                    app.label,
                                                ),
                                            role = Role.Button,
                                            enabled =
                                                state.canChangeSettings &&
                                                    (added || displayed.size < ModulePreferences.MAX_PINNED_APPS) &&
                                                    (added || app.target is PinnedTarget.App || sidebarCatalog.status == SidebarCatalogStatus.Ready),
                                        )
                                    }
                                }
                            }
                            if (groupIndex < groups.lastIndex) {
                                item(key = "group_spacer_$groupTitle") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddedAppRow(
    component: PinnedTarget,
    app: SelectableEntry?,
    index: Int,
    enabled: Boolean,
    draggable: Boolean,
    dragging: Boolean,
    dragOffsetY: Float,
    rowHeightPx: Float,
    onRowHeight: (Float) -> Unit,
    onRemove: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    // 被拖行换位时，其余行先从旧视觉位置吸附再弹簧归位，形成实时让位动画
    val offsetAnim = remember { Animatable(0f) }
    var restIndex by remember { mutableIntStateOf(index) }
    LaunchedEffect(index, dragging) {
        if (dragging || index == restIndex) {
            restIndex = index
        } else {
            offsetAnim.snapTo(offsetAnim.value + (restIndex - index) * rowHeightPx)
            restIndex = index
            offsetAnim.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
        }
    }
    val hapticFeedback = LocalHapticFeedback.current
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val dragModifier =
        if (draggable) {
            Modifier.pointerInput(Unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnDragStart()
                    },
                    onDragCancel = { currentOnDragEnd() },
                    onDragEnd = { currentOnDragEnd() },
                    onDrag = { change, amount ->
                        change.consume()
                        currentOnDrag(amount.y)
                    },
                )
            }
        } else {
            Modifier
        }
    BasicComponent(
        modifier =
            Modifier
                .fillMaxWidth()
                .onSizeChanged { size -> onRowHeight(size.height.toFloat()) }
                .graphicsLayer { translationY = if (dragging) dragOffsetY else offsetAnim.value }
                .zIndex(if (dragging) 1f else 0f)
                .then(dragModifier),
        title = app?.label ?: component.displayIdentity(),
        summary = if (app == null) stringResource(R.string.pinned_app_missing) else null,
        startAction = {
            if (app != null) {
                AppIcon(app)
            } else {
                Box(
                    modifier =
                        Modifier
                            .size(44.dp)
                            .squircleBackground(MiuixTheme.colorScheme.secondaryContainer, 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "?",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body1,
                    )
                }
            }
        },
        endActions = {
            IconButton(
                onClick = onRemove,
                enabled = enabled,
                backgroundColor = MiuixTheme.colorScheme.error,
                cornerRadius = 13.dp,
                minWidth = 26.dp,
                minHeight = 26.dp,
            ) {
                Icon(
                    imageVector = MiuixIcons.Glass.Close,
                    contentDescription =
                        stringResource(
                            R.string.remove_named_app_action,
                            app?.label ?: component.displayIdentity(),
                        ),
                    modifier = Modifier.size(16.dp),
                    tint = MiuixTheme.colorScheme.onError,
                )
            }
        },
        enabled = enabled,
    )
}

@Composable
private fun AppIcon(app: SelectableEntry) {
    Box(modifier = Modifier.size(44.dp)) {
        Image(
            bitmap = app.icon.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.matchParentSize().squircleClip(12.dp),
        )
        app.badge?.let { badge ->
            Image(
                bitmap = badge.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    GlassIconButton(onClick = onBack) {
        Icon(
            imageVector = MiuixIcons.Glass.ChevronBackward,
            contentDescription = stringResource(R.string.back_action),
            modifier = Modifier.size(28.dp),
            tint = MiuixTheme.colorScheme.onSurface,
        )
    }
}

private fun PinnedTarget.displayIdentity(): String = when (this) {
    is PinnedTarget.App -> packageName
    is PinnedTarget.Sidebar -> alias
}
