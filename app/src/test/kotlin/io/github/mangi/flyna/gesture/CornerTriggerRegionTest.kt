package io.github.mangi.flyna.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CornerTriggerRegionTest {
    private fun region(rangeDp: Int = 84, density: Float = 3.5f) =
        CornerTriggerRegion.create(1080f, 2344f, rangeDp, density)

    @Test
    fun cornerTipEdgeAndInwardStartsAllTrigger() {
        val region = region()
        // 角点本身、角内一点、沿边上滑的起点都落在同一个四分之一盘里。
        for ((x, y) in listOf(0f to 2344f, 20f to 2320f, 120f to 2300f, 60f to 2100f)) {
            assertEquals(CornerSide.Left, region.detectSide(x, y, true, true))
            assertEquals(CornerSide.Right, region.detectSide(1080f - x, y, true, true))
        }
    }

    @Test
    fun outsideRadiusOrAboveTheDiskStaysClear() {
        val region = region()
        assertNull(region.detectSide(400f, 2344f, true, true))
        assertNull(region.detectSide(540f, 2340f, true, true))
        assertNull(region.detectSide(0f, 2000f, true, true))
        assertNull(region.detectSide(-1f, 2344f, true, true))
        assertNull(region.detectSide(0f, 2400f, true, true))
    }

    @Test
    fun radiusFollowsRangeSetting() {
        val narrow = region(24)
        val wide = region(160)
        assertEquals(84f, narrow.radius, 0.01f)
        assertEquals(560f, wide.radius, 0.01f)
        assertNull(narrow.detectSide(200f, 2344f, true, true))
        assertEquals(CornerSide.Left, wide.detectSide(200f, 2344f, true, true))
    }

    @Test
    fun disabledSideDoesNotTrigger() {
        val region = region()
        assertNull(region.detectSide(20f, 2320f, false, true))
        assertNull(region.detectSide(1060f, 2320f, true, false))
    }

    @Test
    fun windowBoundsSitOnTheScreenCorners() {
        val region = region()
        val left = region.windowBounds(CornerSide.Left)
        assertEquals(0f, left.left, 0.01f)
        assertEquals(2344f - region.radius, left.top, 0.01f)
        assertEquals(region.radius, left.right, 0.01f)
        assertEquals(2344f, left.bottom, 0.01f)
        val right = region.windowBounds(CornerSide.Right)
        assertEquals(1080f - region.radius, right.left, 0.01f)
        assertEquals(1080f, right.right, 0.01f)
    }

    @Test
    fun maxRangeIsLimitedByShortSide() {
        assertEquals(155, region().maxArcLengthDp(3.5f))
    }
}
