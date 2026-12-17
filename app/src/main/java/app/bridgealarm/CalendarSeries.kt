package app.bridgealarm

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Preserve the fingerprints already stored with calendar alarms. */
internal class CalendarSeries(
    private val start: Long,
    private val rule: String,
    private val extraDates: String,
    private val excludedDates: String,
    private val excludedRule: String,
    private val timeZone: String,
) {
    private fun signatureAt(at: Long) =
        digest("$at|$rule|$extraDates|$excludedDates|$excludedRule|$timeZone")

    val signature = signatureAt(start)

    /**
     * A time-only edit can leave Android's Instances table with just the first start. Reuse only
     * scheduled dates whose saved fingerprint proves that the first day, rule and time zone stayed
     * the same. Never generate new dates or interpret complex rules.
     */
    fun confirmedDates(previous: List<Alarm>, now: Long, end: Long): List<Long> {
        if (
            previous.isEmpty() ||
                extraDates.isNotEmpty() ||
                excludedDates.isNotEmpty() ||
                excludedRule.isNotEmpty() ||
                !simpleDaily.matches(rule)
        )
            return emptyList()

        val zone =
            try {
                ZoneId.of(timeZone)
            } catch (_: DateTimeException) {
                return emptyList()
            }
        fun local(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime()
        fun unambiguous(time: LocalDateTime): Long? =
            zone.rules.getValidOffsets(time).singleOrNull()?.let {
                time.toInstant(it).toEpochMilli()
            }

        val first = local(start)
        if (unambiguous(first) != start) return emptyList()
        val firstDay = first.toLocalDate()
        val signatures = mutableMapOf<Long, String>()
        return previous
            .mapNotNull { alarm ->
                if (
                    !alarm.active || alarm.custom || alarm.snoozes != 0 || alarm.slot != alarm.start
                )
                    return@mapNotNull null
                val old = local(alarm.slot)
                val date = old.toLocalDate()
                if (date <= firstDay) return@mapNotNull null
                // Rebuild the previous first start using this alarm's local clock time.
                // A fixed millisecond offset can be wrong across a daylight saving change.
                val anchor =
                    unambiguous(firstDay.atTime(old.toLocalTime())) ?: return@mapNotNull null
                if (signatures.getOrPut(anchor) { signatureAt(anchor) } != alarm.series)
                    return@mapNotNull null
                unambiguous(date.atTime(first.toLocalTime()))?.takeIf { it in now..end }
            }
            .distinct()
    }

    private companion object {
        val simpleDaily = Regex("FREQ=DAILY(?:;INTERVAL=1)?(?:;COUNT=[1-9][0-9]*)?")
    }
}
