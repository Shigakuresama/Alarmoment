package app.bridgealarm

import java.util.Locale

/** Expand only clock phrases introduced by a time cue. Leave names and durations untouched. */
internal object AssistantClock {
    private val es = "una dos tres cuatro cinco seis siete ocho nueve diez once doce".split(" ")
    private val en = "one two three four five six seven eight nine ten eleven twelve".split(" ")

    private fun hours(words: List<String>) = "(" + words.joinToString("|") + """|\d{1,2})"""

    private val spanish =
        Regex(
            """\b((?:a|para|sobre) las?)\s+""" +
                hours(es) +
                """(?:\s+(y media|y cuarto|y quince|y treinta|menos cuarto|en punto))?\b(?![:\d])""",
            RegexOption.IGNORE_CASE,
        )
    private val english =
        Regex(
            """\b(at)\s+(?:(half past|(?:a )?quarter (?:to|past))\s+)?""" +
                hours(en) +
                """(?:\s+(thirty|fifteen|forty[- ]five|o['’]clock))?\b(?![:\d])""",
            RegexOption.IGNORE_CASE,
        )
    private val unparsedPart =
        Regex(
            """^\s+(?:and \d|y (?:\d|veint|diez|cinco|veinte|cincuenta|cuarenta)|menos |(?:twenty|thirty|forty|fifty|ten|five|hours?|horas?|minutes?|minutos?)\b)""",
            RegexOption.IGNORE_CASE,
        )

    data class Wording(val text: String, val spoken: Boolean)

    fun expand(input: String): Wording? {
        val candidates = (spanish.findAll(input) + english.findAll(input)).toList()
        if (candidates.isEmpty()) return Wording(input, false)
        val match = candidates.singleOrNull() ?: return null
        val groups = match.groupValues
        val englishClock = groups[1].equals("at", ignoreCase = true)
        val number = groups[if (englishClock) 3 else 2].lowercase(Locale.ROOT)
        val words = if (englishClock) en else es
        val prefix = if (englishClock) groups[2] else ""
        val suffix = groups.last()
        if (prefix.isNotEmpty() && suffix.isNotEmpty()) return null
        if (unparsedPart.containsMatchIn(input.substring(match.range.last + 1))) return null
        if (prefix.isEmpty() && suffix.isEmpty() && number.first().isDigit())
            return Wording(input, false)
        val hour = number.toIntOrNull() ?: (words.indexOf(number) + 1)
        if (hour !in 1..12) return null
        val part = (prefix + suffix).lowercase(Locale.ROOT)
        val before = part == "menos cuarto" || part.endsWith("quarter to")
        val at = if (before) (hour + 10) % 12 + 1 else hour
        val minutes =
            when {
                before || part.startsWith("forty") -> ":45"
                part in setOf("half past", "y media", "y treinta", "thirty") -> ":30"
                part.endsWith("quarter past") || part in setOf("fifteen", "y cuarto", "y quince") ->
                    ":15"
                else -> ""
            }
        val replaced = input.replaceRange(match.range, groups[1] + " " + at + minutes)
        return Wording(replaced, true)
    }
}
