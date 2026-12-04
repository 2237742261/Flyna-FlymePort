package io.github.mangi.flyna.gesture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CornerVisualGateTest {
    private val config = CornerGestureConfig(
        CornerTriggerRegion.create(1000f, 2000f, 84, 1f),
        8f, 8f, true, true,
    )

    @Test
    fun eligibleDownImmediatelyDefersUntilPhysicalTerminal() {
        val gate = CornerVisualGate()
        gate.down(16f, 1984f, config)
        repeat(5) { assertTrue(gate.defersMoves) }
        gate.finish()
        assertFalse(gate.defersMoves)
    }

    @Test
    fun inputOwnerFailureReleasesPredictionWithoutRearming() {
        val gate = CornerVisualGate()
        gate.down(16f, 1984f, config)
        gate.releaseUnclaimed()
        repeat(5) { assertFalse(gate.defersMoves) }
        gate.down(984f, 1984f, config)
        assertTrue(gate.defersMoves)
    }

    @Test
    fun interiorAndBottomCenterDoNotDeferNativeMovement() {
        val gate = CornerVisualGate()
        // 角盘内现在归 Flyna；底边中部与向上远离角点处仍不延迟原生手势。
        for ((x, y) in listOf(500f to 1999f, 1f to 1900f, 0f to 1800f)) {
            gate.down(x, y, config)
            assertFalse(gate.defersMoves)
        }
    }
}
