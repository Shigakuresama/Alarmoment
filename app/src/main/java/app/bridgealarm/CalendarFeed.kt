package app.bridgealarm

import android.content.*
import android.database.Cursor
import android.provider.CalendarContract as C
import android.provider.CalendarContract.Calendars as Calendars
import android.provider.CalendarContract.Events as E
import android.provider.CalendarContract.Instances as I

// The device test inserts this one synthetic calendar on an empty emulator. Keep the
// normal Google identifier unchanged for every existing account and upgrade.
internal fun calendarIdentity(
    type: String,
    account: String,
    name: String,
    preview: Boolean,
): String? =
    when {
        type == "com.google" -> digest("google\u0000$account\u0000$name")
        preview &&
            type == C.ACCOUNT_TYPE_LOCAL &&
            account == "studio@example.invalid" &&
            name == account -> digest("bridge\u0000studio-sample")
        type.isNotBlank() && account.isNotBlank() && name.isNotBlank() ->
            digest("provider\u0000$type\u0000$account\u0000$name")
        else -> null
    }

/** The calendars on this phone and how many rows had no usable identity. */
data class CalendarInventory(
    val choices: List<CalendarChoice>,
    val skipped: Int = 0,
)

/** One row per calendar identity. An ambiguous set of copies is listed but never read. */
internal fun resolveCopies(copies: List<CalendarChoice>): CalendarChoice {
    val synced = copies.filter { it.sync }
    val visible = synced.filter { it.visible }
    val extra = copies.size - 1
    val current = synced.singleOrNull() ?: visible.singleOrNull()
    if (current != null)
        return current.copy(syncState = CalendarSyncState.SYNCED, duplicateCopies = extra)
    return copies
        .first()
        .copy(
            sync = false,
            syncState =
                if (synced.isEmpty()) CalendarSyncState.SYNC_OFF
                else CalendarSyncState.AMBIGUOUS_COPIES,
            duplicateCopies = extra,
        )
}

interface InventoryFeed : Feed {
    fun inventory(): CalendarInventory
}

interface Feed {
    fun choices(): List<CalendarChoice>

    fun read(calendar: CalendarChoice, now: Long, previous: List<Alarm>): CalendarScan
}

// The Android provider is the only event source. All projections are read-only.
class CalendarFeed(private val resolver: ContentResolver) : InventoryFeed {
    private fun Cursor.str(key: String) =
        getColumnIndex(key).let { if (it < 0) "" else getString(it).orEmpty() }

    private fun Cursor.num(key: String) =
        getColumnIndex(key).let { if (it < 0 || isNull(it)) 0L else getLong(it) }

    override fun choices(): List<CalendarChoice> = inventory().choices

