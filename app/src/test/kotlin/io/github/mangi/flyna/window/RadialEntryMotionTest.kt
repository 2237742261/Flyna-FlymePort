package io.github.mangi.flyna.window

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadialEntryMotionTest {
    @Test
    fun opensFromTheNearArcAndSettlesAtTheFixedGeometry() {
        val start = RadialEntryMotion.sample(0f, angularSpanDegrees = 8f)
        val end = RadialEntryMotion.sample(1f, angularSpanDegrees = 8f)

        assertEquals(0f, start.contentAlpha, 0f)
        assertEquals(0.72f, start.radialProgress, 0f)
        assertEquals(0f, start.horizontalOvershoot, 0f)
        assertEquals(-6f, start.rotationDegrees, 0f)
        assertEquals(0.84f, start.iconScale, 0f)
        assertEquals(8f, start.angularOffsetDegrees, 0f)
        assertEquals(1f, end.contentAlpha, 0f)
        assertEquals(1f, end.radialProgress, 0f)
        assertEquals(0f, end.horizontalOvershoot, 0f)
        assertEquals(0f, end.rotationDegrees, 0f)
        assertEquals(1f, end.iconScale, 0f)
        assertEquals(0f, end.angularOffsetDegrees, 0f)
    }

    @Test
    fun reachesTheExpandedPositionBeforeTheRebound() {
        val expanded = RadialEntryMotion.sample(220f / 320f, angularSpanDegrees = 8f)

        assertEquals(1f, expanded.contentAlpha, 0.0001f)
        assertEquals(1f, expanded.radialProgress, 0.0001f)
        assertEquals(0.38f, expanded.horizontalOvershoot, 0.0001f)
        assertEquals(1.2f, expanded.rotationDegrees, 0.0001f)
        assertEquals(1.016f, expanded.iconScale, 0.0001f)
        assertEquals(0f, expanded.angularOffsetDegrees, 0.0001f)
    }

    @Test
    fun expandsSmoothlyFromNearArcWithoutCornerJump() {
        var previousAlpha = 0f
        var previousRadial = 0.72f
        var previousScale = 0.84f
        for (millis in 8..72 step 8) {
            val sample = RadialEntryMotion.sample(millis / 320f, angularSpanDegrees = 6f)
            assertTrue(sample.contentAlpha in previousAlpha..0.75f)
            assertTrue(sample.radialProgress in previousRadial..0.95f)
            assertTrue(sample.iconScale in previousScale..0.985f)
            assertTrue(sample.radialProgress - previousRadial <= 0.045f)
            previousAlpha = sample.contentAlpha
            previousRadial = sample.radialProgress
            previousScale = sample.iconScale
        }
    }

    @Test
    fun settlesWithoutReversalSpikeAcrossHandoff() {
        val before = RadialEntryMotion.sample(216f / 320f, angularSpanDegrees = 6f)
        val crest = RadialEntryMotion.sample(220f / 320f, angularSpanDegrees = 6f)
        val after = RadialEntryMotion.sample(224f / 320f, angularSpanDegrees = 6f)

        assertTrue(before.horizontalOvershoot <= crest.horizontalOvershoot)
        assertTrue(after.horizontalOvershoot <= crest.horizontalOvershoot)
        assertTrue(before.rotationDegrees <= crest.rotationDegrees)
        assertTrue(after.rotationDegrees <= crest.rotationDegrees)
        assertTrue(before.iconScale <= crest.iconScale)
        assertTrue(after.iconScale <= crest.iconScale)

        for (millis in 220..320) {
            val visuals = RadialEntryMotion.sample(millis / 320f, angularSpanDegrees = 6f)
            assertEquals(1f, visuals.contentAlpha, 0.0001f)
            assertEquals(1f, visuals.radialProgress, 0.0001f)
            assertEquals(0f, visuals.angularOffsetDegrees, 0.0001f)
            assertTrue(visuals.horizontalOvershoot in 0f..0.3801f)
            assertTrue(visuals.rotationDegrees in 0f..1.2001f)
            assertTrue(visuals.iconScale in 1f..1.0161f)
        }
    }

    @Test
    fun keepsTheTwoAnimationPhasesContinuous() {
        val before = RadialEntryMotion.sample(219.999f / 320f, angularSpanDegrees = 6f)
        val after = RadialEntryMotion.sample(220.001f / 320f, angularSpanDegrees = 6f)

        assertEquals(before.contentAlpha, after.contentAlpha, 0.001f)
        assertEquals(before.radialProgress, after.radialProgress, 0.001f)
        assertEquals(before.horizontalOvershoot, after.horizontalOvershoot, 0.001f)
        assertEquals(before.rotationDegrees, after.rotationDegrees, 0.01f)
        assertEquals(before.iconScale, after.iconScale, 0.001f)
        assertEquals(before.angularOffsetDegrees, after.angularOffsetDegrees, 0.001f)
    }

    @Test
    fun staggeredItemsFanOutInOrderAndAllSettleAtFullProgress() {
        val midLower = RadialEntryMotion.sampleItem(0.25f, slot = 0, itemCount = 7)
        val midUpper = RadialEntryMotion.sampleItem(0.25f, slot = 6, itemCount = 7)
        assertTrue(midLower.radialProgress > midUpper.radialProgress)
        assertTrue(midUpper.angularOffsetDegrees > midLower.angularOffsetDegrees)

        for (slot in 0 until 7) {
            val start = RadialEntryMotion.sampleItem(0f, slot, 7)
            val settled = RadialEntryMotion.sampleItem(1f, slot, 7)
            assertEquals(0.72f, start.radialProgress, 0f)
            assertEquals(1f, settled.radialProgress, 0f)
            assertEquals(0f, settled.angularOffsetDegrees, 0f)
            assertEquals(0f, settled.rotationDegrees, 0f)
            assertEquals(1f, settled.iconScale, 0f)
        }
    }

    @Test
    fun selectionGrowsOnlyTheOuterRingWithoutOvershoot() {
        assertEquals(130L, RadialEntryMotion.SELECTION_DURATION_MILLIS)
        assertEquals(0f, RadialEntryMotion.selectionProgress(0f), 0f)
        assertEquals(1f, RadialEntryMotion.selectionProgress(1f), 0f)
        var previous = 0f
        for (step in 1..100) {
            val progress = RadialEntryMotion.selectionProgress(step / 100f)
            assertTrue(progress in previous..1f)
            previous = progress
        }
    }

    @Test
    fun clampsExternalTimeAtBothEnds() {
        assertEquals(RadialEntryMotion.sample(0f), RadialEntryMotion.sample(-1f))
        assertEquals(RadialEntryMotion.sample(1f), RadialEntryMotion.sample(2f))
        assertEquals(0f, RadialEntryMotion.selectionProgress(-1f), 0f)
        assertEquals(1f, RadialEntryMotion.selectionProgress(2f), 0f)
    }
}
