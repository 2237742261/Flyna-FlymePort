package io.github.mangi.flyna.ui.component

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.gesture.CornerArcBand
import io.github.mangi.flyna.gesture.CornerSide
import io.github.mangi.flyna.gesture.CornerTriggerRegion
import io.github.mangi.flyna.ui.theme.LocalAppDarkMode
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.anim.folmeSpring
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class CornerPreviewDimension {
    Length,
    Width,
}

@Stable
internal class CornerTriggerPreviewState(
    initialLengthDp: Int,
    initialWidthDp: Int,
) {
    var lengthDp by mutableFloatStateOf(initialLengthDp.toFloat())
        private set
    var widthDp by mutableFloatStateOf(initialWidthDp.toFloat())
        private set
    var activeDimension by mutableStateOf<CornerPreviewDimension?>(null)
        private set
    var isAdjustingLength by mutableStateOf(false)
        private set
    var isAdjustingWidth by mutableStateOf(false)
        private set
    var releaseGeneration by mutableIntStateOf(0)
        private set

    val isActive: Boolean
        get() = isAdjustingLength || isAdjustingWidth

    fun syncConfirmed(confirmedLengthDp: Int, confirmedWidthDp: Int) {
        if (!isAdjustingLength) lengthDp = confirmedLengthDp.toFloat()
        if (!isAdjustingWidth) widthDp = confirmedWidthDp.toFloat()
    }

    fun updateLengthPreview(draftDp: Float) {
        lengthDp = draftDp
        activeDimension = CornerPreviewDimension.Length
        isAdjustingLength = true
    }

    fun finishLengthPreview() {
        if (!isAdjustingLength) return
        isAdjustingLength = false
        if (isAdjustingWidth) {
            activeDimension = CornerPreviewDimension.Width
        } else {
            releaseGeneration++
        }
    }

    fun updateWidthPreview(draftDp: Float) {
        widthDp = draftDp
        activeDimension = CornerPreviewDimension.Width
        isAdjustingWidth = true
    }

    fun finishWidthPreview() {
        if (!isAdjustingWidth) return
        isAdjustingWidth = false
        if (isAdjustingLength) {
            activeDimension = CornerPreviewDimension.Length
        } else {
            releaseGeneration++
        }
    }

    fun dismiss() {
        isAdjustingLength = false
        isAdjustingWidth = false
        activeDimension = null
        releaseGeneration = 0
    }
}

