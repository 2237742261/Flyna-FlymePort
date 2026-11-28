package io.github.mangi.flyna.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalBlurEnabled = staticCompositionLocalOf { true }
internal val LocalTopAppBarBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
internal val LocalPageBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
internal val LocalTopAppBarTitleAlpha = staticCompositionLocalOf<() -> Float> { { 1f } }
internal val LocalTopAppBarCenterObstructionStart = compositionLocalOf { Dp.Unspecified }
internal val LocalTopBarStartInset = staticCompositionLocalOf<() -> Dp> { { 0.dp } }

@Composable
internal fun rememberBlurBackdrop(enabled: Boolean = LocalBlurEnabled.current): LayerBackdrop? {
    if (!enabled || !isRuntimeShaderSupported()) return null
    return rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
}

internal fun Modifier.captureBackdrop(backdrop: LayerBackdrop?): Modifier =
    if (backdrop == null) this else layerBackdrop(backdrop)

/** 为页面整体提供 [LocalPageBackdrop]，使弹窗与底抽屉采样含顶底栏的完整画面，同时隔离弹层宿主避免自采样。 */
@Composable
internal fun PageBackdropBox(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (LocalPageBackdrop.current != null) {
        Box(modifier = modifier) {
            content()
        }
        return
    }
    val pageBackdrop = rememberBlurBackdrop()
    CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop) {
        Box(
            modifier = modifier.captureBackdrop(pageBackdrop),
        ) {
            content()
        }
    }
}

@Composable
internal fun TopBarBackdropProvider(
    backdrop: LayerBackdrop?,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalTopAppBarBackdrop provides backdrop, content = content)
}
