package io.github.mangi.flyna.window

import android.content.res.Configuration
import android.graphics.Color

/** 扇形及回退面板的原生绘制配色；“更多”数值取自同模式下 ColorOS 17 工具栏溢出按钮的实机测量。 */
internal data class RadialOverlayColors(
    val isDark: Boolean,
    val iconShadeAlpha: Float,
    val morePlateTop: Int,
    val morePlateBottom: Int,
    val moreRim: Int,
    /** true = 整圈纯色描边（深色）；false = 上下渐隐的半圈（浅色）。 */
    val moreRimSolid: Boolean,
    val moreDot: Int,
    val moreShadow: Int,
    val moreShadowSpreadFraction: Float,
    val moreShadowOffsetFraction: Float,
    val panelSurface: Int,
    val panelLabel: Int,
) {
    companion object {
        private val Light = RadialOverlayColors(
            isDark = false,
            iconShadeAlpha = 0f,
            morePlateTop = 0xFFF7F7F8.toInt(),
            morePlateBottom = 0xFFF7F7F8.toInt(),
            moreRim = Color.WHITE,
            moreRimSolid = false,
            moreDot = 0xFF181818.toInt(),
            moreShadow = Color.argb(13, 0, 0, 0),
            moreShadowSpreadFraction = 0.25f,
            moreShadowOffsetFraction = 0.03f,
            panelSurface = Color.argb(253, 248, 248, 250),
            panelLabel = 0xFF232326.toInt(),
        )

        // 深色下按钮外沿是向下的浅色微光而不是阴影；应用图标压暗以免在黑色遮罩上刺眼。
        private val Dark = RadialOverlayColors(
            isDark = true,
            iconShadeAlpha = 0x1F / 255f,
            morePlateTop = 0xFF1F1F1F.toInt(),
            morePlateBottom = 0xFF282828.toInt(),
            moreRim = Color.argb(120, 150, 150, 156),
            moreRimSolid = true,
            moreDot = 0xFFE9E9E9.toInt(),
            moreShadow = Color.TRANSPARENT,
            moreShadowSpreadFraction = 0f,
            moreShadowOffsetFraction = 0.06f,
            panelSurface = Color.argb(253, 36, 36, 39),
            panelLabel = 0xFFF2F2F4.toInt(),
        )

        fun resolve(configuration: Configuration): RadialOverlayColors {
            val dark = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            return if (dark) Dark else Light
        }
    }
}