/** 圆角环形扇区的圆弧切角几何，保证外弧贴合屏幕圆角、四角平滑相切。 */
internal data class CornerBandContour(
    val centerX: Float,
    val centerY: Float,
    val innerRadius: Float,
    val outerRadius: Float,
    val startAngle: Float,
    val sweepAngle: Float,
    val filletRadius: Float,
    val outerCornerAngleOffset: Float,
    val innerCornerAngleOffset: Float,
    val side: CornerSide,
    val extensionLength: Float,
) {
    val endAngle: Float
        get() = startAngle + sweepAngle

    val hasRoundedCorners: Boolean
        get() = filletRadius > 0f && outerCornerAngleOffset > 0f && innerCornerAngleOffset > 0f

    companion object {
        fun from(band: CornerArcBand, scale: Float, origin: Offset): CornerBandContour? {
            val outerRadius = band.outerRadius * scale
            val innerRadius = band.innerRadius * scale
            val thickness = outerRadius - innerRadius
            val sweepAngle = band.sweepAngle
            if (outerRadius <= 0f || thickness <= 0f || sweepAngle <= 0f) return null
            val centerX = origin.x + band.centerX * scale
            val centerY = origin.y + band.centerY * scale
            val midRadius = (outerRadius + innerRadius) * 0.5f
            val arcSpanPx = midRadius * Math.toRadians(sweepAngle.toDouble()).toFloat()
            val maxAlphaDeg = ((sweepAngle - 0.5f) * 0.48f).coerceAtLeast(0f)
            if (maxAlphaDeg <= 0.1f || innerRadius <= 1f) {
                return CornerBandContour(
                    centerX = centerX,
                    centerY = centerY,
                    innerRadius = innerRadius,
                    outerRadius = outerRadius,
                    startAngle = band.startAngle,
                    sweepAngle = sweepAngle,
                    filletRadius = 0f,
                    outerCornerAngleOffset = 0f,
                    innerCornerAngleOffset = 0f,
                    side = band.side,
                    extensionLength = band.extensionLength * scale,
                )
            }
            val sinMaxAlpha = sin(Math.toRadians(maxAlphaDeg.coerceAtMost(85f).toDouble())).toFloat()
            val candidateFillet =
                minOf(
                    thickness * 0.44f,
                    arcSpanPx * 0.26f,
                    innerRadius * 0.42f,
                    innerRadius * (sinMaxAlpha / (1f - sinMaxAlpha)),
                    outerRadius * (sinMaxAlpha / (1f + sinMaxAlpha)),
                )
            val outerOrbit = outerRadius - candidateFillet
            val innerOrbit = innerRadius + candidateFillet
            if (candidateFillet <= 0.5f || outerOrbit <= innerOrbit) {
                return CornerBandContour(
                    centerX = centerX,
                    centerY = centerY,
                    innerRadius = innerRadius,
                    outerRadius = outerRadius,
                    startAngle = band.startAngle,
                    sweepAngle = sweepAngle,
                    filletRadius = 0f,
                    outerCornerAngleOffset = 0f,
                    innerCornerAngleOffset = 0f,
                    side = band.side,
                    extensionLength = band.extensionLength * scale,
                )
            }
            val alphaOut =
                Math.toDegrees(asin((candidateFillet / outerOrbit).coerceIn(0f, 0.999f).toDouble())).toFloat()
            val alphaIn =
                Math.toDegrees(asin((candidateFillet / innerOrbit).coerceIn(0f, 0.999f).toDouble())).toFloat()
            return CornerBandContour(
                centerX = centerX,
                centerY = centerY,
                innerRadius = innerRadius,
                outerRadius = outerRadius,
                startAngle = band.startAngle,
                sweepAngle = sweepAngle,
                filletRadius = candidateFillet,
                outerCornerAngleOffset = alphaOut,
                innerCornerAngleOffset = alphaIn,
                side = band.side,
                extensionLength = band.extensionLength * scale,
            )
        }
    }
}

