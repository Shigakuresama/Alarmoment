package app.bridgealarm

import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * "Every 8 hours from 7 am" is three daily alarms: 7:00, 15:00 and 23:00. Daily alarms can only hold
 * a pattern that repeats each day, so the hours must divide the day, or the request must say when to
 * stop ("every 2 hours from 9 to 5"). Anything else is asked again, never guessed.
 */
internal object AssistantSeries {
    private val interval =
        Regex(
            """\b(?:every|each|cada)\s+(${AssistantDuration.quantity})[\s-]*${AssistantDuration.hourUnit}\b""",
            RegexOption.IGNORE_CASE,
        )
    private val course =
        Regex(
            """\b(?:for|por|durante)\s+(?:the next\s+|los pr[oó]ximos\s+|las pr[oó]ximas\s+)?""" +
                """${AssistantDuration.quantity}\s*(?:days?|weeks?|d[ií]as?|semanas?)\b""",
            RegexOption.IGNORE_CASE,
        )
    private val fromNow =
        Regex(
            """\b(?:from|starting(?:\s+from)?|desde|a partir de|empezando(?:\s+desde)?)\s+""" +
                """(?:right\s+)?(?:now|ahora(?:\s+mismo)?)\b""",
            RegexOption.IGNORE_CASE,
        )
    private const val time =
        """(?:\d{1,2}(?::\d{2})?(?:\s*(?:a\.?\s*m\.?|p\.?\s*m\.?)(?![\p{L}]))?""" +
            """(?:\s+(?:in the (?:morning|afternoon|evening)|at night|de la (?:mañana|tarde|noche|madrugada)|""" +
            """por la (?:mañana|tarde|noche)))?|noon|midnight|mediod[ií]a|medianoche)"""
    private val range =
        Regex(
            """(?:\b(?:from|starting(?:\s+at)?|desde|de)\s+(?:las?\s+)?)?(?<![\d:])($time)""" +
                """\s*(?:to|until|till|through|hasta|a|[-–—])\s*(?:las?\s+)?($time)(?![\d:])""",
            RegexOption.IGNORE_CASE,
        )
    private val startWords =
        Regex(
            """\b(?:from|starting(?:\s+(?:at|from))?|beginning(?:\s+at)?|""" +
                """(?:desde|a partir de|(?:empezando|comenzando)(?:\s+(?:a|desde))?)(?:\s+las?)?)\s+""",
            RegexOption.IGNORE_CASE,
        )

    fun mentions(input: String) = interval.containsMatchIn(input)

    fun read(input: String, now: ZonedDateTime, spanish: Boolean, nextEvent: Long? = null): AlarmBatch? {
        val every = interval.find(input) ?: return null
        val hours = AssistantDuration.number(every.groupValues[1].lowercase()) ?: return null
        if (hours !in 1..12) return null
        var rest = input.removeRange(every.range)
        val length = course.find(rest)
        if (length != null) rest = rest.removeRange(length.range)
        if (fromNow.containsMatchIn(rest))
            rest = fromNow.replace(rest, " ") + " at %02d:%02d".format(now.hour, now.minute)
        val span = range.find(rest)
        if (span != null) rest = rest.replaceRange(span.range, "at " + span.groupValues[1])
        rest = startWords.replace(rest, "at ")
        if (!AlarmInterpreter.statesDays(rest)) rest += " daily"

        var assumed = false
        val first =
            AlarmInterpreter.parse(rest, now, spanish, null, nextEvent)
                ?: AlarmInterpreter.choices(rest)?.let { (morning, _) ->
                    assumed = true
                    AlarmInterpreter.parse(morning, now, spanish, null, nextEvent)
                }
                ?: return null
        if (first.days == 0) return null
        val start = LocalTime.parse(first.clock)
        val offsets =
            if (span == null) {
                if (24 % hours != 0) return null
                (0 until 24 / hours).map { it * hours * 60 }
            } else {
                val end = stopTime(span.groupValues[2], start, now, spanish) ?: return null
                val minutes = (end.toSecondOfDay() - start.toSecondOfDay()).mod(86_400) / 60
                (0..minutes step hours * 60).toList()
            }
        if (offsets.size !in 2..AssistantBatch.LIMIT) return null
        val drafts =
            offsets.mapIndexed { index, offset ->
                val at = start.plusMinutes(offset.toLong())
                val task =
                    if (first.explicitTask) first.task
                    else AlarmInterpreter.usualTask(first.title, at)
                BatchDraft(
                    first.copy(clock = at.toString(), task = task, scheduledDay = 0),
                    assumed && index == 0,
                )
            }
        return AlarmBatch(drafts, course = length?.value.orEmpty())
    }

    /** "To 5" after a 9:00 start is 17:00: the first such time after the start. */
    private fun stopTime(said: String, after: LocalTime, now: ZonedDateTime, spanish: Boolean): LocalTime? {
        val query = "at $said daily"
        val readings = AlarmInterpreter.choices(query)?.toList() ?: listOf(query)
        return readings
            .mapNotNull { AlarmInterpreter.parse(it, now, spanish) }
            .map { LocalTime.parse(it.clock) }
            .minByOrNull { (it.toSecondOfDay() - after.toSecondOfDay() - 1).mod(86_400) }
    }
}
