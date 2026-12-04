package io.github.mangi.flyna.platform

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.view.Display
import io.github.mangi.flyna.gesture.CornerTriggerRegion

/**
 * 只用当前显示尺寸构造角落触发区：角点固定是 (0, h) 与 (w, h)，半径取用户设置的触发范围。
 *
 * 旧实现读 `Display.getRoundedCorner` 再沿圆角铺弧带，但该接口给的是自然方向坐标，
 * 横屏时圆心会落到屏幕外，且弧带只有 12dp 厚，按在角上必然判不中。改用角点圆盘后，
 * 横屏、竖屏、游戏、视频共用同一套几何，也不再受旋转与圆角上报差异影响。
 */
internal object DisplayCornerGeometry {
    @Suppress("DEPRECATION")
    fun read(context: Context, arcLengthDp: Int, arcWidthDp: Int): CornerTriggerRegion? {
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        val size = Point()
        display.getRealSize(size)
        if (size.x <= 0 || size.y <= 0) return null
        return CornerTriggerRegion.create(
            size.x.toFloat(), size.y.toFloat(), arcLengthDp, context.resources.displayMetrics.density, arcWidthDp,
        )
    }
}