/** 只在调整时绘制，不接收输入；全部动画值在 draw 阶段读取，不驱动整个设置页重组。 */
@Composable
internal fun CornerTriggerPreview(
    state: CornerTriggerPreviewState,
    geometry: CornerTriggerRegion?,
    leftEnabled: Boolean,
    rightEnabled: Boolean,
) {
    if (geometry == null) return
    val pixelsPerDp = geometry.thickness / ModulePreferences.DEFAULT_CORNER_ARC_WIDTH_DP
    val primaryColor = MiuixTheme.colorScheme.primary
    val neutralColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val isDark = LocalAppDarkMode.current

    val visibility = remember { Animatable(0f) }
    val animatedLengthDp = remember { Animatable(state.lengthDp) }
    val animatedWidthDp = remember { Animatable(state.widthDp) }
    val activeFocus = remember { Animatable(0f) }
    val activePath = remember { Path() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                state.dismiss()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.isActive, state.releaseGeneration) {
        val animationsEnabled = ValueAnimator.areAnimatorsEnabled()
        val targetFocus = if (state.isActive) 1f else 0f

        if (state.isActive) {
            if (visibility.value <= VISIBILITY_STOP_THRESHOLD) {
                animatedLengthDp.snapTo(state.lengthDp)
                animatedWidthDp.snapTo(state.widthDp)
            }
            if (!animationsEnabled) {
                activeFocus.snapTo(targetFocus)
                visibility.snapTo(1f)
                return@LaunchedEffect
            }
            coroutineScope {
                launch {
                    visibility.animateTo(
                        targetValue = 1f,
                        animationSpec = folmeSpring(damping = ENTRY_DAMPING, response = ENTRY_RESPONSE),
                    )
                }
                launch {
                    activeFocus.animateTo(
                        targetValue = targetFocus,
                        animationSpec = folmeSpring(damping = FOCUS_DAMPING, response = FOCUS_RESPONSE),
                    )
                }
            }
        } else if (state.releaseGeneration == 0) {
            visibility.snapTo(0f)
            activeFocus.snapTo(0f)
        } else {
            delay(RELEASE_HOLD_MILLIS)
            if (!animationsEnabled) {
                activeFocus.snapTo(0f)
                visibility.snapTo(0f)
                return@LaunchedEffect
            }
            coroutineScope {
                launch {
                    activeFocus.animateTo(
                        targetValue = 0f,
                        animationSpec = folmeSpring(damping = 1f, response = EXIT_RESPONSE),
                    )
                }
                visibility.animateTo(
                    targetValue = 0f,
                    animationSpec =
                        folmeSpring(
                            damping = 1f,
                            response = EXIT_RESPONSE,
                            visibilityThreshold = VISIBILITY_STOP_THRESHOLD,
                        ),
                )
            }
        }
    }

    LaunchedEffect(state) {
        coroutineScope {
            launch {
                snapshotFlow { state.lengthDp }.collectLatest { target ->
                    if (!ValueAnimator.areAnimatorsEnabled() ||
                        state.isAdjustingLength ||
                        visibility.value <= VISIBILITY_STOP_THRESHOLD
                    ) {
                        animatedLengthDp.snapTo(target)
                    } else {
                        animatedLengthDp.animateTo(
                            targetValue = target,
                            animationSpec = folmeSpring(damping = VALUE_DAMPING, response = VALUE_RESPONSE),
                        )
                    }
                }
            }
            launch {
                snapshotFlow { state.widthDp }.collectLatest { target ->
                    if (!ValueAnimator.areAnimatorsEnabled() ||
                        state.isAdjustingWidth ||
                        visibility.value <= VISIBILITY_STOP_THRESHOLD
                    ) {
                        animatedWidthDp.snapTo(target)
                    } else {
                        animatedWidthDp.animateTo(
                            targetValue = target,
                            animationSpec = folmeSpring(damping = VALUE_DAMPING, response = VALUE_RESPONSE),
                        )
                    }
                }
            }
        }
    }

    Canvas(modifier = Modifier.fillMaxSize().clipToBounds()) {
        val currentVisibility = visibility.value.coerceIn(0f, 1f)
        if (currentVisibility <= VISIBILITY_STOP_THRESHOLD) return@Canvas

        // 全屏时为实际尺寸；自由窗等较小宿主等比缩放，不按不同轴拉伸圆角。
        val scale = minOf(size.width / geometry.displayWidth, size.height / geometry.displayHeight)
        if (!scale.isFinite() || scale <= 0f) return@Canvas
        val origin =
            Offset(
                x = (size.width - geometry.displayWidth * scale) * 0.5f,
                y = size.height - geometry.displayHeight * scale,
            )

        val currentFocus = activeFocus.value.coerceIn(0f, 1f)

        // 入场与退场时沿屏幕边缘向内轻微舒展与收拢，避免生硬闪烁。
        val radialPresence = 0.78f + 0.22f * currentVisibility
        val sweepPresence = 0.92f + 0.08f * currentVisibility
        val thicknessPx =
            (animatedWidthDp.value.coerceIn(
                ModulePreferences.MIN_CORNER_ARC_WIDTH_DP.toFloat(),
                ModulePreferences.MAX_CORNER_ARC_WIDTH_DP.toFloat(),
            ) * pixelsPerDp * radialPresence).coerceAtLeast(1f)
        val arcLengthPx =
            (animatedLengthDp.value.coerceIn(
                ModulePreferences.MIN_CORNER_ARC_LENGTH_DP.toFloat(),
                ModulePreferences.MAX_CORNER_ARC_LENGTH_DP.toFloat(),
            ) * pixelsPerDp * sweepPresence).coerceAtLeast(1f)

        drawCornerBand(
            side = CornerSide.Left,
            enabled = leftEnabled,
            activeBand = geometry.band(CornerSide.Left, thicknessPx, arcLengthPx),
            scale = scale,
            origin = origin,
            visibility = currentVisibility,
            activeFocus = currentFocus,
            primaryColor = primaryColor,
            neutralColor = neutralColor,
            isDark = isDark,
            activePath = activePath,
        )
        drawCornerBand(
            side = CornerSide.Right,
            enabled = rightEnabled,
            activeBand = geometry.band(CornerSide.Right, thicknessPx, arcLengthPx),
            scale = scale,
            origin = origin,
            visibility = currentVisibility,
            activeFocus = currentFocus,
            primaryColor = primaryColor,
            neutralColor = neutralColor,
            isDark = isDark,
            activePath = activePath,
        )
    }
}

