package io.github.mangi.flyna.ui.screen.settings

import androidx.compose.animation.CapturedAnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mangi.flyna.R
import io.github.mangi.flyna.ui.component.AdaptiveTopAppBar
import io.github.mangi.flyna.ui.component.BackNavigationIcon
import io.github.mangi.flyna.ui.component.CardItem
import io.github.mangi.flyna.ui.component.LocalPageBackdrop
import io.github.mangi.flyna.ui.component.TopBarBackdropProvider
import io.github.mangi.flyna.ui.component.captureBackdrop
import io.github.mangi.flyna.ui.component.groupedCardItems
import io.github.mangi.flyna.ui.component.horizontalCutoutPadding
import io.github.mangi.flyna.ui.component.overScrollVertical
import io.github.mangi.flyna.ui.component.rememberBlurBackdrop
import io.github.mangi.flyna.ui.component.rememberIsWideScreen
import io.github.mangi.flyna.ui.theme.LocalAppDarkMode
import io.github.mangi.flyna.ui.theme.SupportedPaletteStyles
import io.github.mangi.flyna.ui.theme.ThemeAccentColor
import io.github.mangi.flyna.ui.theme.ThemeColorMode
import io.github.mangi.flyna.ui.theme.ThemeConfig
import io.github.mangi.flyna.ui.theme.labelRes
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun ThemeSettingsScreen(
    themeConfig: ThemeConfig,
    onThemeConfigChange: (ThemeConfig) -> Unit,
    onBack: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val pageBackdrop = LocalPageBackdrop.current
    val isDark = LocalAppDarkMode.current
    val isSystem = themeConfig.colorMode == ThemeColorMode.System
    val isWideScreen = rememberIsWideScreen()
    val isBlurSupported = isRuntimeShaderSupported()

    val paletteStyles = SupportedPaletteStyles
    val paletteItems = paletteStyles.map { stringResource(it.labelRes()) }
    val selectedPaletteIndex = paletteStyles.indexOf(themeConfig.paletteStyle).coerceAtLeast(0)

    val accentOptions = ThemeAccentColor.entries
    val accentItems = accentOptions.map { stringResource(it.labelRes) }
    val selectedAccentIndex = accentOptions.indexOf(themeConfig.accentColor).coerceAtLeast(0)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        popupHost = {},
        topBar = {
            TopBarBackdropProvider(backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.settings_theme_title),
                    scrollBehavior = scrollBehavior,
                    navigationIcon = { BackNavigationIcon(onBack) },
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .captureBackdrop(backdrop)
                .horizontalCutoutPadding()
                .scrollEndHaptic()
                .overScrollVertical(scrollBehavior)
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(top = innerPadding.calculateTopPadding()),
            overscrollEffect = null,
        ) {
            item(key = "theme_preview") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ThemeModePreview(
                        title = stringResource(R.string.theme_mode_light),
                        dark = false,
                        wide = isWideScreen,
                        isSelected = !isDark,
                        onClick = { onThemeConfigChange(themeConfig.copy(colorMode = ThemeColorMode.Light)) },
                        modifier = Modifier.weight(1f),
                    )
                    ThemeModePreview(
                        title = stringResource(R.string.theme_mode_dark),
                        dark = true,
                        wide = isWideScreen,
                        isSelected = isDark,
                        onClick = { onThemeConfigChange(themeConfig.copy(colorMode = ThemeColorMode.Dark)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            item(key = "follow_system") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    SwitchPreference(
                        title = stringResource(R.string.theme_mode_system),
                        checked = isSystem,
                        onCheckedChange = { followSystem ->
                            val nextMode = when {
                                followSystem -> ThemeColorMode.System
                                isDark -> ThemeColorMode.Dark
                                else -> ThemeColorMode.Light
                            }
                            onThemeConfigChange(themeConfig.copy(colorMode = nextMode))
                        },
                    )
                }
            }

            item(key = "color_title") {
                SmallTitle(
                    text = stringResource(R.string.theme_group_color),
                    modifier = Modifier.semantics { heading() },
                )
            }
            groupedCardItems(
                keyPrefix = "theme_color",
                items = listOf(
                    CardItem("monet") {
                        SwitchPreference(
                            title = stringResource(R.string.theme_monet_title),
                            checked = themeConfig.useMonet,
                            onCheckedChange = { checked ->
                                onThemeConfigChange(themeConfig.copy(useMonet = checked))
                            },
                        )
                        CapturedAnimatedVisibility(
                            visible = themeConfig.useMonet,
                            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                        ) {
                            Column {
                                GlassDropdownPreference(
                                    title = stringResource(R.string.theme_palette_title),
                                    backdrop = pageBackdrop,
                                    items = paletteItems,
                                    selectedIndex = selectedPaletteIndex,
                                    onSelectedIndexChange = { index ->
                                        onThemeConfigChange(themeConfig.copy(paletteStyle = paletteStyles[index]))
                                    },
                                )
                                GlassDropdownPreference(
                                    title = stringResource(R.string.theme_accent_title),
                                    backdrop = pageBackdrop,
                                    items = accentItems,
                                    selectedIndex = selectedAccentIndex,
                                    onSelectedIndexChange = { index ->
                                        onThemeConfigChange(themeConfig.copy(accentColor = accentOptions[index]))
                                    },
                                )
                                SwitchPreference(
                                    title = stringResource(R.string.theme_pure_black_title),
                                    checked = themeConfig.pureBlack,
                                    onCheckedChange = { checked ->
                                        onThemeConfigChange(themeConfig.copy(pureBlack = checked))
                                    },
                                )
                            }
                        }
                    },
                ),
            )

            item(key = "effect_title") {
                SmallTitle(
                    text = stringResource(R.string.theme_group_effect),
                    modifier = Modifier.semantics { heading() },
                )
            }
            groupedCardItems(
                keyPrefix = "theme_effect",
                items = listOf(
                    CardItem("blur") {
                        SwitchPreference(
                            title = stringResource(R.string.theme_blur_title),
                            summary = if (isBlurSupported) null else stringResource(R.string.theme_blur_unsupported),
                            checked = themeConfig.blurEnabled && isBlurSupported,
                            enabled = isBlurSupported,
                            onCheckedChange = { checked ->
                                onThemeConfigChange(themeConfig.copy(blurEnabled = checked))
                            },
                        )
                    },
                ),
            )

            item(key = "theme_bottom_spacer") {
                Spacer(
                    Modifier
                        .height(24.dp)
                        .navigationBarsPadding(),
                )
            }
        }
    }
}

