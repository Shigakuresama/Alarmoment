package app.bridgealarm

import android.content.ContentResolver
import android.content.ContentUris
import android.provider.CalendarContract as C
import android.provider.CalendarContract.Instances as I
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val PREVIEW_DAYS = 366L
internal const val PREVIEW_LIMIT = 500

/** Google's Birthdays calendar has a fixed technical name. Other providers only have a label. */
internal fun isBirthdayCalendar(label: String, name: String, owner: String): Boolean =
    listOf(name, owner).any { it.contains("#contacts@group.v.calendar.google.com", true) } ||
        label.trim().lowercase(Locale.ROOT) in setOf("birthdays", "cumpleaños")

internal enum class BirthdayState {
    /** Hidden inside Alarmoment. */
    HIDDEN,
    SYNC_OFF,
    AMBIGUOUS_COPIES,
    /** Android lists no separate Birthdays calendar. */
    NOT_LISTED,
    READY,
}

internal data class BirthdayFinding(
    val state: BirthdayState,
    val calendars: List<CalendarChoice> = emptyList(),
)

/**
 * What could explain a missing Birthdays calendar. Once one is recognized, only its own problems
 * are reported. Otherwise any hidden or unsynced calendar could be the one.
 */
internal fun birthdayFindings(
    choices: List<CalendarChoice>,
    hidden: Set<String>,
): List<BirthdayFinding> {
    val known = choices.filter { it.birthdays }
    val candidates = known.ifEmpty { choices }
    fun found(state: BirthdayState, match: (CalendarChoice) -> Boolean) =
        candidates.filter(match).takeIf { it.isNotEmpty() }?.let { BirthdayFinding(state, it) }
    val problems =
        listOfNotNull(
            found(BirthdayState.HIDDEN) { it.id in hidden },
            found(BirthdayState.SYNC_OFF) { it.syncState == CalendarSyncState.SYNC_OFF },
            found(BirthdayState.AMBIGUOUS_COPIES) {
                it.syncState == CalendarSyncState.AMBIGUOUS_COPIES
            },
        )
    return when {
        known.isEmpty() -> problems + BirthdayFinding(BirthdayState.NOT_LISTED)
        problems.isEmpty() -> listOf(BirthdayFinding(BirthdayState.READY, known))
        else -> problems
    }
}

/** One all-day date. [begin] is UTC midnight, as Android stores it. */
internal data class AllDayEntry(
    val event: Long,
    val begin: Long,
    val title: String,
    val repeats: Boolean,
    val declined: Boolean,
    val spanEnd: Long = 0,
) {
    val date: LocalDate
        get() = Instant.ofEpochMilli(begin).atZone(ZoneOffset.UTC).toLocalDate()
}

/** Every all-day entry from [fromDate] to [toDate], both included. */
internal data class AllDayPreview(
    val entries: List<AllDayEntry>,
    val fromDate: LocalDate,
    val toDate: LocalDate,
    val truncated: Boolean,
)

/**
 * [rows] in date order. When there are more than [PREVIEW_LIMIT], the range ends on the last date
 * that was read, so it never claims to cover dates it did not reach.
 */
internal fun allDayPreview(rows: Sequence<AllDayEntry>, todayUtc: Long): AllDayPreview {
    val from = Instant.ofEpochMilli(todayUtc).atZone(ZoneOffset.UTC).toLocalDate()
    val end = from.plusDays(PREVIEW_DAYS)
    // Include a live span for explicit opt-in only.
    val read = rows.filter { it.date in from..end || it.spanEnd >= from.toEpochDay() && it.date < from }.take(PREVIEW_LIMIT + 1).toList()
    val entries = read.take(PREVIEW_LIMIT)
    val truncated = read.size > PREVIEW_LIMIT
    return AllDayPreview(entries, from, if (truncated) entries.last().date else end, truncated)
}

/** When this date would ring under [source], or null while its all-day events are off. */
internal fun AllDayEntry.ringAt(source: Source, now: Long, zone: ZoneId): Long? {
    if (source.allDayMinutes !in 0..1439 || declined) return null
    val start =
        Occurrence("", 0L, title, begin, allDay = true).forCalendarTime(source.allDayMinutes, zone)
    return CalendarTiming.alertAt(start.start, source.leadSeconds, now)
}

/** The same date in the regular reading, which only reaches 45 days ahead. */
internal fun AllDayEntry.loadedIn(report: CalendarReport?, zone: ZoneId): Occurrence? =
    report?.upcoming?.firstOrNull {
        it.allDay && it.rowId == event && Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate() == date
    }

/** Reads one calendar the person chose. It never writes, schedules or changes a rule. */
internal class BirthdayDiscovery(private val resolver: ContentResolver) {
    suspend fun preview(calendar: CalendarChoice, now: Long): AllDayPreview =
        // Expanding a year of repeats is slow. One at a time.
        gate.withLock { withContext(Dispatchers.IO) { read(calendar, now) } }

    private fun read(calendar: CalendarChoice, now: Long): AllDayPreview {
        val today = calendarDayStart(now)
        val uri =
            I.CONTENT_URI.buildUpon()
                .apply {
                    ContentUris.appendId(this, today)
                    ContentUris.appendId(this, today + PREVIEW_DAYS * 86_400_000L)
                }
                .build()
        val base = arrayOf(I.EVENT_ID, I.BEGIN, I.TITLE, I.RRULE, I.SELF_ATTENDEE_STATUS)
        fun query(columns: Array<String>) = checkNotNull(resolver.query(uri, columns, SELECTION,
            arrayOf(calendar.local.toString()), I.BEGIN + " ASC"))
        val cursor = try {
            query(base + I.END)
        } catch (failure: RuntimeException) {
            if (failure !is IllegalArgumentException && failure !is android.database.sqlite.SQLiteException) throw failure
            query(base)
        }
        return cursor.use { c ->
            val rows =
                generateSequence { if (c.moveToNext()) c else null }
                    .map {
                        AllDayEntry(
                            it.getLong(0),
                            it.getLong(1),
                            TitleWords.displayTitle(it.getString(2).orEmpty()).ifBlank {
                                tr("Untitled event", "Evento sin título")
                            },
                            !it.getString(3).isNullOrEmpty(),
                            it.getInt(4) == C.Attendees.ATTENDEE_STATUS_DECLINED,
                            if (it.columnCount > 5) inclusiveEndDay(it.getLong(1), it.getLong(5), true) else 0L,
                        )
                    }
            allDayPreview(rows, today)
        }
    }

    internal companion object {
        private val gate = Mutex()

        // Many providers leave the status empty. In SQL an empty value is never "not cancelled".
        const val SELECTION =
            I.CALENDAR_ID +
                " = ? AND " +
                I.ALL_DAY +
                " = 1 AND " +
                C.Events.DELETED +
                " = 0 AND (" +
                I.STATUS +
                " IS NULL OR " +
                I.STATUS +
                " != " +
                C.Events.STATUS_CANCELED +
                ")"
    }
}
