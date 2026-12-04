package io.github.mangi.flyna.gesture

import io.github.mangi.flyna.config.ModulePreferences
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.min

/**
 * 角落触发几何：以屏幕角点为圆心、用户设置的触发范围为半径的四分之一圆盘。
 *
 * 这是 FlymeFreeform 一直用的模型，好处是“按在角落”与“沿边上滑”落在同一块区域里，
 * 不需要精确压在圆角弧线上；横屏、竖屏、游戏、视频都用同一套计算，不依赖系统圆角读数。
 */
internal data class CornerArcBand(
    val centerX: Float,
    val centerY: Float,
    val outerRadius: Float,
    val innerRadius: Float,
    val startAngle: Float,
    val sweepAngle: Float,
    val side: CornerSide,
    val extensionLength: Float,
) {
    /** 角窗口的矩形范围：以角点为圆心的方形，向外裁到屏幕内。 */
    val bounds: CornerInputBounds
        get() = CornerInputBounds(
            left = if (side == CornerSide.Left) centerX else centerX - outerRadius,
            top = centerY - outerRadius,
            right = if (side == CornerSide.Left) centerX + outerRadius else centerX,
            bottom = centerY,
        )

    fun contains(x: Float, y: Float): Boolean {
        if (!x.isFinite() || !y.isFinite()) return false
        val dx = x - centerX
        val dy = y - centerY
        val distanceSquared = dx * dx + dy * dy
        if (distanceSquared > outerRadius * outerRadius) return false
        if (distanceSquared <= 0f) return true
        if (distanceSquared < innerRadius * innerRadius) return false
        val angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        return angle >= startAngle && angle <= startAngle + sweepAngle
    }
}

internal data class CornerInputBounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** 两个下方角落的触发盘；所有输入入口和接收端共用这份几何。 */
internal data class CornerTriggerRegion(
    val displayWidth: Float,
    val displayHeight: Float,
    /** 触发半径（像素），等于用户设置的触发范围。 */
    val radius: Float,
    /** 仅用于设置页预览的"带宽"，新模型没有厚度概念，保留字段以免调用方大改。 */
    val thickness: Float,
    val arcLength: Float,
) {
    fun detectSide(x: Float, y: Float, leftEnabled: Boolean, rightEnabled: Boolean): CornerSide? {
        if (!x.isFinite() || !y.isFinite() || x < 0f || x > displayWidth || y < 0f || y > displayHeight) return null
        if (leftEnabled && band(CornerSide.Left).contains(x, y)) return CornerSide.Left
        if (rightEnabled && band(CornerSide.Right).contains(x, y)) return CornerSide.Right
        return null
    }

    fun band(side: CornerSide, length: Float = arcLength): CornerArcBand {
        val safeRadius = if (length.isFinite() && length > 0f) length else radius
        return CornerArcBand(
            centerX = if (side == CornerSide.Left) 0f else displayWidth,
            centerY = displayHeight,
            outerRadius = safeRadius,
            innerRadius = 0f,
            // 屏幕坐标 y 向下：以角点为原点时，屏幕内区域在左角是第四象限（-90°~0°），
            // 右角是第三象限（-180°~-90°）。
            startAngle = if (side == CornerSide.Left) -90f else -180f,
            sweepAngle = 90f,
            side = side,
            extensionLength = 0f,
        )
    }

    fun windowBounds(side: CornerSide): CornerInputBounds = band(side).bounds

    /** 触发范围滑块的可用上限：受屏幕短边限制，避免两侧热区在窄屏上连成一片。 */
    fun maxArcLengthDp(density: Float): Int {
        val safeDensity = density.takeIf { it.isFinite() && it > 0f } ?: return ModulePreferences.MAX_CORNER_ARC_LENGTH_DP
        val available = min(displayWidth, displayHeight) * 0.5f
        if (available <= 0f) return ModulePreferences.MAX_CORNER_ARC_LENGTH_DP
        return ceil(available / safeDensity).toInt().coerceIn(
            ModulePreferences.MIN_CORNER_ARC_LENGTH_DP,
            ModulePreferences.MAX_CORNER_ARC_LENGTH_DP,
        )
    }

    companion object {
        fun create(
            width: Float,
            height: Float,
            rangeDp: Int,
            density: Float,
            widthDp: Int = ModulePreferences.DEFAULT_CORNER_ARC_WIDTH_DP,
        ): CornerTriggerRegion {
            val safeDensity = density.takeIf { it.isFinite() && it > 0f } ?: 1f
            val radius = ModulePreferences.coerceCornerArcLengthDp(rangeDp) * safeDensity
            return CornerTriggerRegion(
                displayWidth = width,
                displayHeight = height,
                radius = radius,
                thickness = ModulePreferences.coerceCornerArcWidthDp(widthDp) * safeDensity,
                arcLength = radius,
            )
        }

        /** 兼容旧签名：圆角读数与带宽不再参与判定。 */
        fun create(
            width: Float,
            height: Float,
            @Suppress("UNUSED_PARAMETER") left: Nothing?,
            @Suppress("UNUSED_PARAMETER") right: Nothing?,
            rangeDp: Int,
            density: Float,
            widthDp: Int = ModulePreferences.DEFAULT_CORNER_ARC_WIDTH_DP,
        ): CornerTriggerRegion = create(width, height, rangeDp, density, widthDp)
    }
}
