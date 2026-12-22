package app.bridgealarm

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class BirthdayDiscoveryTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val now = ZonedDateTime.parse("2026-12-21T18:00:00-08:00").toInstant().toEpochMilli()
    private val today = calendarDayStart(now, zone)
    private val studio = CalendarChoice("studio", 1, "Studio", "lab@example.test", true, false)
    private val birthdays = studio.copy(id = "days", name = "Birthdays", birthdays = true)

    private fun utc(date: String) =
        LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun entry(date: String, event: Long = 9) =
        AllDayEntry(event, utc(date), "Fictitious day", true, false)

    @Test
    fun eachReasonIsReportedSeparately() {
        fun states(choices: List<CalendarChoice>, hidden: Set<String> = emptySet()) =
            birthdayFindings(choices, hidden).map { it.state }
        assertEquals(listOf(BirthdayState.NOT_LISTED), states(listOf(studio)))
        assertEquals(listOf(BirthdayState.NOT_LISTED), states(emptyList()))
        assertEquals(listOf(BirthdayState.READY), states(listOf(studio, birthdays)))
        assertEquals(listOf(BirthdayState.HIDDEN), states(listOf(studio, birthdays), setOf("days")))
        val off = birthdays.copy(sync = false, syncState = CalendarSyncState.SYNC_OFF)
        assertEquals(listOf(BirthdayState.SYNC_OFF), states(listOf(off)))
        val copies = birthdays.copy(sync = false, syncState = CalendarSyncState.AMBIGUOUS_COPIES)
        assertEquals(listOf(BirthdayState.AMBIGUOUS_COPIES), states(listOf(copies)))
        // Another hidden calendar could be the one while none is recognized.
        assertEquals(
            listOf(BirthdayState.HIDDEN, BirthdayState.NOT_LISTED),
            states(listOf(studio), setOf("studio")),
        )
    }

    @Test
    fun onlyTheCalendarsOwnNameIdentifiesIt() {
        val google = "addressbook#contacts@group.v.calendar.google.com"
        assertTrue(isBirthdayCalendar("Contactos", google, ""))
        assertTrue(isBirthdayCalendar(" Cumpleaños ", "x", "x"))
        assertFalse(isBirthdayCalendar("Studio", "studio", "lab@example.test"))
    }

    @Test
    fun copiesResolveOnlyWhenOneIsClearlyCurrent() {
        val hidden = studio.copy(local = 2, visible = false)
        val current = resolveCopies(listOf(studio.copy(local = 3), hidden))
        assertEquals(3L, current.local)
        assertEquals(CalendarSyncState.SYNCED, current.syncState)
        assertEquals(1, current.duplicateCopies)
        val unclear = resolveCopies(listOf(studio, studio.copy(local = 4)))
        assertFalse(unclear.sync)
        assertEquals(CalendarSyncState.AMBIGUOUS_COPIES, unclear.syncState)
        val off = resolveCopies(listOf(studio.copy(sync = false)))
        assertEquals(CalendarSyncState.SYNC_OFF, off.syncState)
        assertEquals(0, off.duplicateCopies)
    }

    @Test
    fun theCheckedRangeIsExactEvenWhenEmpty() {
        val empty = allDayPreview(emptySequence(), today)
        assertEquals(LocalDate.parse("2026-12-21"), empty.fromDate)
        assertEquals(LocalDate.parse("2026-12-21").plusDays(366), empty.toDate)
        assertFalse(empty.truncated)
        val dates = sequenceOf(entry("2026-12-20"), entry("2026-12-21"), entry("2027-12-22"))
        assertEquals(2, allDayPreview(dates, today).entries.size)
    }

    @Test
    fun aLongListStopsAtTheLimitAndSaysHowFarItRead() {
        fun rows(count: Int) = List(count) { entry("2026-12-24", it.toLong()) }.asSequence()
        assertFalse(allDayPreview(rows(PREVIEW_LIMIT), today).truncated)
        val cut = allDayPreview(rows(PREVIEW_LIMIT + 1), today)
        assertTrue(cut.truncated)
        assertEquals(PREVIEW_LIMIT, cut.entries.size)
        assertEquals(LocalDate.parse("2026-12-24"), cut.toDate)
    }

    @Test
    fun ringTimeUsesTheLocalDateAndNeedsAllDayEventsOn() {
        val off = Source("studio", Mode.SELECT, 0, Task.MATH)
        val day = entry("2026-12-24")
        assertNull(day.ringAt(off, now, zone))
        val nine = ZonedDateTime.parse("2026-12-24T09:00:00-08:00").toInstant().toEpochMilli()
        assertEquals(nine, day.ringAt(off.copy(allDayMinutes = 540), now, zone))
        assertEquals(
            nine - 900_000L,
            day.ringAt(off.copy(allDayMinutes = 540, leadSeconds = 900), now, zone),
        )
        assertNull(day.copy(declined = true).ringAt(off.copy(allDayMinutes = 540), now, zone))
    }

    @Test
    fun aDateCanBeChosenOnlyOnceTheRegularReadingHasIt() {
        val nine = ZonedDateTime.parse("2026-12-24T09:00:00-08:00").toInstant().toEpochMilli()
        val item = Occurrence("key", utc("2026-12-24"), "Fictitious day", nine, rowId = 9, allDay = true)
        val report = CalendarReport(listOf(item), 0, 0)
        assertEquals(item, entry("2026-12-24").loadedIn(report, zone))
        assertNull(entry("2027-12-24").loadedIn(report, zone))
        assertNull(entry("2026-12-24", event = 8).loadedIn(report, zone))
        assertNull(entry("2026-12-24").loadedIn(null, zone))
    }

    @Test
    fun thePreviewIsFilteredByAndroidAndKeepsEventsWithoutAStatus() {
        val sql = BirthdayDiscovery.SELECTION
        assertEquals(1, sql.count { it == '?' })
        for (part in listOf("allDay = 1", "deleted = 0", "eventStatus IS NULL"))
            assertTrue(sql, sql.contains(part))
    }
}