private fun DrawScope.drawCornerBand(
    side: CornerSide,
    enabled: Boolean,
    activeBand: CornerArcBand?,
    scale: Float,
    origin: Offset,
    visibility: Float,
    activeFocus: Float,
    primaryColor: Color,
    neutralColor: Color,
    isDark: Boolean,
    activePath: Path,
) {
    if (activeBand == null) return
    val activeContour = CornerBandContour.from(activeBand, scale, origin) ?: return

    val baseTone = if (enabled) primaryColor else neutralColor
    val center = Offset(activeContour.centerX, activeContour.centerY)

    // 单层玻璃光带：靠屏幕外沿较实、向内侧柔和过渡，仅保留一道轻细边缘高光。
    populateRoundedBandPath(activePath, activeContour)
    val innerStop = (activeContour.innerRadius / activeContour.outerRadius).coerceIn(0f, 0.98f)
    val midStop = ((innerStop + 1f) * 0.5f).coerceIn(innerStop + 0.01f, 0.99f)
    val innerAlpha =
        if (enabled) {
            ((if (isDark) 0.18f else 0.13f) + 0.03f * activeFocus) * visibility
        } else {
            0.04f * visibility
        }
    val midAlpha =
        if (enabled) {
            ((if (isDark) 0.34f else 0.27f) + 0.04f * activeFocus) * visibility
        } else {
            0.08f * visibility
        }
    val outerAlpha =
        if (enabled) {
            ((if (isDark) 0.50f else 0.42f) + 0.05f * activeFocus) * visibility
        } else {
            0.12f * visibility
        }
    val arcFill = Brush.radialGradient(
        0f to Color.Transparent,
        innerStop to baseTone.copy(alpha = innerAlpha),
        midStop to baseTone.copy(alpha = midAlpha),
        1f to baseTone.copy(alpha = outerAlpha),
        center = center,
        radius = activeContour.outerRadius,
    )
    if (activeContour.extensionLength > 0f) {
        val c = activeContour
        clipRect(
            left = if (side == CornerSide.Left) c.centerX - c.outerRadius else c.centerX,
            top = c.centerY,
            right = if (side == CornerSide.Left) c.centerX else c.centerX + c.outerRadius,
            bottom = c.centerY + c.outerRadius,
        ) {
            drawPath(path = activePath, brush = arcFill)
        }
    } else {
        drawPath(path = activePath, brush = arcFill)
    }

    if (activeContour.extensionLength > 0f) {
        // 直线段按距屏幕边缘的深度渐变，与圆弧在切点保持同色。
        val c = activeContour
        val direction = if (side == CornerSide.Left) -1f else 1f
        val innerX = c.centerX + direction * c.innerRadius
        val outerX = c.centerX + direction * c.outerRadius
        val bottomEndX = c.centerX - direction * c.extensionLength
        val stops = arrayOf(
            0f to baseTone.copy(alpha = innerAlpha),
            0.5f to baseTone.copy(alpha = midAlpha),
            1f to baseTone.copy(alpha = outerAlpha),
        )
        clipPath(activePath) {
            drawRect(
                brush = Brush.linearGradient(*stops, start = Offset(innerX, c.centerY), end = Offset(outerX, c.centerY)),
                topLeft = Offset(minOf(innerX, outerX), c.centerY - c.extensionLength),
                size = Size(c.outerRadius - c.innerRadius, c.extensionLength),
            )
            drawRect(
                brush = Brush.linearGradient(
                    *stops,
                    start = Offset(c.centerX, c.centerY + c.innerRadius),
                    end = Offset(c.centerX, c.centerY + c.outerRadius),
                ),
                topLeft = Offset(minOf(c.centerX, bottomEndX), c.centerY + c.innerRadius),
                size = Size(c.extensionLength, c.outerRadius - c.innerRadius),
            )
        }
    }

    val rimAlpha = (if (enabled) (if (isDark) 0.52f else 0.44f) + 0.08f * activeFocus else 0.16f) * visibility
    drawPath(
        path = activePath,
        color = baseTone.copy(alpha = rimAlpha),
        style = Stroke(width = 0.85.dp.toPx()),
    )
}

