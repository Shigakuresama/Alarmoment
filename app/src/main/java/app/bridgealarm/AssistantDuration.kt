package app.bridgealarm

/**
 * Durations are recognized only with a direction such as “in”, “later” or “before my next event”.
 */
internal object AssistantDuration {
    private const val quantity = """(?:\d{1,4}|an?|one|una?)"""
    private const val minuteUnit = """(?:min(?:ute|uto)?s?|m)"""
    private const val hour = """(?<hours>$quantity)\s*(?:hours?|horas?|hrs?|h)"""
    private const val extra =
        """(?:\s*(?:(?:and|y|con)\s+)?(?:(?<extra>\d{1,2})\s*$minuteUnit|(?<half>a half|half|media)))?"""
    private const val amount =
        """(?:$hour$extra|(?<minutes>$quantity)\s*$minuteUnit|half an hour|media hora)"""

    val relative = Regex("""\b(?:in|en|dentro de)\s+$amount\b""")
    val adjustment =
        Regex("""\b$amount\s+(?<direction>earlier|later|antes|despues|mas temprano|mas tarde)\b""")
    val event =
        Regex(
            """\b$amount\s+(?:before (?:my |the )?next (?:event|meeting|appointment)|antes de(?:l| mi) (?:proxim[oa]|siguiente) (?:evento|reunion|cita))\b""",
        )

    fun minutes(match: MatchResult): Long? {
        fun count(key: String) = match.groups[key]?.value?.let { it.toLongOrNull() ?: 1L }
        val hours = count("hours")
        val minutes =
            when {
                hours == null -> count("minutes") ?: 30L
                else -> {
                    val extra = if (match.groups["half"] != null) 30L else count("extra") ?: 0L
                    if (extra > 59) return null
                    hours * 60 + extra
                }
            }
        return minutes.takeIf { it in 1..10080 }
    }
}
