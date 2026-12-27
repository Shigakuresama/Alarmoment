package app.bridgealarm

import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal val sharedLeadMinutes = listOf(0, 5, 10, 15, 30, 60)

internal fun Source.sharedMinutePreset() = sharedLeadMinutes.firstOrNull { it * 60 == leadSeconds }

// Scope fingerprints to this group. Titles, matches, account names and personal phrases stay here.
fun sharedSource(group: String, source: String) = digest("source\u0000$group\u0000$source")

fun sharedEvent(group: String, key: EventKey) =
    digest("event\u0000$group\u0000${key.event}\u0000${key.slot}")

data class SharedEntry(val key: String, val at: Long)

internal const val MAX_SHARED_TIMES = 60
// The calendar is read 45 days ahead, so a daily event adds a date at the far end every day. That
// one can wait for the next look.
private const val SOON = 40L * 86_400_000L

/** The coming times of one shared calendar, as the group has them. */
internal fun AlarmGroup.sharedTimes(feed: String, now: Long): Map<String, Long> =
    events
        .filter { it.feed == feed && it.at > now }
        .associate { it.id.substringAfter('/') to it.at }

fun List<SharedEntry>.timesOnly() =
    JSONArray().also { a -> for (e in this) a.put(payload("key" to e.key, "at" to e.at)) }

/**
 * Local record of the exact rule that the person agreed to share. Changes in personal settings
 * never alter this rule. A new rule gets a separate secret reference on both sides.
 */
