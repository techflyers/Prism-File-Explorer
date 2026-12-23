package com.techflyers.compose.file.explorer.screen.main.misc

/**
 * Computes density-independent gesture threshold multipliers from the user's universal
 * gesture sensitivity percentage (`25%..200%`, default `100%`).
 *
 * Lower sensitivity means a larger distance or fling velocity is required to trigger gestures.
 */
object GestureSensitivity {
    const val MIN_PERCENT = 25
    const val MAX_PERCENT = 200
    const val DEFAULT_PERCENT = 100

    const val BASE_NEW_TAB_OVERSCROLL_DP = 160f
    const val BASE_DRAWER_OPEN_DP = 104f
    const val BASE_DRAWER_VELOCITY_PX = 760f
    const val BASE_AREA_SWIPE_DP = 112f
    const val BASE_CATEGORIES_SWIPE_DP = 80f
    const val BASE_TAB_CLOSE_SWIPE_DP = 80f

    fun normalizePercent(percent: Int): Int =
        percent.coerceIn(MIN_PERCENT, MAX_PERCENT)

    fun roundPercent(value: Float): Int =
        ((value / 5f).let { kotlin.math.round(it) } * 5f).toInt().coerceIn(MIN_PERCENT, MAX_PERCENT)

    /** Multiplier applied to distance and velocity thresholds (e.g., 50% -> 2.0x, 200% -> 0.5x). */
    fun thresholdScale(percent: Int): Float =
        100f / normalizePercent(percent).toFloat()

    fun scaledDistance(base: Float, percent: Int): Float =
        base * thresholdScale(percent)

    fun scaledVelocity(baseVelocity: Float, percent: Int): Float =
        baseVelocity * thresholdScale(percent)

    /**
     * Positional fraction for `HorizontalPager` snapping, clamped so tabs stay comfortably
     * reachable at very low sensitivity and resist accidental flips at high sensitivity.
     */
    fun pagerSnapThreshold(percent: Int): Float =
        (0.65f * thresholdScale(percent)).coerceIn(0.32f, 0.90f)

    /** Minimum drag fraction required before fling velocity alone can switch tabs. */
    fun pagerMinVelocityOffset(percent: Int): Float =
        (0.25f * thresholdScale(percent)).coerceIn(0.12f, 0.60f)
}
