package app.bridgealarm

/** Durations have an explicit direction so numbers in a label cannot shift an alarm. */
internal object AssistantDuration {
    private val words =
        mapOf(
            "a" to 1,
            "an" to 1,
            "one" to 1,
            "un" to 1,
            "una" to 1,
            "two" to 2,
            "dos" to 2,
            "three" to 3,
            "tres" to 3,
            "four" to 4,
            "cuatro" to 4,
            "five" to 5,
            "cinco" to 5,
            "ten" to 10,
            "diez" to 10,
            "fifteen" to 15,
            "quince" to 15,
            "twenty" to 20,
            "veinte" to 20,
            "thirty" to 30,
            "treinta" to 30,
        )

    // Only digits may touch the unit. In "7 am", "am" is not "a minute".
    val quantity = words.keys.joinToString("|", """(?:\d{1,4}|(?:""", """)(?=\s))""")

    fun number(token: String): Int? = token.toIntOrNull() ?: words[token]

    const val minuteUnit = """(?:min(?:ute|uto)?s?|m)"""
    const val hourUnit = """(?:hours?|horas?|hrs?|h)"""
    private val hour = """(?<hours>$quantity)\s*$hourUnit"""
    private val extra =
        """(?:\s*(?:(?:and|y|con)\s+)?(?:(?<extra>$quantity)\s*$minuteUnit|(?<half>a half|half|media)|(?<quarter>a quarter|cuarto|quince|fifteen)))?"""
    private val amount =
        """(?:$hour$extra|(?<minutes>$quantity)\s*$minuteUnit|half an hour|media hora|(?<short>a quarter of an hour|un cuarto de hora))"""

    val relative = Regex("""\b(?:in|en|dentro de)\s+$amount\b""")
    val adjustment =
        Regex("""\b$amount\s+(?<direction>earlier|later|antes|despues|mas temprano|mas tarde)\b""")
    val event =
        Regex(
            """\b$amount\s+(?:before (?:my |the )?next (?:event|meeting|appointment)|antes de(?:l| mi) (?:proxim[oa]|siguiente) (?:evento|reunion|cita))\b""",
        )

    val leftoverUnits = Regex("""\b(hours?|horas?|minutes?|minutos?|mins?|hrs?)\b""")

    fun minutes(match: MatchResult): Long? {
        fun count(key: String) = match.groups[key]?.value?.let(::number)?.toLong()
        val hours = count("hours")
        val minutes =
            when {
                match.groups["short"] != null -> 15L
                hours == null -> count("minutes") ?: 30L
                else -> {
                    val extra =
                        when {
                            match.groups["half"] != null -> 30L
                            match.groups["quarter"] != null -> 15L
                            else -> count("extra") ?: 0L
                        }
                    if (extra > 59) return null
                    hours * 60 + extra
                }
            }
        return minutes.takeIf { it in 1..10080 }
    }
}
