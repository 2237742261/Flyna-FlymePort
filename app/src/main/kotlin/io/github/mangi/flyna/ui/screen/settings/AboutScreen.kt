package io.github.mangi.flyna.ui.screen.settings

import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.flyna.BuildConfig
import io.github.mangi.flyna.R
import io.github.mangi.flyna.ui.component.AdaptiveTopAppBar
import io.github.mangi.flyna.ui.component.BackNavigationIcon
import io.github.mangi.flyna.ui.component.LocalBlurEnabled
import io.github.mangi.flyna.ui.component.TopBarBackdropProvider
import io.github.mangi.flyna.ui.component.captureBackdrop
import io.github.mangi.flyna.ui.component.horizontalCutoutPadding
import io.github.mangi.flyna.ui.component.overScrollVertical
import io.github.mangi.flyna.ui.component.rememberBlurBackdrop
import io.github.mangi.flyna.ui.component.sidebarStartInset
import io.github.mangi.flyna.ui.theme.LocalAppDarkMode
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.flow.first
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val scrollBehavior = MiuixScrollBehavior()
    val lazyListState = rememberLazyListState()
    val backdrop = rememberBlurBackdrop()

    val scrollProgress by remember {
        computedStateOf {
            when {
                lazyListState.firstVisibleItemIndex > 0 -> 1f
                else -> {
                    val spacer = lazyListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "logoSpacer" }
                    if (spacer != null && spacer.size > 0) {
                        (lazyListState.firstVisibleItemScrollOffset.toFloat() / spacer.size).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                }
            }
        }
    }
    val heroCollapsed by remember { computedStateOf { scrollProgress == 1f } }
    val showTitle by remember { computedStateOf { scrollProgress >= 0.45f } }
    val titleAlpha by animateFloatAsState(
        targetValue = if (showTitle) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "aboutTitleAlpha",
    )

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        popupHost = {},
        topBar = {
            TopBarBackdropProvider(backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.about_title),
                    expandable = false,
                    scrollBehavior = scrollBehavior,
                    isContentScrolled = lazyListState.canScrollBackward,
                    titleAlpha = { titleAlpha },
                    backgroundAlpha = { if (heroCollapsed) 1f else 0f },
                    navigationIcon = { BackNavigationIcon(onBack) },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .captureBackdrop(backdrop),
        ) {
            AboutContent(
                topPadding = innerPadding.calculateTopPadding(),
                scrollBehavior = scrollBehavior,
                lazyListState = lazyListState,
                scrollProgress = { scrollProgress },
            )
        }
    }
}