    override fun inventory(): CalendarInventory {
        val columns =
            arrayOf(
                Calendars._ID,
                Calendars.ACCOUNT_NAME,
                Calendars.ACCOUNT_TYPE,
                Calendars.NAME,
                Calendars.OWNER_ACCOUNT,
                Calendars.CALENDAR_DISPLAY_NAME,
                Calendars.SYNC_EVENTS,
                Calendars.VISIBLE,
            )
        fun query(fields: Array<String>) =
            checkNotNull(resolver.query(Calendars.CONTENT_URI, fields, null, null, null))
        fun optional(fields: Array<String>) =
            try {
                query(fields)
            } catch (e: RuntimeException) {
                if (e !is IllegalArgumentException && e !is android.database.sqlite.SQLiteException &&
                    e !is SecurityException) throw e
                null
            }
        // Some providers expose only one of the two optional columns.
        val cursor = optional(columns + Calendars.IS_PRIMARY + Calendars.CALENDAR_COLOR)
            ?: optional(columns + Calendars.IS_PRIMARY)
            ?: optional(columns + Calendars.CALENDAR_COLOR)
            ?: query(columns)
        var skipped = 0
        val raw = buildList {
            cursor.use { c ->
                while (c.moveToNext()) with(c) {
                    val type = str(Calendars.ACCOUNT_TYPE)
                    val account = str(Calendars.ACCOUNT_NAME)
                    val local = num(Calendars._ID)
                    val name = str(Calendars.NAME).ifBlank { str(Calendars.OWNER_ACCOUNT) }
                    val identity =
                        if (account.isBlank() || name.isBlank()) null
                        else calendarIdentity(type, account, name, BuildConfig.DEBUG)
                    if (identity == null) {
                        skipped++
                        continue
                    }
                    val label = str(Calendars.CALENDAR_DISPLAY_NAME).ifBlank { name }
                    add(
                        CalendarChoice(
                            identity,
                            local,
                            label,
                            account,
                            num(Calendars.SYNC_EVENTS) == 1L || type == C.ACCOUNT_TYPE_LOCAL,
                            num(Calendars.IS_PRIMARY) == 1L || account.equals(name, true),
                            num(Calendars.VISIBLE) == 1L,
                            // Google is the only adapter that we request a sync from.
                            deviceOnly = type != "com.google",
                            calendarColor = try {
                                str(Calendars.CALENDAR_COLOR).toLongOrNull()
                                    ?.takeIf { it in Int.MIN_VALUE.toLong()..0xffffffffL }
                                    ?.toInt()
                            } catch (_: RuntimeException) {
                                null
                            },
                            accountTypeBucket =
                                when (type) {
                                    "com.google" -> AccountTypeBucket.GOOGLE
                                    C.ACCOUNT_TYPE_LOCAL -> AccountTypeBucket.LOCAL
                                    else -> AccountTypeBucket.OTHER
                                },
                            birthdays =
                                isBirthdayCalendar(label, name, str(Calendars.OWNER_ACCOUNT)),
                        ),
                    )
                }
            }
        }
        // During sync an obsolete local copy can coexist briefly with the active copy.
        // Do not rebind a connection to a different account or to a display name.
        val choices =
            raw.groupBy { it.id }
                .values
                .map(::resolveCopies)
                .sortedWith(
                    compareBy<CalendarChoice> { !it.name.equals("Alarmas Reto", true) }
                        .thenBy { it.name.lowercase() },
                )
        return CalendarInventory(choices, skipped)
    }

    private data class Event(
        val local: Long,
        val uid: String,
        val parent: Long,
        val parentUid: String,
        val original: Long,
        val recurrence: CalendarSeries?,
        val title: String,
        val start: Long,
        val allDay: Boolean,
        val cancelled: Boolean,
        val declined: Boolean,
        val transfer: String,
        val end: Long,
    ) {
        val recurring
            get() = recurrence != null

        val series
            get() = recurrence?.signature.orEmpty()

        val excluded
            get() = cancelled || declined
    }