data class CalendarGrant(
    val group: String,
    val feed: String,
    val source: String,
    val rule: String,
    val mode: Mode,
    val prefix: String?,
    val lead: Int,
    val selected: Set<String>,
    // Group protocol 1 has minute presets. Keep the reviewed personal preference separate.
    val personalLeadSeconds: Int = lead * 60,
) {
    fun encode() =
        payload(
                "group" to group,
                "feed" to feed,
                "source" to source,
                "rule" to rule,
                "mode" to mode.name,
                "lead" to lead,
                "personalLeadSeconds" to personalLeadSeconds,
                "selected" to JSONArray(selected.toList()),
            )
            .apply {
                if (prefix != null) put("prefix", prefix)
            }

    fun differs(now: Source, alarms: List<Alarm>, report: CalendarReport? = null): Boolean =
        now.mode != mode ||
            now.leadSeconds != personalLeadSeconds ||
            (mode == Mode.PREFIX && now.prefix != prefix) ||
            (mode == Mode.SELECT &&
                (report != null || now.allDayMinutes !in 0..1439) &&
                pick(group, now, alarms, report) != selected)

    fun stillMatches(data: ViewData, reviewed: List<SharedEntry>, now: Long): Boolean {
        val current = data.sources.firstOrNull { it.id == source } ?: return false
        return !differs(current, data.alarms, data.reports[source]) && preview(data, now) == reviewed
    }

    fun overlappingTimes(g: AlarmGroup, entries: List<SharedEntry>): Int {
        val otherEvents =
            g.events.filter { it.feed.isNotEmpty() && it.feed != feed }.map { it.at }.toSet()
        return entries.count { it.at in otherEvents }
    }

    fun preview(data: ViewData, now: Long): List<SharedEntry>? {
        if (
            data.sources.none { it.id == source } ||
                !data.calendarReady ||
                data.choices.none { it.id == source && it.sync }
        )
            return null
        val report = data.reports[source] ?: return null
        if (
            report.reduced || report.seriesUnavailable || now - report.checkedAt !in -1000L..900000L
        )
            return null
        // CalendarPlanner verifies a provider rebuild before removing several appointments.
        if (data.alarms.any { it.pickedMinute < 0 && it.source == source && it.active && it.missingSince > 0L })
            return null
        val entries =
            report.upcoming
                .mapNotNull { e ->
                    if (
                        e.start <= now ||
                            e.start > now + 365L * 86400000 ||
                            e.missing ||
                            e.excluded ||
                            e.cancelled ||
                            e.declined ||
                            e.allDay
                    )
                        return@mapNotNull null
                    val key = sharedEvent(group, e.eventKey())
                    if (
                        if (mode == Mode.SELECT) key !in selected
                        else !Rules.accepts(mode, e.title, prefix)
                    )
                        return@mapNotNull null
                    SharedEntry(key, e.start)
                }
                .sortedBy { it.at }
        return entries.takeIf { it.map { item -> item.key }.distinct().size == it.size }
    }

    /** The calendar was read, and the group should hear of a time that differs. */
    fun moved(g: AlarmGroup, data: ViewData, now: Long): Boolean {
        val entries = preview(data, now)?.takeIf { it.size <= MAX_SHARED_TIMES } ?: return false
        fun Map<String, Long>.soon() = filterValues { it < now + SOON }
        return entries.associate { it.key to it.at }.soon() != g.sharedTimes(feed, now).soon()
    }

    fun connect(g: AlarmGroup, entries: List<SharedEntry>, replace: Boolean): JSONObject {
        require(group == g.id && entries.size <= MAX_SHARED_TIMES && lead in sharedLeadMinutes)
        return g.action(
            if (replace) "changeFeed" else "connect",
            "feed" to feed,
            "source" to sharedSource(group, source),
            "rule" to rule,
            "lead" to lead,
            "entries" to entries.timesOnly(),
        )
    }

    fun publish(f: SharedFeed, entries: List<SharedEntry>): JSONObject {
        require(
            f.rule == rule &&
                f.id == feed &&
                f.source == sharedSource(group, source) &&
                entries.size <= MAX_SHARED_TIMES,
        )
        return payload(
            "action" to "publish",
            "group" to group,
            "feed" to feed,
            "rule" to rule,
            "generation" to f.generation,
            "complete" to true,
            "entries" to entries.timesOnly(),
        )
    }

    companion object {
        private fun pick(
            group: String,
            s: Source,
            alarms: List<Alarm>,
            report: CalendarReport? = null,
        ): Set<String> {
            val allDayKeys =
                if (report == null) emptySet()
                else
                    buildSet {
                        report.allDayDates.forEach { add(it.eventKey()) }
                        report.upcoming.filter { it.allDay }.forEach { add(it.eventKey()) }
                    }
            return alarms
                .filter {
                    it.pickedMinute < 0 && it.source == s.id && it.custom && it.active && it.eventKey() !in allDayKeys
                }
                .map { sharedEvent(group, it.eventKey()) }
                .toSet()
        }

        fun create(
            group: String,
            s: Source,
            alarms: List<Alarm>,
            feed: String = UUID.randomUUID().toString(),
            sharedMinutes: Int = requireNotNull(s.sharedMinutePreset()),
            report: CalendarReport? = null,
        ): CalendarGrant {
            require(sharedMinutes in sharedLeadMinutes)
            return CalendarGrant(
                group,
                feed,
                s.id,
                digest(UUID.randomUUID().toString()),
                s.mode,
                s.prefix.takeIf { s.mode == Mode.PREFIX },
                sharedMinutes,
                if (s.mode == Mode.SELECT) pick(group, s, alarms, report) else emptySet(),
                s.leadSeconds,
            )
        }

        fun parse(o: JSONObject): CalendarGrant {
            val keys = o.getJSONArray("selected")
            return CalendarGrant(
                o.getString("group"),
                o.getString("feed"),
                o.getString("source"),
                o.getString("rule"),
                Mode.valueOf(o.getString("mode")),
                if (o.has("prefix")) o.getString("prefix") else null,
                o.getInt("lead"),
                List(keys.length()) { keys.getString(it) }.toSet(),
                o.optInt("personalLeadSeconds", o.getInt("lead") * 60),
            )
        }
    }
}