@Composable
private fun AboutContent(
    topPadding: androidx.compose.ui.unit.Dp,
    scrollBehavior: ScrollBehavior,
    lazyListState: LazyListState,
    scrollProgress: () -> Float,
) {
    val uriHandler = LocalUriHandler.current
    val logoHeightPx = remember { mutableIntStateOf(0) }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val animateGlow = LocalBlurEnabled.current && ValueAnimator.areAnimatorsEnabled()

    Box(modifier = Modifier.fillMaxSize()) {
        AmbientHeroGlow(
            animate = animateGlow,
            alpha = { 1f - scrollProgress() },
            modifier = Modifier.fillMaxSize(),
        )

        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .sidebarStartInset()
                        .padding(top = topPadding + 48.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .graphicsLayer {
                                val p = ((scrollProgress() - 0.35f) / 0.15f).coerceIn(0f, 1f)
                                alpha = 1f - p
                                scaleX = 1f - (p * 0.05f)
                                scaleY = 1f - (p * 0.05f)
                            }
                            .squircleClip(24.dp)
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_mark),
                            contentDescription = null,
                            modifier = Modifier.size(92.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.app_name),
                        modifier = Modifier
                            .padding(top = 14.dp, bottom = 4.dp)
                            .graphicsLayer {
                                val p = ((scrollProgress() - 0.20f) / 0.15f).coerceIn(0f, 1f)
                                alpha = 1f - p
                                scaleX = 1f - (p * 0.05f)
                                scaleY = 1f - (p * 0.05f)
                            },
                        color = MiuixTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold,
                        fontSize = 32.sp,
                    )
                    Text(
                        text = stringResource(
                            R.string.about_version_format,
                            BuildConfig.VERSION_NAME,
                            BuildConfig.VERSION_CODE.toString(),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val p = ((scrollProgress() - 0.05f) / 0.15f).coerceIn(0f, 1f)
                                alpha = 1f - p
                                scaleX = 1f - (p * 0.05f)
                                scaleY = 1f - (p * 0.05f)
                            },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                }

                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalCutoutPadding()
                        .scrollEndHaptic()
                        .overScrollVertical(scrollBehavior)
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(top = topPadding),
                    overscrollEffect = null,
                ) {
                    item(key = "logoSpacer") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .layout { measurable, constraints ->
                                    val heightPx = (logoHeightPx.intValue - topPadding.roundToPx() + 96.dp.roundToPx())
                                        .coerceAtLeast(0)
                                    val placeable = measurable.measure(
                                        constraints.copy(minHeight = heightPx, maxHeight = heightPx),
                                    )
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                },
                        )
                    }

                    item(key = "about_body") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 420.dp)
                                .padding(bottom = navBarBottom + 24.dp),
                        ) {
                            GlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = 12.dp),
                            ) {
                                BasicComponent(
                                    title = stringResource(R.string.about_independent_title),
                                    summary = stringResource(R.string.about_independent_project),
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
                                )
                            }

                            SmallTitle(
                                text = stringResource(R.string.about_open_source_title),
                                modifier = Modifier.semantics { heading() },
                            )
                            GlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
                            ) {
                                OPEN_SOURCE_ITEMS.forEach { (name, url) ->
                                    ArrowPreference(
                                        title = name,
                                        summary = url.removePrefix("https://"),
                                        onClick = {
                                            try {
                                                uriHandler.openUri(url)
                                            } catch (_: IllegalArgumentException) {
                                            } catch (_: ActivityNotFoundException) {
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            },
        ) { measurables, constraints ->
            val relaxed = constraints.copy(minWidth = 0, minHeight = 0)
            val logoPlaceable = measurables[0].measure(relaxed)
            if (logoHeightPx.intValue != logoPlaceable.height) {
                logoHeightPx.intValue = logoPlaceable.height
            }
            val listPlaceable = measurables[1].measure(relaxed)
            val width = constraints.constrainWidth(maxOf(logoPlaceable.width, listPlaceable.width))
            val height = constraints.constrainHeight(maxOf(logoPlaceable.height, listPlaceable.height))
            layout(width, height) {
                logoPlaceable.placeRelative(0, 0)
                listPlaceable.placeRelative(0, 0)
            }
        }
    }
}

/** 轻量级 Hero 氛围光晕背景：滚出视口（alpha <= 0）时挂起动画，不空转帧循环。 */
@Composable
private fun AmbientHeroGlow(
    animate: Boolean,
    alpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    val surfaceColor = MiuixTheme.colorScheme.surface
    val primaryColor = MiuixTheme.colorScheme.primary
    val secondaryColor = MiuixTheme.colorScheme.secondaryContainer
    val isDark = LocalAppDarkMode.current

    val phase = remember { Animatable(0f) }
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        while (true) {
            snapshotFlow { alpha() > 0f }.first { it }
            phase.animateTo(
                targetValue = phase.value + 1f,
                animationSpec = tween(durationMillis = 12_000, easing = LinearEasing),
            )
        }
    }

    val infinitePulse = if (animate) {
        rememberInfiniteTransition(label = "ambientPulse").animateFloat(
            initialValue = 0.88f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4800, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pulse",
        )
    } else {
        null
    }

    Canvas(modifier = modifier.clipToBounds()) {
        drawRect(surfaceColor)
        val a = alpha().coerceIn(0f, 1f)
        if (a <= 0f) return@Canvas

        val angle = phase.value * 2f * Math.PI.toFloat()
        val pulse = infinitePulse?.value ?: 1f
        val primaryStrength = (if (isDark) 0.24f else 0.16f) * a * pulse
        val secondaryStrength = (if (isDark) 0.18f else 0.14f) * a

        val orb1Center = Offset(
            x = size.width * (0.28f + 0.12f * cos(angle)),
            y = size.height * (0.20f + 0.06f * sin(angle)),
        )
        val orb2Center = Offset(
            x = size.width * (0.72f - 0.10f * sin(angle)),
            y = size.height * (0.30f + 0.07f * cos(angle)),
        )
        val orbRadius = maxOf(size.width, size.height) * 0.55f

        drawCircle(
            brush = Brush.radialGradient(
                0f to primaryColor.copy(alpha = primaryStrength),
                1f to Color.Transparent,
                center = orb1Center,
                radius = orbRadius,
            ),
            radius = orbRadius,
            center = orb1Center,
        )
        drawCircle(
            brush = Brush.radialGradient(
                0f to secondaryColor.copy(alpha = secondaryStrength),
                1f to Color.Transparent,
                center = orb2Center,
                radius = orbRadius,
            ),
            radius = orbRadius,
            center = orb2Center,
        )
    }
}

private const val GITHUB_REPO_URL = "https://github.com/Mangi-11/Flyna"

private val OPEN_SOURCE_ITEMS = listOf(
    "libxposed API" to "https://github.com/libxposed/api",
    "libxposed Service" to "https://github.com/libxposed/service",
    "Miuix" to "https://github.com/compose-miuix-ui/miuix",
    "DexKit" to "https://github.com/LuckyPray/DexKit",
)
