package app.bridgealarm

import java.time.LocalTime
import java.time.ZonedDateTime

/** One alarm of a multi-alarm request. [assumedMorning] means the words gave no AM or PM. */
internal data class BatchDraft(val idea: AlarmIdea, val assumedMorning: Boolean = false) :
    java.io.Serializable

/**
 * Several drafts from one request. Nothing here is saved. [unclear] and [leftOut] hold the words
 * of clauses that did not become drafts, so the review can name them instead of dropping them.
 */
internal data class AlarmBatch(
    val drafts: List<BatchDraft>,
    val unclear: List<String> = emptyList(),
    val leftOut: List<String> = emptyList(),
    /** A course length like "for 7 days". Alarms repeat daily, so the review says it isn't set. */
    val course: String = "",
) : java.io.Serializable

/**
 * Splits "Weekdays 6:00 with math, 6:15 with QR and 6:30 with memory" into one clause per time.
 *
 * Rules:
 * - Clauses are separated by a comma, ";", "and", "y", "e", "then" or "luego". A piece without a
 *   time joins the clause before it ("a las 8 y media", "at 10 with math and memory"), or the
 *   next one when it comes first ("Weekdays, 6:00 and 6:15").
 * - In Spanish, a number after "y" or "e" that follows a time reads as minutes ("a las 7 y 15
 *   con cálculo"), so it is not split unless the rest of that piece has its own time. Say "a las
 *   7 y a las 8" for two alarms.
 * - "Half past eight" or "quarter to nine" without "at" is read as "at half past eight".
 * - Days or a date, a challenge, a label, an advance and AM/PM stated in one clause carry forward
 *   to the following clauses until another clause states its own. Clauses before the first
 *   mention take that first mention, so in "Tomorrow at 7 and 7:30 with memory" both alarms are
 *   tomorrow and both use memory.
 * - A time with no AM or PM anywhere in the request is read as morning and marked as assumed.
 * - At most [LIMIT] alarms. Extra clauses are listed in [AlarmBatch.leftOut].
 * - A request with fewer than two times is not a batch; the single-alarm assistant handles it.
 *   "Every 8 hours" is one too: [AssistantSeries] turns it into its times.
 */
internal object AssistantBatch {
    const val LIMIT = 10

    private val quoted = Regex("""["“«][^"”»]{1,70}["”»]""")
    private val separator = Regex("""[,;]|\b(?:and|y|e|then|luego)\b""", RegexOption.IGNORE_CASE)
    private val leadingMinutes =
        Regex("""^\s*[0-5]?\d\b(?!\s*(?::|a\.?\s*m|p\.?\s*m))""", RegexOption.IGNORE_CASE)
    private val spokenStart = Regex("""^(?:half past|(?:a )?quarter (?:to|past))\s""", RegexOption.IGNORE_CASE)
    private val genericTitles = setOf("My alarm", "Mi alarma")

    private class Piece(var from: Int, var to: Int, var timed: Boolean)

    fun clauses(input: String): List<String> {
        val masked = quoted.replace(input) { " ".repeat(it.value.length) }
        val cuts = separator.findAll(masked).toList()
        val result = mutableListOf<Piece>()
        var current: Piece? = null
        var start = 0
        for (index in 0..cuts.size) {
            val end = if (index < cuts.size) cuts[index].range.first else input.length
            val text = input.substring(start, end)
            val joiner = cuts.getOrNull(index - 1)?.value?.lowercase()
            val open = current
            val number = leadingMinutes.find(text)
            val minutes =
                joiner in setOf("y", "e") &&
                    open?.timed == true &&
                    number != null &&
                    !AlarmInterpreter.countsFromNow(text) &&
                    !AlarmInterpreter.mentionsTime(text.substring(number.range.last + 1))
            val timed = !minutes && AlarmInterpreter.mentionsTime(text)
            when {
                text.isBlank() -> Unit
                open == null -> current = Piece(start, end, timed)
                timed && open.timed -> {
                    result += open
                    current = Piece(start, end, true)
                }
                else -> {
                    open.to = end
                    open.timed = open.timed || timed
                }
            }
            if (index < cuts.size) start = cuts[index].range.last + 1
        }
        current?.let { result += it }
        return result
            .filter { it.timed }
            .map { input.substring(it.from, it.to).trim(' ', ',', ';', '.', '!', '?') }
            .filter { it.isNotBlank() }
    }