    override fun read(calendar: CalendarChoice, now: Long, previous: List<Alarm>): CalendarScan {
        val base =
            arrayOf(
                E._ID,
                E._SYNC_ID,
                E.ORIGINAL_ID,
                E.ORIGINAL_INSTANCE_TIME,
                E.RRULE,
                E.RDATE,
                E.EXDATE,
                E.EVENT_TIMEZONE,
                E.TITLE,
                E.DTSTART,
                E.ALL_DAY,
                E.STATUS,
                E.DELETED,
                E.SELF_ATTENDEE_STATUS,
                E.DTEND,
                E.DURATION,
            )
        val filter = E.CALENDAR_ID + "=?"
        val args = arrayOf(calendar.local.toString())
        var reduced = false
        fun query(cols: Array<String>) =
            checkNotNull(resolver.query(E.CONTENT_URI, cols, filter, args, null))
        val cursor =
            try {
                query(base + arrayOf(E.ORIGINAL_SYNC_ID, E.EXRULE, E.UID_2445))
            } catch (e: RuntimeException) {
                if (e !is IllegalArgumentException && e !is android.database.sqlite.SQLiteException)
                    throw e
                reduced = true
                query(base)
            }
        val rows = linkedMapOf<Long, Event>()
        cursor.use { c ->
            val expected = c.count
            while (c.moveToNext()) with(c) {
                val id = num(E._ID)
                val start = num(E.DTSTART)
                val recurrence =
                    if (str(E.RRULE).isNotEmpty() || str(E.RDATE).isNotEmpty())
                        CalendarSeries(
                            start,
                            str(E.RRULE),
                            str(E.RDATE),
                            str(E.EXDATE),
                            str(E.EXRULE),
                            str(E.EVENT_TIMEZONE),
                        )
                    else null
                val remote = str(E._SYNC_ID)
                val iCal = str(E.UID_2445)
                rows[id] =
                    Event(
                        id,
                        remote.ifBlank { "local:$id" },
                        num(E.ORIGINAL_ID),
                        str(E.ORIGINAL_SYNC_ID),
                        num(E.ORIGINAL_INSTANCE_TIME),
                        recurrence,
                        TitleWords.displayTitle(str(E.TITLE)).ifBlank {
                            tr("Untitled event", "Evento sin título")
                        },
                        start,
                        num(E.ALL_DAY) != 0L,
                        num(E.DELETED) != 0L || num(E.STATUS).toInt() == E.STATUS_CANCELED,
                        num(E.SELF_ATTENDEE_STATUS).toInt() == C.Attendees.ATTENDEE_STATUS_DECLINED,
                        if (iCal.isBlank()) "" else digest(iCal),
                        num(E.DTEND).takeIf { it > start }
                            ?: durationEnd(start, str(E.DURATION)).takeIf { it > start }
                            ?: 0L,
                    )
            }
            check(rows.size == expected)
        }
        val out = linkedMapOf<EventKey, Occurrence>()
        val byUid =
            rows.values
                .groupBy { it.uid }
                .mapValues { (_, copies) ->
                    copies.maxWith(compareBy<Event> { !it.cancelled }.thenBy { it.local })
                }
        val known = previous.groupBy { it.event }
        val keys = rows.mapValues { digest(it.value.uid) }
        fun emit(e: Event, start: Long, instanceEnd: Long = 0L) {
            // A move may leave a cancelled shadow row next to a live row with the same
            // Google ID. Prefer the live copy, regardless of cursor order. Exceptions
            // get the last word over the original slot, including a cancelled exception.
            if (byUid[e.uid]?.local != e.local) return
            val origin = rows[e.parent]?.let { byUid[it.uid] }
            val parent = if (e.original != 0L) byUid[e.parentUid] ?: origin ?: e else e
            val slot =
                when {
                    e.original != 0L -> e.original
                    e.recurring -> start
                    else -> 0L
                }
            val resolvedEnd = instanceEnd.takeIf { it > start }
                ?: if (e.end > e.start) start + (e.end - e.start) else 0L
            val occurrence =
                Occurrence(
                    keys.getValue(parent.local),
                    slot,
                    e.title,
                    start,
                    e.excluded || parent.excluded,
                    parent.series,
                    parent.local,
                    transfer = parent.transfer,
                    allDay = e.allDay,
                    declined = e.declined || parent.declined,
                    cancelled = e.cancelled || parent.cancelled,
                    spanEnd = if (resolvedEnd > start) inclusiveEndDay(start, resolvedEnd, e.allDay) else 0L,
                )
            out[occurrence.eventKey()] = occurrence
        }
        // Today's UTC midnight may be more than 24 hours ago in a western zone.
        // Read ongoing spans for opt-in. Default emission is still day one.
        val todayUtc = calendarDayStart(now)
        fun inWindow(start: Long, allDay: Boolean) = start >= (if (allDay) todayUtc else now)
        val end = now + 45L * 86400000
        val uri =
            I.CONTENT_URI.buildUpon()
                .apply {
                    ContentUris.appendId(this, minOf(todayUtc, now - 86400000))
                    ContentUris.appendId(this, end)
                }
                .build()
        var incomplete = false
        // Read ordinary appointments directly from Events. A failure to expand a series
        // must never hide a moved, non-recurring appointment on the same calendar.
        if (rows.values.any { it.recurring })
            try {
                fun instances(columns: Array<String>) =
                    checkNotNull(resolver.query(uri, columns, filter, args, "begin ASC"))
                val instances = try {
                    instances(arrayOf(I.EVENT_ID, I.BEGIN, I.END))
                } catch (failure: RuntimeException) {
                    if (failure !is IllegalArgumentException && failure !is android.database.sqlite.SQLiteException) throw failure
                    reduced = true
                    instances(arrayOf(I.EVENT_ID, I.BEGIN))
                }
                instances
                    .use { c ->
                        val count = c.count
                        var read = 0
                        while (c.moveToNext()) {
                            read++
                            rows[c.num(I.EVENT_ID)]?.let { emit(it, c.num(I.BEGIN), c.num(I.END)) }
                        }
                        check(read == count)
                    }
            } catch (e: RuntimeException) {
                if (e is SecurityException) throw e
                out.clear()
                incomplete = true
            }
        // Never promote reconstructed dates to a complete read for sharing or rule changes.
        var keptDates = false
        if (!incomplete && !reduced && known.isNotEmpty() && out.isNotEmpty()) {
            val counts = out.values.groupingBy { it.event }.eachCount()
            val exceptions = rows.values.filter { it.original != 0L }
            val parentIds = exceptions.mapTo(hashSetOf()) { it.parent }
            val parentUids = exceptions.mapTo(hashSetOf()) { it.parentUid }
            for (master in byUid.values) {
                val recurrence = master.recurrence ?: continue
                if (
                    master.allDay ||
                        master.excluded ||
                        master.local in parentIds ||
                        master.uid in parentUids
                )
                    continue
                val key = keys.getValue(master.local)
                if (counts[key] != 1 || EventKey(key, master.start) !in out) continue
                for (date in recurrence.confirmedDates(known[key].orEmpty(), now, end)) {
                    emit(master, date)
                    keptDates = true
                }
            }
        }
        for (e in byUid.values) {
            val key = keys.getValue(e.local)
            if (e.recurring && e.excluded)
                known[key]?.forEach { a ->
                    out[a.eventKey()] =
                        Occurrence(
                            key,
                            a.slot,
                            e.title,
                            if (e.allDay) a.slot else a.start,
                            true,
                            cancelled = e.cancelled,
                            declined = e.declined,
                            allDay = e.allDay,
                        )
                }
            if (!e.recurring && (e.original != 0L || key in known || e.allDay && e.end > todayUtc || inWindow(e.start, e.allDay)))
                emit(e, e.start)
        }
        val parents = byUid.values.associateBy { keys.getValue(it.local) }
        for (a in previous) {
            val key = a.eventKey()
            if (key in out || (!a.active && a.state != State.SKIP)) continue
            val master = parents[a.event]
            if (master != null) {
                if (master.recurring && a.slot == 0L && a.repeats) {
                    out[key] = Occurrence(a.event, 0, a.title, a.start, excluded = true, cancelled = true)
                    continue
                }
                if (a.pickedMinute >= 0 && a.slot in todayUtc..end && !incomplete && !reduced) {
                    out[key] = Occurrence(a.event, a.slot, a.title, a.start, missing = true)
                    continue
                }
                if (
                    !incomplete &&
                        !reduced &&
                        master.series != a.series &&
                        a.series.isNotEmpty() &&
                        (a.slot in now..end || master.allDay && a.start in now..end)
                )
                    out[key] =
                        Occurrence(
                            a.event,
                            a.slot,
                            a.title,
                            a.start,
                            excluded = true,
                            cancelled = true,
                        )
                continue
            }
            if (a.rowId != 0L && a.event == digest("local:" + a.rowId) && a.rowId in rows) continue
            if (incomplete) continue
            out[key] =
                Occurrence(a.event, a.slot, a.title, a.start, missing = true, transfer = a.transfer)
        }
        if (out.values.any { it.missing })
            check(choices().any { it.id == calendar.id && it.sync && it.local == calendar.local })
        return CalendarScan(
            out.values.filter { it.event in known || it.allDay && it.spanEnd >= todayUtc / 86400000 || inWindow(it.start, it.allDay) },
            incomplete || keptDates,
            reduced,
        )
    }
}

internal fun inclusiveEndDay(start: Long, end: Long, allDay: Boolean): Long {
    val zone = if (allDay) java.time.ZoneOffset.UTC else java.time.ZoneId.systemDefault()
    return if (allDay) maxOf(start.localDay(zone), end.localDay(zone) - 1)
        else maxOf(start, end - 1).localDay(zone)
}

internal fun durationEnd(start: Long, duration: String): Long = runCatching {
    val trimmed = duration.trim()
    val normalized =
        if (trimmed.startsWith("P") && !trimmed.startsWith("PT") &&
            trimmed.none { it == 'D' || it == 'W' } &&
            trimmed.lastOrNull() in setOf('H', 'M', 'S')
        ) "PT" + trimmed.drop(1)
        else trimmed
    val length = if (normalized.endsWith("W")) java.time.Duration.ofDays(normalized.drop(1).dropLast(1).toLong() * 7)
        else java.time.Duration.parse(normalized)
    Math.addExact(start, length.toMillis())
}.getOrDefault(start)
