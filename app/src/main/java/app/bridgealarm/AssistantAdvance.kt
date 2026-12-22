package app.bridgealarm

import java.util.Locale

/**
 * Preserve the target clock while moving just the alert. A plain "15 minutes earlier" still edits
 * the draft's clock, as it did before separate advances were available.
 */
internal object AssistantAdvance {
    private val value = AssistantDuration.quantity
    private val unit =
        "(?:" +
            AssistantDuration.hourUnit +
            "|" +
            AssistantDuration.minuteUnit +
            """|seconds?|segundos?|secs?|segs?|s)"""
    private val halfHour = Regex(AssistantDuration.halfHour)
    private val quarterHour = Regex(AssistantDuration.quarterHour)
    private val part = """(?:${halfHour.pattern}|${quarterHour.pattern}|$value\s*$unit)"""
    private val component = Regex("""($value)\s*($unit)""")
    // Match both ways a keyboard can encode an acute accent without rewriting the user's text.
    private const val advanceNoun = "(?:anticipaci|antelaci)(?:ó|o\u0301?)n"
    private val clause =
        Regex(
            """\b(?:with\s+|con\s+)?($part(?:\s*,?\s*(?:(?:y|and)\s+)?$part){0,2})\s+(early|in advance|de $advanceNoun|antes(?!\s+de))\b""",
            RegexOption.IGNORE_CASE,
        )
    private val clear = Regex("""\b(on time|sin $advanceNoun)\b""", RegexOption.IGNORE_CASE)
    private val target =
        Regex(
            """\b(at|a las?|noon|midnight|mediod(?:í|i\u0301?)a|medianoche)\b|\d""",
            RegexOption.IGNORE_CASE,
        )

    fun startsClause(text: String) = clause.find(text.trimStart())?.range?.first == 0

    data class Request(val text: String, val seconds: Int?)

    fun read(input: String): Request? {
        // A quoted name keeps its words: "45 seconds early" inside it asks for nothing.
        val command = AssistantClock.maskQuoted(input)
        val pieces = clause.findAll(command).toList()
        val reset = clear.find(command)
        if (reset != null) {
            if (pieces.isNotEmpty()) return null
            return Request(input.mask(reset), 0)
        }
        if (pieces.isEmpty()) return Request(input, null)
        val match = pieces.singleOrNull() ?: return null
        if (AssistantDuration.hasAmountPrefix(command.substring(0, match.range.first))) return null
        val rest = input.mask(match)
        val amount =
            match.groupValues[1]
                .lowercase(Locale.ROOT)
                .replace(halfHour, "30 minutes")
                .replace(quarterHour, "15 minutes")
        val parts = component.findAll(amount).toList()
        var total = 0
        var previous = Int.MAX_VALUE
        for (part in parts) {
            val (word, unit) = part.destructured
            val count = AssistantDuration.number(word) ?: return null
            val scale =
                when (unit.first()) {
                    'h' -> 3600
                    'm' -> 60
                    else -> 1
                }
            if (scale >= previous || (previous != Int.MAX_VALUE && count > 59)) return null
            previous = scale
            total += count * scale
        }
        if (
            match.groupValues[2].equals("antes", true) &&
                previous > 1 &&
                !target.containsMatchIn(command.mask(match))
        )
            return Request(input, null)
        if (parts.isEmpty() || total !in 1..MAX_ADVANCE_SECONDS) return null
        return Request(rest, total)
    }

    // Keep offsets usable for the AM / PM question even if the advance comes first.
    private fun String.mask(match: MatchResult) =
        replaceRange(match.range, " ".repeat(match.value.length))
}