internal fun populateRoundedBandPath(path: Path, contour: CornerBandContour) {
    path.rewind()
    if (contour.extensionLength > 0f) {
        populateExtendedBandPath(path, contour)
        return
    }
    val cx = contour.centerX
    val cy = contour.centerY
    val outerR = contour.outerRadius
    val innerR = contour.innerRadius
    val start = contour.startAngle
    val end = contour.endAngle

    if (!contour.hasRoundedCorners) {
        path.arcTo(
            rect = Rect(cx - outerR, cy - outerR, cx + outerR, cy + outerR),
            startAngleDegrees = start,
            sweepAngleDegrees = contour.sweepAngle,
            forceMoveTo = true,
        )
        path.arcTo(
            rect = Rect(cx - innerR, cy - innerR, cx + innerR, cy + innerR),
            startAngleDegrees = end,
            sweepAngleDegrees = -contour.sweepAngle,
            forceMoveTo = false,
        )
        path.close()
        return
    }

    val r = contour.filletRadius
    val alphaOut = contour.outerCornerAngleOffset
    val alphaIn = contour.innerCornerAngleOffset
    val outerOrbit = outerR - r
    val innerOrbit = innerR + r

    path.arcTo(
        rect = Rect(cx - outerR, cy - outerR, cx + outerR, cy + outerR),
        startAngleDegrees = start + alphaOut,
        sweepAngleDegrees = contour.sweepAngle - 2f * alphaOut,
        forceMoveTo = true,
    )
    val endOuterAngleRad = Math.toRadians((end - alphaOut).toDouble())
    val endOuterCx = cx + outerOrbit * cos(endOuterAngleRad).toFloat()
    val endOuterCy = cy + outerOrbit * sin(endOuterAngleRad).toFloat()
    path.arcTo(
        rect = Rect(endOuterCx - r, endOuterCy - r, endOuterCx + r, endOuterCy + r),
        startAngleDegrees = end - alphaOut,
        sweepAngleDegrees = 90f + alphaOut,
        forceMoveTo = false,
    )
    val endInnerAngleRad = Math.toRadians((end - alphaIn).toDouble())
    val endInnerCx = cx + innerOrbit * cos(endInnerAngleRad).toFloat()
    val endInnerCy = cy + innerOrbit * sin(endInnerAngleRad).toFloat()
    path.arcTo(
        rect = Rect(endInnerCx - r, endInnerCy - r, endInnerCx + r, endInnerCy + r),
        startAngleDegrees = end + 90f,
        sweepAngleDegrees = 90f - alphaIn,
        forceMoveTo = false,
    )
    path.arcTo(
        rect = Rect(cx - innerR, cy - innerR, cx + innerR, cy + innerR),
        startAngleDegrees = end - alphaIn,
        sweepAngleDegrees = -(contour.sweepAngle - 2f * alphaIn),
        forceMoveTo = false,
    )
    val startInnerAngleRad = Math.toRadians((start + alphaIn).toDouble())
    val startInnerCx = cx + innerOrbit * cos(startInnerAngleRad).toFloat()
    val startInnerCy = cy + innerOrbit * sin(startInnerAngleRad).toFloat()
    path.arcTo(
        rect = Rect(startInnerCx - r, startInnerCy - r, startInnerCx + r, startInnerCy + r),
        startAngleDegrees = start + alphaIn + 180f,
        sweepAngleDegrees = 90f - alphaIn,
        forceMoveTo = false,
    )
    val startOuterAngleRad = Math.toRadians((start + alphaOut).toDouble())
    val startOuterCx = cx + outerOrbit * cos(startOuterAngleRad).toFloat()
    val startOuterCy = cy + outerOrbit * sin(startOuterAngleRad).toFloat()
    path.arcTo(
        rect = Rect(startOuterCx - r, startOuterCy - r, startOuterCx + r, startOuterCy + r),
        startAngleDegrees = start - 90f,
        sweepAngleDegrees = 90f + alphaOut,
        forceMoveTo = false,
    )
    path.close()
}

