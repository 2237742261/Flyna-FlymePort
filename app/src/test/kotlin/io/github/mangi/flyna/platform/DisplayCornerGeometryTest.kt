package io.github.mangi.flyna.platform

import android.view.RoundedCorner
import android.view.Surface
import io.github.mangi.flyna.gesture.CornerArc
import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayCornerGeometryTest {
    private val radius = 137f
    private val naturalReadings = listOf(
        DisplayCornerGeometry.CornerReading(RoundedCorner.POSITION_TOP_LEFT, CornerArc(137f, 137f, radius)),
        DisplayCornerGeometry.CornerReading(RoundedCorner.POSITION_TOP_RIGHT, CornerArc(943f, 137f, radius)),
        DisplayCornerGeometry.CornerReading(RoundedCorner.POSITION_BOTTOM_RIGHT, CornerArc(943f, 2207f, radius)),
        DisplayCornerGeometry.CornerReading(RoundedCorner.POSITION_BOTTOM_LEFT, CornerArc(137f, 2207f, radius)),
    )

    private fun assertArc(expectedX: Float, expectedY: Float, expectedRadius: Float, actual: CornerArc?) {
        assertEquals(expectedX, actual!!.centerX, 0.01f)
        assertEquals(expectedY, actual.centerY, 0.01f)
        assertEquals(expectedRadius, actual.radius, 0.01f)
    }

    @Test
    fun portraitKeepsDeviceCorners() {
        val corners = DisplayCornerGeometry.resolve(1080f, 2344f, Surface.ROTATION_0, naturalReadings, 84f)
        assertArc(137f, 2207f, radius, corners.left)
        assertArc(943f, 2207f, radius, corners.right)
    }

    @Test
    fun landscapeRotatesNaturalCoordinatesIntoDisplaySpace() {
        val corners = DisplayCornerGeometry.resolve(2344f, 1080f, Surface.ROTATION_90, naturalReadings, 84f)
        // 旋转 90° 后显示左下角来自设备自然方向的右下角，右下角来自右上角。
        assertArc(137f, 943f, radius, corners.left)
        assertArc(2207f, 943f, radius, corners.right)
    }

    @Test
    fun landscapeReverseRotationUsesOppositeNaturalCorners() {
        val corners = DisplayCornerGeometry.resolve(2344f, 1080f, Surface.ROTATION_270, naturalReadings, 84f)
        assertArc(137f, 943f, radius, corners.left)
        assertArc(2207f, 943f, radius, corners.right)
    }

    @Test
    fun alreadyRotatedReadingsAreUsedDirectly() {
        val rotated = listOf(
            DisplayCornerGeometry.CornerReading(RoundedCorner.POSITION_BOTTOM_LEFT, CornerArc(137f, 943f, radius)),
            DisplayCornerGeometry.CornerReading(RoundedCorner.POSITION_BOTTOM_RIGHT, CornerArc(2207f, 943f, radius)),
        )
        val corners = DisplayCornerGeometry.resolve(2344f, 1080f, Surface.ROTATION_90, rotated, 84f)
        assertArc(137f, 943f, radius, corners.left)
        assertArc(2207f, 943f, radius, corners.right)
    }

    @Test
    fun implausibleReadingsFallBackToCornerArcs() {
        val odd = listOf(
            DisplayCornerGeometry.CornerReading(RoundedCorner.POSITION_TOP_LEFT, CornerArc(10f, 10f, radius)),
        )
        val corners = DisplayCornerGeometry.resolve(2344f, 1080f, Surface.ROTATION_90, odd, 84f)
        assertArc(radius, 1080f - radius, radius, corners.left)
        assertArc(2344f - radius, 1080f - radius, radius, corners.right)
    }

    @Test
    fun fallbackRadiusIsUsedWhenNoRadiusReported() {
        val odd = listOf(
            DisplayCornerGeometry.CornerReading(RoundedCorner.POSITION_TOP_LEFT, CornerArc(10f, 10f, 0f)),
        )
        val corners = DisplayCornerGeometry.resolve(1080f, 2344f, Surface.ROTATION_0, odd, 84f)
        assertArc(84f, 2344f - 84f, 84f, corners.left)
        assertArc(1080f - 84f, 2344f - 84f, 84f, corners.right)
    }
}
