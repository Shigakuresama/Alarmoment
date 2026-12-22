package app.bridgealarm

import java.util.Locale

/** Expand only clock phrases introduced by a time cue. Leave names and durations untouched. */
internal object AssistantClock {
    private val es = "una dos tres cuatro cinco seis siete ocho nueve diez once doce".split(" ")
    private val en = "one two three four five six seven eight nine ten eleven twelve".split(" ")

    private fun hours(words: List<String>) = "(" + words.joinToString("|") + """|\d{1,2})"""

    private val quoted = Regex("""["“«]([^"”»]{1,70})["”»]""")

    /** A quoted name is not part of the request. Spaces keep every other character where it was. */
    fun maskQuoted(input: String) = quoted.replace(input) { " ".repeat(it.value.length) }
    private val spanishMinutes = es.take(9).joinToString("|")
    private val englishMinutes = en.take(9).joinToString("|")

    private val spanish =
        Regex(
            """\b((?:a|para|sobre) las?)\s+""" +
                hours(es) +
                """(?:\s+(y media|y cuarto|y quince|y treinta|menos cuarto|en punto|y (?:$spanishMinutes)))?\b(?![:\d])""",
            RegexOption.IGNORE_CASE,
        )
    private val english =
        Regex(
            """\b(at)\s+(?:(half past|(?:a )?quarter (?:to|past))\s+)?""" +
                hours(en) +
                """(?:\s+(thirty|fifteen|forty[- ]five|oh (?:$englishMinutes)|o['’]clock))?\b(?![:\d])""",
            RegexOption.IGNORE_CASE,
        )

    // Keep the original string for follow-up questions. A time inside a title is not a
    // clock, date, challenge or lead time. Spaces keep each code-unit offset intact.
    data class Wording(
        val text: String,
        val spoken: Boolean,
        val quarterToTwelve: Boolean = false,
    ) {
        val title = quoted.find(text)?.groupValues?.get(1)
        val command = maskQuoted(text)
    }

    fun expand(typed: String): Wording? {
        val input = AssistantSubject.withoutCount(typed)
        val original = Wording(input, false)
        val candidates =
            (spanish.findAll(original.command) + english.findAll(original.command)).toList()
        if (candidates.isEmpty()) return original
        val match = candidates.singleOrNull() ?: return null
        val groups = match.groupValues
        val englishClock = groups[1].equals("at", ignoreCase = true)
        val number = groups[if (englishClock) 3 else 2].lowercase(Locale.ROOT)
        val words = if (englishClock) en else es
        val prefix = if (englishClock) groups[2] else ""
        val suffix = groups.last()
        if (prefix.isNotEmpty() && suffix.isNotEmpty()) return null
        val rest = original.command.substring(match.range.last + 1)
        if (AssistantDuration.hasTrailingAmount(rest) && !AssistantAdvance.startsClause(rest))
            return null
        if (prefix.isEmpty() && suffix.isEmpty() && number.first().isDigit()) return original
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
                part.startsWith("y ") || part.startsWith("oh ") ->
                    ":0" + (words.indexOf(part.substringAfter(' ')) + 1)
                else -> ""
            }
        val replaced = input.replaceRange(match.range, groups[1] + " " + at + minutes)
        return Wording(replaced, true, quarterToTwelve = before && hour == 12)
    }
}