    private class Clause(val text: String) {
        // The single-alarm reader expects "at" before a spoken hour.
        val query = if (spokenStart.containsMatchIn(text)) "at $text" else text
        val days = AlarmInterpreter.statesDays(query)
        val period = AlarmInterpreter.statesPeriod(query)
        val advance = AssistantAdvance.read(query)?.seconds != null
        val fromNow = AlarmInterpreter.countsFromNow(query)
        var idea: AlarmIdea? = null
        var assumed = false
    }

    /** The nearest earlier clause that states it, otherwise the first later one. */
    private fun <T> List<T>.source(index: Int, states: (T) -> Boolean): T? =
        take(index).lastOrNull(states) ?: drop(index + 1).firstOrNull(states)

    fun read(
        input: String,
        now: ZonedDateTime,
        spanish: Boolean,
        nextEvent: Long? = null,
        usual: Task = Task.SIMPLE,
    ): AlarmBatch? {
        val raw = input.trim()
        if (!validText(raw, 240)) return null
        AssistantSeries.read(raw, now, spanish, nextEvent, usual)?.let { return it }
        val all = clauses(raw)
        if (all.size < 2) return null
        val clauses = all.take(LIMIT).map(::Clause)
        clauses.forEach {
            it.idea = AlarmInterpreter.parse(it.query, now, spanish, null, nextEvent, usual)
        }
        for ((index, clause) in clauses.withIndex()) {
            if (clause.idea != null) continue
            val (morning, evening) = AlarmInterpreter.choices(clause.query) ?: continue
            val source = clauses.source(index) { it.period && it.idea != null }
            val evening24 = source?.idea?.let { LocalTime.parse(it.clock).hour >= 12 } == true
            clause.idea =
                AlarmInterpreter.parse(
                    if (evening24) evening else morning,
                    now,
                    spanish,
                    null,
                    nextEvent,
                    usual,
                )
            clause.assumed = source == null && clause.idea != null
        }
        val parsed = clauses.filter { it.idea != null }
        val nowMs = now.toInstant().toEpochMilli()
        val drafts = mutableListOf<BatchDraft>()
        val unclear = mutableListOf<String>()
        for (clause in clauses) {
            val own = clause.idea
            if (own == null) {
                unclear += clause.text
                continue
            }
            val at = parsed.indexOf(clause)
            fun inherit(states: (Clause) -> Boolean) = parsed.source(at, states)?.idea
            var idea: AlarmIdea = own
            val days = if (clause.days || clause.fromNow) null else inherit { it.days && !it.fromNow }
            if (days != null) idea = idea.copy(days = days.days, scheduledDay = days.scheduledDay)
            val task = if (own.explicitTask) null else inherit { it.idea!!.explicitTask }
            if (task != null) idea = idea.copy(task = task.task, explicitTask = true)
            val advance = if (clause.advance) null else inherit { it.advance }
            if (advance != null) idea = idea.copy(leadSeconds = advance.leadSeconds)
            val label =
                if (own.title !in genericTitles) null
                else inherit { it.idea!!.title !in genericTitles }
            if (label != null) idea = idea.copy(title = label.title)
            if (idea.ringAt(nowMs, now.zone) <= nowMs) unclear += clause.text
            else drafts += BatchDraft(idea, clause.assumed)
        }
        if (drafts.isEmpty()) return null
        return AlarmBatch(drafts, unclear, all.drop(LIMIT))
    }
}

internal data class BatchProgress(val pending: Boolean, val result: BatchSave? = null)

internal sealed interface BatchSave {
    data class Created(val ids: List<String>) : BatchSave

    /** Nothing was created because only [room] more alarms fit. */
    data class NoRoom(val room: Int) : BatchSave

    data object Failed : BatchSave
}

/** How many more alarms fit in the phone's [MAX_PHONE_ALARMS] slots. */
internal fun batchRoom(rows: List<Alarm>, now: Long): Int {
    val queue = selectPhoneAlarms(rows, now)
    return (MAX_PHONE_ALARMS - queue.selected.size - queue.waiting.size).coerceAtLeast(0)
}
