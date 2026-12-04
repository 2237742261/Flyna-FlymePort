package io.github.mangi.flyna.gesture

import io.github.mangi.flyna.config.ModulePreferences
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.min

/** 系统圆角在物理显示坐标中的四分之一圆近似，不包含 Android 对象。 */
internal data class CornerArc(val centerX: Float, val centerY: Float, val radius: Float) {
    val quarterArcLength: Float
        get() = (radius * (PI / 2.0)).toFloat()

    fun band(side: CornerSide, thickness: Float, arcLength: Float): CornerArcBand {
        // 圆弧填满后，剩余长度沿两端切线均分，保持触发带宽度不变。
        val halfAngle = min(PI / 4, arcLength / (2.0 * radius))
        val halfDegrees = Math.toDegrees(halfAngle).toFloat()
        return CornerArcBand(centerX, centerY, radius, (radius - thickness).coerceAtLeast(0f),
            (if (side == CornerSide.Left) 135f else 45f) - halfDegrees, halfDegrees * 2f,
            side, ((arcLength - quarterArcLength) / 2f).coerceAtLeast(0f))
    }
}

/** 预览与命中共用的弧带及切线延伸段，角度沿屏幕坐标顺时针增加。 */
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
    val bounds: CornerInputBounds
        get() = CornerInputBounds(
            left = if (side == CornerSide.Left) centerX - outerRadius else centerX - extensionLength,
            top = centerY - extensionLength,
            right = if (side == CornerSide.Left) centerX + extensionLength else centerX + outerRadius,
            bottom = centerY + outerRadius,
        )

    fun contains(x: Float, y: Float): Boolean {
        if (!x.isFinite() || !y.isFinite()) return false
        val dx = x - centerX
        val dy = y - centerY
        if (extensionLength > 0f) {
            val direction = if (side == CornerSide.Left) -1f else 1f
            val innerX = centerX + direction * innerRadius
            val outerX = centerX + direction * outerRadius
            val bottomEndX = centerX - direction * extensionLength
            if (x in minOf(innerX, outerX)..maxOf(innerX, outerX) &&
                y in (centerY - extensionLength)..centerY) return true
            if (x in minOf(centerX, bottomEndX)..maxOf(centerX, bottomEndX) &&
                y in (centerY + innerRadius)..(centerY + outerRadius)) return true
        }
        val distanceSquared = dx * dx + dy * dy
        if (distanceSquared < innerRadius * innerRadius || distanceSquared > outerRadius * outerRadius) return false
        val angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
        return angle >= startAngle && angle <= startAngle + sweepAngle
    }
}

internal data class CornerInputBounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** 角尖兜底圆相对圆角半径的比例；只覆盖按压角落的落点，不侵入侧边与底边中部。 */
private const val CORNER_TIP_RATIO = 0.6f

/** 两个实际屏幕圆角内侧的贴边触发带；所有输入入口和接收端共用此几何事实。 */
internal data class CornerTriggerRegion(
    val displayWidth: Float,
    val displayHeight: Float,
    val left: CornerArc?,
    val right: CornerArc?,
    val thickness: Float,
    val arcLength: Float,
) {
    fun detectSide(x: Float, y: Float, leftEnabled: Boolean, rightEnabled: Boolean): CornerSide? {
        if (!x.isFinite() || !y.isFinite() || x < 0f || x > displayWidth || y < 0f || y > displayHeight) return null
        if (leftEnabled && hits(CornerSide.Left, x, y)) return CornerSide.Left
        if (rightEnabled && hits(CornerSide.Right, x, y)) return CornerSide.Right
        return null
    }

    /**
     * 弧带，或角尖附近的小圆。
     *
     * 手指按在屏幕角落时落点通常在圆角外侧那块黑角里（距圆心大于半径），只认弧带就会判不中，
     * 表现为“角落里按了没反应、必须往上挪一点才呼出”。这里以角点为圆心补一个半径
     * outerRadius * [CORNER_TIP_RATIO] 的小圆兜底：只覆盖角尖本身，不向侧边中部与底边中部扩张，
     * 避免和系统侧滑返回、底部上滑手势抢地盘。
     */
    private fun hits(side: CornerSide, x: Float, y: Float): Boolean {
        val arcBand = band(side) ?: return false
        if (arcBand.contains(x, y)) return true
        val direction = if (side == CornerSide.Left) -1f else 1f
        val cornerX = arcBand.centerX + direction * arcBand.outerRadius
        val cornerY = arcBand.centerY + arcBand.outerRadius
        val reach = arcBand.outerRadius * CORNER_TIP_RATIO
        val dx = x - cornerX
        val dy = y - cornerY
        return dx * dx + dy * dy <= reach * reach
    }

    fun band(side: CornerSide, width: Float = thickness, length: Float = arcLength): CornerArcBand? {
        val arc = (if (side == CornerSide.Left) left else right) ?: return null
        return arc.band(side, width, length.coerceAtMost(maxLength(arc, side)))
    }

    private fun maxLength(arc: CornerArc, side: CornerSide): Float {
        // 两侧最多延伸到各自半屏，防止窄显示上的热区互相交叠。
        val bottomSpace = if (side == CornerSide.Left) displayWidth / 2f - arc.centerX else arc.centerX - displayWidth / 2f
        val sideSpace = arc.centerY - displayHeight / 2f
        return arc.quarterArcLength + 2f * min(bottomSpace, sideSpace).coerceAtLeast(0f)
    }

    /** 按当前显示可容纳的弧带长度限制滑块，包含两端的直线延伸段。 */
    fun maxArcLengthDp(density: Float): Int {
        val safeDensity = density.takeIf { it.isFinite() && it > 0f } ?: return ModulePreferences.MAX_CORNER_ARC_LENGTH_DP
        val maxAvailableLength = maxOf(
            left?.let { maxLength(it, CornerSide.Left) } ?: 0f,
            right?.let { maxLength(it, CornerSide.Right) } ?: 0f,
        )
        if (maxAvailableLength <= 0f) return ModulePreferences.MAX_CORNER_ARC_LENGTH_DP
        return ceil(maxAvailableLength / safeDensity).toInt().coerceIn(
            ModulePreferences.MIN_CORNER_ARC_LENGTH_DP,
            ModulePreferences.MAX_CORNER_ARC_LENGTH_DP,
        )
    }

    companion object {
        fun create(
            width: Float,
            height: Float,
            left: CornerArc?,
            right: CornerArc?,
            rangeDp: Int,
            density: Float,
            widthDp: Int = ModulePreferences.DEFAULT_CORNER_ARC_WIDTH_DP,
        ): CornerTriggerRegion {
            val safeDensity = density.takeIf { it.isFinite() && it > 0f } ?: 1f
            return CornerTriggerRegion(
                width, height, left, right, ModulePreferences.coerceCornerArcWidthDp(widthDp) * safeDensity,
                ModulePreferences.coerceCornerArcLengthDp(rangeDp) * safeDensity,
            )
        }
    }
}
