package app.bridgealarm

/** Player gain only. Android continues to own the alarm channel and its volume limit. */
internal class AlarmRamp
private constructor(
    private val start: Float,
    private val totalMillis: Long,
    private val elapsedMillis: Long,
) {
    val remainingMillis
        get() = totalMillis - elapsedMillis

    // A slow import or a failed decoder can move the alarm to a new player mid-rise.
    fun after(millis: Long): AlarmRamp? =
        when {
            millis <= 0 -> this
            millis >= remainingMillis -> null
            else -> AlarmRamp(start, totalMillis, elapsedMillis + millis)
        }

    // Sample a gentle quadratic rise. The player interpolates between these points natively.
    fun gain(fraction: Float): Float {
        val t = (elapsedMillis + fraction.coerceIn(0f, 1f) * remainingMillis) / totalMillis
        return start + (1f - start) * t * t
    }

    companion object {
        val starts = listOf(1, 5, 10, 20)
        val durations = listOf(0, 10, 15, 30, 60, 90, 120, 180)

        fun from(seconds: Int, startPercent: Int, elapsedMillis: Long = 0): AlarmRamp? {
            if (seconds <= 0) return null
            val duration = seconds.coerceAtMost(durations.last()) * 1_000L
            val elapsed = elapsedMillis.coerceAtLeast(0L)
            if (elapsed >= duration) return null
            return AlarmRamp(startPercent.coerceIn(1, 20) / 100f, duration, elapsed)
        }
    }
}
