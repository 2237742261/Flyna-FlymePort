package io.github.mangi.flyna.platform

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.RoundedCorner
import android.view.Surface
import io.github.mangi.flyna.gesture.CornerArc
import io.github.mangi.flyna.gesture.CornerTriggerRegion

/**
 * 读取屏幕两个下方圆角，并统一到“当前旋转后的显示坐标”。
 *
 * Display.getRoundedCorner() 的 center 来自显示设备信息：部分 ROM 保留自然方向坐标（不随旋转），
 * 另一部分 ROM 给出当前方向坐标。横屏时若沿用自然方向坐标，圆角圆心会落到显示范围外或被换到别的角，
 * 贴边触发带整体错位（游戏横屏角落按不到、必须“偏上”的典型症状）。这里先判断读数是否与当前显示自洽：
 * 自洽就直接用，否则按 rotation 把自然方向坐标换算到显示坐标；仍不成立时用半径合成贴着真实角落的兜底弧。
 */
internal object DisplayCornerGeometry {
    @Suppress("DEPRECATION")
    fun read(context: Context, arcLengthDp: Int, arcWidthDp: Int): CornerTriggerRegion? {
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        val size = Point()
        display.getRealSize(size)
        if (size.x <= 0 || size.y <= 0) return null
        val width = size.x.toFloat()
        val height = size.y.toFloat()
        val rotation = display.rotation
        val quarterTurn = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        val naturalWidth = if (quarterTurn) height else width
        val naturalHeight = if (quarterTurn) width else height
        val readings = listOf(
            RoundedCorner.POSITION_TOP_LEFT,
            RoundedCorner.POSITION_TOP_RIGHT,
            RoundedCorner.POSITION_BOTTOM_LEFT,
            RoundedCorner.POSITION_BOTTOM_RIGHT,
        ).mapNotNull { position -> readCorner(display, position, naturalWidth, naturalHeight) }
        if (readings.isEmpty()) return null
        val density = context.resources.displayMetrics.density
        val corners = resolve(width, height, rotation, readings, 24f * density)
        if (corners.left == null && corners.right == null) return null
        return CornerTriggerRegion.create(
            width, height, corners.left, corners.right, arcLengthDp, density, arcWidthDp,
        )
    }

    @Suppress("DEPRECATION")
    private fun readCorner(display: Display, position: Int, naturalWidth: Float, naturalHeight: Float): CornerReading? {
        val value = display.getRoundedCorner(position) ?: return null
        if (value.radius <= 0) return null
        val center = value.center
        // 自然方向坐标允许略微越界（半径本身会占掉边缘），明显超出显示设备的读数不可信。
        if (center.x < -value.radius || center.y < -value.radius) return null
        if (center.x > naturalWidth + value.radius || center.y > naturalHeight + value.radius) return null
        return CornerReading(position, CornerArc(center.x.toFloat(), center.y.toFloat(), value.radius.toFloat()))
    }

    /** 纯几何解析：输入自然方向或已旋转的圆角读数，输出当前显示坐标里的左下、右下圆角。 */
    internal fun resolve(
        width: Float,
        height: Float,
        rotation: Int,
        readings: List<CornerReading>,
        fallbackRadius: Float,
    ): ResolvedCorners {
        fun arc(position: Int): CornerArc? = readings.firstOrNull { it.position == position }?.arc

        val rawLeft = arc(RoundedCorner.POSITION_BOTTOM_LEFT)
        val rawRight = arc(RoundedCorner.POSITION_BOTTOM_RIGHT)
        val rawTrusted = rotation == Surface.ROTATION_0 ||
            (rawLeft != null && rawRight != null && rawLeft.isBottomLeft(width, height) && rawRight.isBottomRight(width, height))

        val left: CornerArc?
        val right: CornerArc?
        if (rawTrusted) {
            left = rawLeft?.takeIf { it.inDisplay(width, height) }
            right = rawRight?.takeIf { it.inDisplay(width, height) }
        } else {
            val leftPosition: Int
            val rightPosition: Int
            when (rotation) {
                Surface.ROTATION_90 -> { leftPosition = RoundedCorner.POSITION_BOTTOM_RIGHT; rightPosition = RoundedCorner.POSITION_TOP_RIGHT }
                Surface.ROTATION_270 -> { leftPosition = RoundedCorner.POSITION_TOP_LEFT; rightPosition = RoundedCorner.POSITION_BOTTOM_LEFT }
                Surface.ROTATION_180 -> { leftPosition = RoundedCorner.POSITION_TOP_RIGHT; rightPosition = RoundedCorner.POSITION_TOP_LEFT }
                else -> { leftPosition = RoundedCorner.POSITION_BOTTOM_LEFT; rightPosition = RoundedCorner.POSITION_BOTTOM_RIGHT }
            }
            left = arc(leftPosition)?.rotate(width, height, rotation)
            right = arc(rightPosition)?.rotate(width, height, rotation)
        }

        val reportedRadius = listOfNotNull(left, right).firstOrNull { it.radius > 0f }?.radius
            ?: readings.firstOrNull { it.arc.radius > 0f }?.arc?.radius
        val fallback = fallbackRadius.takeIf { it.isFinite() && it > 0f } ?: 0f
        val safeRadius = (reportedRadius ?: fallback).takeIf { it.isFinite() && it > 0f }
            ?.coerceAtMost(minOf(width, height) * 0.24f) ?: fallback
        if (safeRadius <= 0f) return ResolvedCorners(null, null)
        val resolvedLeft = left?.takeIf { it.isBottomLeft(width, height) } ?: CornerArc(safeRadius, height - safeRadius, safeRadius)
        val resolvedRight = right?.takeIf { it.isBottomRight(width, height) } ?: CornerArc(width - safeRadius, height - safeRadius, safeRadius)
        return ResolvedCorners(resolvedLeft, resolvedRight)
    }

    internal data class CornerReading(val position: Int, val arc: CornerArc)

    internal data class ResolvedCorners(val left: CornerArc?, val right: CornerArc?)
}

private fun CornerArc.inDisplay(width: Float, height: Float): Boolean =
    centerX in 0f..width && centerY in 0f..height

private fun CornerArc.isBottomLeft(width: Float, height: Float): Boolean =
    inDisplay(width, height) && centerX <= width / 2f && centerY >= height / 2f

private fun CornerArc.isBottomRight(width: Float, height: Float): Boolean =
    inDisplay(width, height) && centerX >= width / 2f && centerY >= height / 2f

/** 把自然方向圆角坐标换算到当前旋转后的显示坐标。 */
private fun CornerArc.rotate(width: Float, height: Float, rotation: Int): CornerArc {
    val quarterTurn = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
    val naturalWidth = if (quarterTurn) height else width
    val naturalHeight = if (quarterTurn) width else height
    val x: Float
    val y: Float
    when (rotation) {
        Surface.ROTATION_90 -> { x = naturalHeight - centerY; y = centerX }
        Surface.ROTATION_180 -> { x = naturalWidth - centerX; y = naturalHeight - centerY }
        Surface.ROTATION_270 -> { x = centerY; y = naturalWidth - centerX }
        else -> { x = centerX; y = centerY }
    }
    return CornerArc(x, y, radius)
}