@Composable
private fun ThemeModePreview(
    title: String,
    dark: Boolean,
    wide: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.semantics(mergeDescendants = true) {
            role = Role.RadioButton
            selected = isSelected
        },
        cornerRadius = 26.dp,
        insideMargin = PaddingValues(vertical = 6.dp),
        colors = CardDefaults.defaultColors(color = Color.Transparent),
        onClick = onClick,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .squircleBorder(
                    width = 3.dp,
                    color = if (isSelected) MiuixTheme.colorScheme.primary else Color.Transparent,
                    cornerRadius = 26.dp,
                )
                .padding(6.dp),
        ) {
            ThemeModeIllustration(dark = dark, wide = wide)
        }
        Text(
            text = title,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            color = if (isSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceSecondary,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ThemeModeIllustration(
    dark: Boolean,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(if (wide) 2f else 1f)
            .squircleClip(20.dp),
    ) {
        drawRect(
            brush = Brush.verticalGradient(listOf(Color(0xFF406EFF), Color(0xFF55B9FA))),
        )
        val illustrationWidth = size.width * if (wide) 0.7f else 1f
        val start = (size.width - illustrationWidth) / 2f
        val unitX = illustrationWidth / 680f
        val unitY = size.height / 680f
        val cornerUnit = minOf(unitX, unitY)
        val panelColor = if (dark) Color.Black.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.24f)
        val lineColor = if (dark) Color.White.copy(alpha = 0.35f) else Color(0xFF285ABC).copy(alpha = 0.6f)
        for (top in listOf(148f, 356f)) {
            drawRoundRect(
                color = panelColor,
                topLeft = Offset(start + 48f * unitX, top * unitY),
                size = Size(584f * unitX, 176f * unitY),
                cornerRadius = CornerRadius(44f * cornerUnit),
            )
            for ((offset, width) in listOf(52f to 460f, 100f to 312f)) {
                drawRoundRect(
                    color = lineColor,
                    topLeft = Offset(start + 112f * unitX, (top + offset) * unitY),
                    size = Size(width * unitX, 24f * unitY),
                    cornerRadius = CornerRadius(12f * cornerUnit),
                )
            }
        }
    }
}
