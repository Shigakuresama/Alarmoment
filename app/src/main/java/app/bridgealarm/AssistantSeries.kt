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
    private const val spanishHours = "una|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce"
    private const val hourWords =
        """(?<![\p{L}])(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|""" +
            """$spanishHours)(?![\p{L}])"""
    private const val beforeHour = """(?:(?:half past|(?:a )?quarter (?:to|past))\s+)?"""
    // The minutes AssistantClock reads after a spoken hour.
    private const val afterHour =
        """(?:\s+(?:thirty|fifteen|forty[\s-]five|oh\s+(?:one|two|three|four|five|six|seven|eight|nine)|""" +
            """y\s+(?:media|cuarto|quince|treinta)|menos\s+cuarto|en punto)(?![\p{L}])|\s*o['’]?clock)?"""
    private const val time =
        """(?:$beforeHour(?:\d{1,2}(?::\d{2})?|$hourWords)$afterHour""" +
            """(?:\s*(?:a\.?\s*m\.?|p\.?\s*m\.?)(?![\p{L}]))?""" +
            """(?:\s+(?:in the (?:morning|afternoon|evening)|at night|de la (?:mañana|tarde|noche|madrugada)|""" +
            """por la (?:mañana|tarde|noche)))?|noon|midnight|mediod[ií]a|medianoche)"""
    private val range =
        Regex(
            """(\b(?:from|starting(?:\s+at)?|desde|de)\s+(?:las?\s+)?)?(?<![\d:])($time)""" +
                """\s*(?:to|until|till|through|hasta|al(?![\p{L}])|a|[-–—])\s*""" +
                """(?:(?:around|about|approximately|roughly|eso de|como)\s+)?(?:las?\s+)?($time)(?![\d:])""" +
                // "1 to 8 glasses" is an amount.
                """(?!\s*(?:glass(?:es)?|cups?|pills?|tablets?|capsules?|drops?|puffs?|sets?|reps?|""" +
                """pages?|times|minutes?|mins?|seconds?|ml|oz|vasos?|tazas?|pastillas?|tabletas?|""" +
                """c[aá]psulas?|gotas?|series|p[aá]ginas?|veces|minutos?|segundos?)(?![\p{L}]))""",
            RegexOption.IGNORE_CASE,
        )
    // Bare numbers are a range of hours only when the words or the times say so.
    private val clockMarks =
        Regex(
            """\d:\d|[ap]\.?\s*m\.?|in the|at night|de la|por la|noon|midnight|mediod|medianoche|""" +
                """half past|quarter (?:to|past)|o['’]?clock|y media|y cuarto|menos cuarto""",
            RegexOption.IGNORE_CASE,
        )
    private val startWords =
        Regex(
            """\b(?:from|starting(?:\s+(?:at|from))?|beginning(?:\s+at)?|""" +
                """(?:desde|a partir de|(?:empezando|comenzando)(?:\s+(?:a|desde))?)(?:\s+las?)?)\s+""",
            RegexOption.IGNORE_CASE,
        )

    // Holds the interval's place while the rest is read.
    private const val MARK = '\u0001'

    // A stop the range can't read. Running all day instead would be a guess.
    private val unreadStop =
        Regex(
            """\b(?:until|till|through|hasta)\b|\bto\s+(?:half past|(?:a )?quarter (?:to|past))\b""",
            RegexOption.IGNORE_CASE,
        )

    // After "from 9 to" comes the stop, unless it says what the alarm is for ("to stretch"). A stop
    // that isn't a time ("lunch", "sunset", "when I leave") is asked about.
    private val afterStart =
        Regex(
            """\b(from|starting(?:\s+at)?|desde|de)\s+(?:las?\s+)?$time\s+(to|al|a)\s+(\p{L}+)""",
            RegexOption.IGNORE_CASE,
        )
    // Not "go", "work", "wake", "finish" or "leave": "9 to go to bed" names when to stop.
    private val actions =
        ("add apply avoid be boost breathe brush build call change charge check clean control cook do drink ease eat " +
                "exercise feed fight focus get give have heal help hydrate ice improve inject keep log loosen lower " +
                "maintain make manage massage measure meditate monitor move pray practice prevent protect read recover " +
                "reduce refill relax relieve remind rest review rinse see send sip stand stay strengthen stretch study " +
                "support swallow take test track treat turn update use walk wash water write")
            .split(' ')
    private val spanishAction = Regex("""\p{L}+(?:ar|er|ir)(?:me|te|se|nos|l[aeo]s?)?""")
    // Verbs that say until when, and nouns that look like verbs.
    private val spanishStops =
        "acostarme acostarte acostarse almorzar amanecer anochecer atardecer cenar comer desayunar dormir salir".split(' ')

    // More minutes after the stop ("five twenty pm", "5 y veinte") mean the range cut it short.
    private val leftoverMinutes =
        Regex(
            """^\s*(?:(?:oh|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|""" +
                """twenty|thirty|forty|fifty)|(?:y|menos)\s+(?:cinco|diez|veinte|veinticinco|\d{1,2}))(?![\p{L}\d])""",
            RegexOption.IGNORE_CASE,
        )

    private fun namesStop(words: String) =
        afterStart.findAll(words).any { found ->
            val (opener, connector, next) = found.destructured
            val word = next.lowercase()
            when {
                connector.equals("to", ignoreCase = true) -> word !in actions
                opener.lowercase() in listOf("de", "desde") -> word in spanishStops || !spanishAction.matches(word)
                else -> false
            }
        }
    private val spanishMinutes =
        Regex("""y\s+(?:media|cuarto|quince|treinta)|menos\s+cuarto""", RegexOption.IGNORE_CASE)

    fun mentions(input: String) = interval.containsMatchIn(AssistantClock.maskQuoted(input))

    /** "Every 2 hours 9 to 5": hours right beside the interval need no "from". */
    private fun beside(text: String, found: IntRange) =
        text.substring(0, found.first).trimEnd(' ', ',', ';', ':').endsWith(MARK) ||
            text.substring(found.last + 1).trimStart(' ', ',', ';', ':').startsWith(MARK)

    // Replaces what the pattern finds outside quoted names.
    private fun Regex.replaceUnquoted(text: String, replacement: String) =
        findAll(AssistantClock.maskQuoted(text)).toList().asReversed().fold(text) { result, match ->
            result.replaceRange(match.range, replacement)
        }

    /** The words that let the single-alarm reader understand a spoken hour. */
    private fun cue(said: String) =
        if (said.substringBefore(' ').lowercase() in spanishHours.split('|') || spanishMinutes.containsMatchIn(said))
            "a las "
        else "at "

    fun read(input: String, now: ZonedDateTime, spanish: Boolean, nextEvent: Long? = null): AlarmBatch? {
        val every = interval.find(AssistantClock.maskQuoted(input)) ?: return null
        val hours = AssistantDuration.number(every.groupValues[1].lowercase()) ?: return null
        if (hours !in 1..12) return null
        var rest = input.replaceRange(every.range, MARK.toString())
        val length = course.find(AssistantClock.maskQuoted(rest))
        val courseWords = length?.let { rest.substring(it.range) }.orEmpty()
        if (length != null) rest = rest.removeRange(length.range)
        val sinceNow = fromNow.find(AssistantClock.maskQuoted(rest))
        if (sinceNow != null)
            rest = rest.replaceRange(sinceNow.range, " ") + " at %02d:%02d".format(now.hour, now.minute)
        val words = AssistantClock.maskQuoted(rest)
        val span =
            range.findAll(words).firstOrNull {
                it.groupValues[1].isNotEmpty() ||
                    clockMarks.containsMatchIn(it.value) ||
                    beside(words, it.range)
            }
        if (span == null && (unreadStop.containsMatchIn(words) || namesStop(words))) return null
        if (span != null) {
            // "Ten minutes early" after the range is an alert, not more of the stop time.
            val after = words.substring(span.range.last + 1)
            val alert = AssistantAdvance.startsClause(after)
            if (!alert && leftoverMinutes.containsMatchIn(after)) return null
            val said = span.groupValues[2]
            // The break keeps "9 thirty minutes early" from reading as 9:30.
            rest = rest.replaceRange(span.range, cue(said) + said + if (alert) ";" else "")
        }
        rest = startWords.replaceUnquoted(rest.replace(MARK, ' '), "at ")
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
                val end = stopTime(span.groupValues[3], start, now, spanish) ?: return null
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
                // A time past midnight belongs to the next day of a series limited to some days.
                val late = (start.toSecondOfDay() / 60 + offset) / 1440
                val days = ((first.days shl late) or (first.days shr (7 - late))) and 127
                BatchDraft(
                    first.copy(clock = at.toString(), days = days, task = task, scheduledDay = 0),
                    assumed && index == 0,
                )
            }
        return AlarmBatch(drafts, course = courseWords)
    }

    /** "To 5" after a 9:00 start is 17:00: the first such time after the start. */
    private fun stopTime(said: String, after: LocalTime, now: ZonedDateTime, spanish: Boolean): LocalTime? {
        val query = cue(said) + said + " daily"
        val readings = AlarmInterpreter.choices(query)?.toList() ?: listOf(query)
        return readings
            .mapNotNull { AlarmInterpreter.parse(it, now, spanish) }
            .map { LocalTime.parse(it.clock) }
            .minByOrNull { (it.toSecondOfDay() - after.toSecondOfDay() - 1).mod(86_400) }
    }
}
