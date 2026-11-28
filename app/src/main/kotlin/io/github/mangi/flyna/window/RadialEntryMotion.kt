package io.github.mangi.flyna.window

internal data class RadialEntryVisuals(
    val contentAlpha: Float,
    val radialProgress: Float,
    /** Multiplier for the horizontal, inward overshoot distance; may become negative. */
    val horizontalOvershoot: Float,
    val rotationDegrees: Float,
    val iconScale: Float,
    /** Angular lag (in degrees) tucked toward the bottom edge while fanning out; 0f at rest. */
    val angularOffsetDegrees: Float = 0f,
)

/**
 * 角落扇形展开曲线：从近位弧段轻盈现身，顺着弧线微错峰柔和舒展并无折角收稳。
 */
internal object RadialEntryMotion {
    const val DURATION_MILLIS = 320L
    const val SELECTION_DURATION_MILLIS = 130L
    const val HORIZONTAL_OVERSHOOT_DP = 6f
    const val SELECTION_RING_ALPHA = 64f / 255f

    private const val EXPANSION_MILLIS = 220f
    private const val REBOUND_MILLIS = 100f
    private const val MAX_STAGGER_FRACTION = 0.15f
    private const val MIN_ARC_FAN_DEGREES = 2f
    private const val MAX_ARC_FAN_DEGREES = 8f
    private const val START_RADIAL_PROGRESS = 0.72f
    private const val START_ROTATION_DEGREES = -6f
    private const val HANDOFF_ROTATION_DEGREES = 1.2f
    private const val START_ICON_SCALE = 0.84f
    private const val PEAK_ICON_SCALE = 1.016f
    private const val PEAK_OVERSHOOT_FRACTION = 0.38f

    // 展开段全通道保持 y1=0f 与 y2=1f，保证起势柔和并在交界处平滑收峰。
    private val fade = CubicMotionCurve(0.18f, 0f, 0.32f, 1f)
    private val expandRotation = CubicMotionCurve(0.20f, 0f, 0.32f, 1f)
    private val expandScale = CubicMotionCurve(0.18f, 0f, 0.28f, 1f)
    private val expandPosition = CubicMotionCurve(0.20f, 0f, 0.26f, 1f)
    private val expandArc = CubicMotionCurve(0.20f, 0f, 0.28f, 1f)
    private val expandOvershoot = CubicMotionCurve(0.20f, 0f, 0.34f, 1f)
    private val reboundRotation = CubicMotionCurve(0.26f, 0f, 0.48f, 1f)
    private val reboundScale = CubicMotionCurve(0.26f, 0f, 0.48f, 1f)
    private val reboundPosition = CubicMotionCurve(0.28f, 0f, 0.46f, 1f)
    private val selection = CubicMotionCurve(0.33f, 0f, 0.66f, 1f)

    fun sample(linearProgress: Float, angularSpanDegrees: Float = 0f): RadialEntryVisuals {
        val elapsed = linearProgress.coerceIn(0f, 1f) * DURATION_MILLIS
        val safeSpan = angularSpanDegrees.coerceAtLeast(0f)
        if (elapsed <= EXPANSION_MILLIS) {
            val progress = elapsed / EXPANSION_MILLIS
            val travel = expandPosition.sample(progress)
            val arcTravel = expandArc.sample(progress)
            val scaleRange = PEAK_ICON_SCALE - START_ICON_SCALE
            val rotationSpan = HANDOFF_ROTATION_DEGREES - START_ROTATION_DEGREES
            return RadialEntryVisuals(
                contentAlpha = fade.sample(progress),
                radialProgress = START_RADIAL_PROGRESS + (1f - START_RADIAL_PROGRESS) * travel,
                horizontalOvershoot = PEAK_OVERSHOOT_FRACTION * expandOvershoot.sample(progress),
                rotationDegrees = START_ROTATION_DEGREES + rotationSpan * expandRotation.sample(progress),
                iconScale = START_ICON_SCALE + scaleRange * expandScale.sample(progress),
                angularOffsetDegrees = safeSpan * (1f - arcTravel),
            )
        }
        val progress = (elapsed - EXPANSION_MILLIS) / REBOUND_MILLIS
        val settleScale = PEAK_ICON_SCALE - 1f
        return RadialEntryVisuals(
            contentAlpha = 1f,
            radialProgress = 1f,
            horizontalOvershoot = PEAK_OVERSHOOT_FRACTION * (1f - reboundPosition.sample(progress)),
            rotationDegrees = HANDOFF_ROTATION_DEGREES * (1f - reboundRotation.sample(progress)),
            iconScale = 1f + settleScale * (1f - reboundScale.sample(progress)),
            angularOffsetDegrees = 0f,
        )
    }

    /**
     * 按槽位（0 为最贴近底边的“更多”，向上递增）施加微错峰与圆弧角度舒展。
     */
    fun sampleItem(linearProgress: Float, slot: Int, itemCount: Int): RadialEntryVisuals {
        val clampedProgress = linearProgress.coerceIn(0f, 1f)
        val safeCount = itemCount.coerceAtLeast(1)
        val clampedSlot = slot.coerceIn(0, safeCount - 1)
        val slotFraction = if (safeCount > 1) clampedSlot.toFloat() / (safeCount - 1).toFloat() else 0f
        val delay = slotFraction * MAX_STAGGER_FRACTION
        val localProgress = ((clampedProgress - delay) / (1f - MAX_STAGGER_FRACTION)).coerceIn(0f, 1f)
        val angularSpan = MIN_ARC_FAN_DEGREES + (MAX_ARC_FAN_DEGREES - MIN_ARC_FAN_DEGREES) * slotFraction
        return sample(localProgress, angularSpan)
    }

    /** Animates ring thickness only; the selected icon retains its size. */
    fun selectionProgress(linearProgress: Float): Float = selection.sample(linearProgress)
}

/** Evaluates time-based cubic motion while preserving values outside the unit interval. */
internal class CubicMotionCurve(
    private val x1: Float,
    private val y1: Float,
    private val x2: Float,
    private val y2: Float,
) {
    fun sample(linearProgress: Float): Float {
        val x = linearProgress.coerceIn(0f, 1f)
        if (x == 0f || x == 1f) return x
        var low = 0f
        var high = 1f
        repeat(20) {
            val parameter = (low + high) * 0.5f
            if (coordinate(parameter, x1, x2) < x) {
                low = parameter
            } else {
                high = parameter
            }
        }
        // Time is bounded, but the curve's output must retain its overshoot.
        return coordinate((low + high) * 0.5f, y1, y2)
    }

    private fun coordinate(parameter: Float, first: Float, second: Float): Float {
        val remainder = 1f - parameter
        return 3f * remainder * remainder * parameter * first +
            3f * remainder * parameter * parameter * second +
            parameter * parameter * parameter
    }
}
