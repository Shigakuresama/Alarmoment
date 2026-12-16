package app.bridgealarm

/** Shorter than one day so "daily at 7" still has a single unambiguous target day. */
internal const val MAX_ADVANCE_SECONDS = 24 * 60 * 60 - 1

internal fun advanceSeconds(hours: String, minutes: String, seconds: String): Int? {
    fun field(text: String, max: Int): Int? =
        if (text.isEmpty()) 0
        else
            text.toIntOrNull()?.takeIf {
                text.length <= 2 && text.all { c -> c in '0'..'9' } && it in 0..max
            }
    val h = field(hours, 23) ?: return null
    val m = field(minutes, 59) ?: return null
    val s = field(seconds, 59) ?: return null
    return h * 3600 + m * 60 + s
}

internal fun advanceLabel(seconds: Int): String = buildList {
    if (seconds >= 3600) add("${seconds / 3600} h")
    if (seconds / 60 % 60 != 0) add("${seconds / 60 % 60} min")
    if (seconds % 60 != 0 || seconds == 0) add("${seconds % 60} s")
}
    .joinToString(" ")

internal fun earlyLabel(seconds: Int): String {
    val amount = advanceLabel(seconds)
    return tr("$amount early", "$amount antes")
}

internal val Alarm.advanceMillis
    get() = leadSeconds * 1_000L

/** [at] is always when the phone should ring. [Alarm.start] remains the chosen target time. */
internal fun Alarm.rearmedAt(at: Long) =
    copy(
        start = at + advanceMillis,
        fire = at,
        snoozes = 0,
        state = State.DETECTED,
        armed = 0,
    )