private fun populateExtendedBandPath(path: Path, contour: CornerBandContour) {
    val cx = contour.centerX
    val cy = contour.centerY
    val outer = contour.outerRadius
    val inner = contour.innerRadius
    val extension = contour.extensionLength
    val direction = if (contour.side == CornerSide.Left) -1f else 1f
    val r = contour.filletRadius

    if (r <= 0f) {
        val sideAngle = if (contour.side == CornerSide.Left) 180f else 0f
        path.moveTo(cx + direction * outer, cy - extension)
        path.lineTo(cx + direction * outer, cy)
        path.arcTo(Rect(cx - outer, cy - outer, cx + outer, cy + outer), sideAngle, direction * 90f, false)
        path.lineTo(cx - direction * extension, cy + outer)
        path.lineTo(cx - direction * extension, cy + inner)
        path.lineTo(cx, cy + inner)
        path.arcTo(Rect(cx - inner, cy - inner, cx + inner, cy + inner), 90f, -direction * 90f, false)
        path.lineTo(cx + direction * inner, cy - extension)
        path.close()
        return
    }

    // 延伸量小于端角半径 r 时，保持端角半径 r 不变，让圆角中心沿圆弧平滑切线滑出，避免跨过直角临界点时突变成直角。
    val inset = (r - extension).coerceAtLeast(0f)
    val outerOrbit = outer - r
    val innerOrbit = inner + r
    val outerCapOffset = sqrt((outerOrbit * outerOrbit - inset * inset).coerceAtLeast(0f))
    val innerCapOffset = sqrt((innerOrbit * innerOrbit - inset * inset).coerceAtLeast(0f))
    val outerTouchAngle = Math.toDegrees(atan2(inset.toDouble(), outerCapOffset.toDouble())).toFloat()
    val innerTouchAngle = Math.toDegrees(atan2(inset.toDouble(), innerCapOffset.toDouble())).toFloat()
    val straightExtension = (extension - r).coerceAtLeast(0f)
    val sideCapY = cy - straightExtension + inset
    val bottomCapX = cx - direction * straightExtension + direction * inset

    val topOuterCx = cx + direction * outerCapOffset
    val topInnerCx = cx + direction * innerCapOffset
    val bottomOuterCy = cy + outerCapOffset
    val bottomInnerCy = cy + innerCapOffset

    if (contour.side == CornerSide.Right) {
        path.arcTo(
            rect = Rect(topOuterCx - r, sideCapY - r, topOuterCx + r, sideCapY + r),
            startAngleDegrees = 270f,
            sweepAngleDegrees = 90f + outerTouchAngle,
            forceMoveTo = true,
        )
        if (straightExtension > 0f) {
            path.lineTo(cx + outer, cy)
        }
        path.arcTo(
            rect = Rect(cx - outer, cy - outer, cx + outer, cy + outer),
            startAngleDegrees = outerTouchAngle,
            sweepAngleDegrees = 90f - 2f * outerTouchAngle,
            forceMoveTo = false,
        )
        if (straightExtension > 0f) {
            path.lineTo(bottomCapX, cy + outer)
        }
        path.arcTo(
            rect = Rect(bottomCapX - r, bottomOuterCy - r, bottomCapX + r, bottomOuterCy + r),
            startAngleDegrees = 90f - outerTouchAngle,
            sweepAngleDegrees = 90f + outerTouchAngle,
            forceMoveTo = false,
        )
        path.lineTo(cx - extension, bottomInnerCy)
        path.arcTo(
            rect = Rect(bottomCapX - r, bottomInnerCy - r, bottomCapX + r, bottomInnerCy + r),
            startAngleDegrees = 180f,
            sweepAngleDegrees = 90f - innerTouchAngle,
            forceMoveTo = false,
        )
        if (straightExtension > 0f) {
            path.lineTo(cx, cy + inner)
        }
        path.arcTo(
            rect = Rect(cx - inner, cy - inner, cx + inner, cy + inner),
            startAngleDegrees = 90f - innerTouchAngle,
            sweepAngleDegrees = -(90f - 2f * innerTouchAngle),
            forceMoveTo = false,
        )
        if (straightExtension > 0f) {
            path.lineTo(cx + inner, sideCapY)
        }
        path.arcTo(
            rect = Rect(topInnerCx - r, sideCapY - r, topInnerCx + r, sideCapY + r),
            startAngleDegrees = 180f + innerTouchAngle,
            sweepAngleDegrees = 90f - innerTouchAngle,
            forceMoveTo = false,
        )
        path.close()
    } else {
        path.arcTo(
            rect = Rect(topOuterCx - r, sideCapY - r, topOuterCx + r, sideCapY + r),
            startAngleDegrees = 270f,
            sweepAngleDegrees = -(90f + outerTouchAngle),
            forceMoveTo = true,
        )
        if (straightExtension > 0f) {
            path.lineTo(cx - outer, cy)
        }
        path.arcTo(
            rect = Rect(cx - outer, cy - outer, cx + outer, cy + outer),
            startAngleDegrees = 180f - outerTouchAngle,
            sweepAngleDegrees = -(90f - 2f * outerTouchAngle),
            forceMoveTo = false,
        )
        if (straightExtension > 0f) {
            path.lineTo(bottomCapX, cy + outer)
        }
        path.arcTo(
            rect = Rect(bottomCapX - r, bottomOuterCy - r, bottomCapX + r, bottomOuterCy + r),
            startAngleDegrees = 90f + outerTouchAngle,
            sweepAngleDegrees = -(90f + outerTouchAngle),
            forceMoveTo = false,
        )
        path.lineTo(cx + extension, bottomInnerCy)
        path.arcTo(
            rect = Rect(bottomCapX - r, bottomInnerCy - r, bottomCapX + r, bottomInnerCy + r),
            startAngleDegrees = 0f,
            sweepAngleDegrees = -(90f - innerTouchAngle),
            forceMoveTo = false,
        )
        if (straightExtension > 0f) {
            path.lineTo(cx, cy + inner)
        }
        path.arcTo(
            rect = Rect(cx - inner, cy - inner, cx + inner, cy + inner),
            startAngleDegrees = 90f + innerTouchAngle,
            sweepAngleDegrees = 90f - 2f * innerTouchAngle,
            forceMoveTo = false,
        )
        if (straightExtension > 0f) {
            path.lineTo(cx - inner, sideCapY)
        }
        path.arcTo(
            rect = Rect(topInnerCx - r, sideCapY - r, topInnerCx + r, sideCapY + r),
            startAngleDegrees = 360f - innerTouchAngle,
            sweepAngleDegrees = -(90f - innerTouchAngle),
            forceMoveTo = false,
        )
        path.close()
    }
}

private const val ENTRY_DAMPING = 0.96f
private const val ENTRY_RESPONSE = 0.12f
private const val VALUE_DAMPING = 0.96f
private const val VALUE_RESPONSE = 0.075f
private const val FOCUS_DAMPING = 0.96f
private const val FOCUS_RESPONSE = 0.12f
private const val EXIT_RESPONSE = 0.22f
private const val RELEASE_HOLD_MILLIS = 150L
private const val VISIBILITY_STOP_THRESHOLD = 0.004f
