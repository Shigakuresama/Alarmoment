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
            "six" to 6,
            "seis" to 6,
            "seven" to 7,
            "siete" to 7,
            "eight" to 8,
            "ocho" to 8,
            "nine" to 9,
            "nueve" to 9,
            "ten" to 10,
            "diez" to 10,
            "fifteen" to 15,
            "quince" to 15,
            "twenty" to 20,
            "veinte" to 20,
            "twenty five" to 25,
            "veinticinco" to 25,
            "thirty" to 30,
            "treinta" to 30,
            "thirty five" to 35,
            "treinta y cinco" to 35,
            "forty" to 40,
            "cuarenta" to 40,
            "forty five" to 45,
            "cuarenta y cinco" to 45,
            "fifty" to 50,
            "cincuenta" to 50,
            "fifty five" to 55,
            "cincuenta y cinco" to 55,
        )

    // Only digits may touch the unit. In "7 am", "am" is not "a minute".
    val quantity =
        words.keys
            .sortedByDescending { it.length }
            .joinToString("|", """(?:\d{1,4}|(?:""", """)(?=\s))""") {
                it.replace(" ", "[ -]")
            }

    fun number(token: String): Int? = token.toIntOrNull() ?: words[token.replace('-', ' ')]

    const val minuteUnit = """(?:min(?:ute|uto)?s?|m)"""
    const val hourUnit = """(?:hours?|horas?|hrs?|h)"""
    const val halfHour = "(?:half an hour|(?:a )?half hour|(?:una )?media hora)"
    const val quarterHour = "(?:a quarter of an hour|a quarter hour|un cuarto de hora)"

    // A parser must not quietly keep the smallest part of a larger spoken amount.
    // These include unsupported words so the user can clarify instead of getting a wrong time.
    private const val fragment =
        """(?:zero|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|""" +
            """fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|""" +
            """sixty|seventy|eighty|ninety|hundred|thousand|half|quarters?|oh|past|minus|cero|""" +
            """uno|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce|trece|catorce|""" +
            """quince|dieci\p{L}+|veinte|veinti\p{L}+|treinta|cuarenta|cincuenta|sesenta|setenta|""" +
            """ochenta|noventa|cien|ciento|mil|media|cuartos?|menos|hours?|horas?|minutes?|""" +
            """minutos?)"""
    private val trailingAmount =
        Regex(
            """^\s+(?:(?:and|y|plus|m[aá]s|con|with)\s+)?(?:(?:a|an|un|una)\s+)?(?:\d|$fragment\b)""",
            RegexOption.IGNORE_CASE,
        )
    private val precedingAmount =
        Regex(
            """(?:\d[.,]|[-+−]|\b$fragment(?:\s+(?:and|y|of|de))?)\s*$""",
            RegexOption.IGNORE_CASE,
        )

    fun hasTrailingAmount(suffix: String) = trailingAmount.containsMatchIn(suffix)

    fun hasAmountPrefix(prefix: String) = precedingAmount.containsMatchIn(prefix)

    private val hour = """(?<hours>$quantity)\s*$hourUnit"""
    private val extra =
        """(?:\s*(?:(?:and|y|con)\s+)?(?:(?<extra>$quantity)\s*$minuteUnit|(?<half>a half|half|media)|(?<quarter>a quarter|cuarto|quince|fifteen)))?"""
    private val amount =
        """(?:$hour$extra|(?<minutes>$quantity)\s*$minuteUnit|$halfHour|(?<short>$quarterHour))"""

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
