package app.bridgealarm

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class AllDayCalendarTest {
    private fun instant(value: String) = Instant.parse(value).toEpochMilli()

    private val midnight = instant("2026-07-18T00:00:00Z")
    private val now = midnight - 2 * 86_400_000L
    private val day = Occurrence("birthday", 0, "Focus: birthday", midnight, allDay = true)
    private val choice = CalendarChoice("work", 1, "Work", "work@example.invalid", true, false)
    private val off = Source(choice.id, Mode.TIMED, 0, Task.CODE)
    private val on = off.copy(allDayMinutes = 540)

    private fun plan(
        source: Source,
        event: Occurrence = day,
        saved: List<Alarm> = emptyList(),
        at: Long = now,
        pick: Boolean = false,
    ) =
        CalendarPlanner.changes(
                listOf(ReadCalendar(source, choice, CalendarScan(listOf(event)))),
                saved,
                at,
                if (pick) EventSelection(source.id, event.eventKey()) else null,
            )
            .map { it.next }

    @Test
    fun utcDateStaysOnTheSameCalendarDayEastAndWest() {
        val west = ZoneId.of("America/Los_Angeles")
        val east = ZoneId.of("Asia/Tokyo")
        assertEquals(instant("2026-07-18T16:00:00Z"), day.forCalendarTime(540, west).start)
        assertEquals(instant("2026-07-18T00:00:00Z"), day.forCalendarTime(540, east).start)
        assertEquals(instant("2026-07-17T15:00:00Z"), day.forCalendarTime(0, east).start)
        assertEquals(instant("2026-07-19T06:59:00Z"), day.forCalendarTime(1439, west).start)
    }

    @Test
    fun todayIsStillEligibleAfterUtcMidnightAndRecurringSlotsStayDistinct() {
        val west = ZoneId.of("America/Los_Angeles")
        val late = instant("2026-07-19T06:30:00Z")
        assertEquals(midnight, calendarDayStart(late, west))
        assertTrue(day.forCalendarTime(1439, west).start > late)
        val start = day.forCalendarTime(1439, ZoneId.systemDefault()).start
        val today = start - 60_000
        val next = midnight + 86_400_000
        val scan =
            CalendarScan(listOf(day.copy(slot = midnight), day.copy(slot = next, start = next)))
        val lateRule = on.copy(allDayMinutes = 1439)
        val report = CalendarReport.from(scan, today)
        assertEquals(2, report.allDay)
        val times = ruleImpact(lateRule, report, emptyList(), today).times
        assertEquals(listOf(midnight, next), times.map { it.event.slot })
        val read = ReadCalendar(lateRule, choice, scan)
        val saved = CalendarPlanner.changes(listOf(read), emptyList(), today).map { it.next }
        assertEquals(times.map { it.fire }, saved.map { it.fire })
        assertTrue(CalendarPlanner.changes(listOf(read), saved, today).isEmpty())
    }

    @Test
    fun gapMovesForwardAndOverlapRingsAtTheEarlierOffset() {
        val zone = ZoneId.of("America/Los_Angeles")
        val spring = day.copy(start = instant("2026-03-08T00:00:00Z"))
        val fall = day.copy(start = instant("2026-11-01T00:00:00Z"))
        assertEquals(instant("2026-03-08T10:30:00Z"), spring.forCalendarTime(150, zone).start)
        assertEquals(instant("2026-11-01T08:30:00Z"), fall.forCalendarTime(90, zone).start)
    }

    @Test
    fun offByDefaultAndOnlyValidClockTimesEnableAnEvent() {
        assertEquals(-1, off.allDayMinutes)
        assertTrue(plan(off).isEmpty())
        assertTrue(plan(off.copy(allDayMinutes = 1440)).isEmpty())
        for (minutes in listOf(0, 540, 1439)) {
            val event = day.copy(slot = midnight)
            val alarm = plan(on.copy(allDayMinutes = minutes), event).single()
            assertEquals(midnight, alarm.slot)
            assertEquals(day.forCalendarTime(minutes, ZoneId.systemDefault()).start, alarm.fire)
            assertEquals(State.CANCELLED, plan(off, event, listOf(alarm)).single().state)
            assertTrue(
                plan(on.copy(allDayMinutes = minutes), event, at = alarm.start + 1).isEmpty(),
            )
        }
        assertTrue(plan(on, day.copy(cancelled = true)).isEmpty())
        assertTrue(plan(on, day.copy(declined = true)).isEmpty())
        assertEquals(midnight, plan(on, day.copy(allDay = false)).single().fire)
    }

    @Test
    fun prefixAndIndividualSelectionStillApply() {
        val prefix = on.copy(mode = Mode.PREFIX, prefix = "Focus")
        assertTrue(plan(prefix).single().active)
        assertTrue(plan(prefix, day.copy(title = "Focusing")).isEmpty())
        val select = on.copy(mode = Mode.SELECT)
        assertTrue(plan(select).isEmpty())
        assertTrue(plan(select, pick = true).single().custom)
        assertTrue(plan(off, pick = true).isEmpty())
    }

    @Test
    fun advanceCountsBackFromTheLocalTimeAndFallsBackIfLate() {
        val early = on.copy(leadSeconds = 900)
        val start = plan(on).single().start
        assertEquals(start - 900_000, plan(early).single().fire)
        assertEquals(start, plan(early, at = start - 1).single().fire)
    }

    @Test
    fun editingTheRuleRecomputesReviewAndStatusButNeverSharesAllDayTimes() {
        val scan =
            CalendarScan(
                listOf(
                    day,
                    day.copy(event = "no", declined = true),
                    day.copy(event = "gone", cancelled = true),
                ),
            )
        val initial = CalendarReport.from(scan, now)
        assertEquals(1, ruleImpact(off, initial, emptyList(), now).allDay)
        val preview = ruleImpact(on, initial, emptyList(), now)
        assertEquals(0, preview.allDay)
        assertEquals(1, preview.declined)
        assertEquals(1, preview.total)
        val saved = plan(on).single().copy(state = State.ARMED)
        assertEquals(saved.fire, preview.times.single().fire)
        val active = CalendarReport.from(scan, now, on.allDayMinutes)
        val rows = listOf(saved)
        assertEquals(1, ruleImpact(off, active, rows, now).removals.size)
        val changed = ruleImpact(on.copy(allDayMinutes = 600), active, rows, now)
        assertEquals(saved.fire + 3_600_000L, changed.revised.single().fire)
        val filtered = ruleImpact(on.copy(mode = Mode.PREFIX, prefix = "Other"), active, rows, now)
        assertEquals(1, filtered.filtered)
        assertEquals(0, filtered.allDay)
        val view =
            ViewData(
                alarms = rows,
                sources = listOf(on),
                choices = listOf(choice),
                reports = mapOf(on.id to active),
                calendarReady = true,
            )
        val status = CalendarStatus.from(view, choice, on)
        assertEquals(1, status.events)
        assertEquals(1, status.scheduled)
        assertEquals(0, status.allDay)
        assertTrue(CalendarGrant.create("group", on, rows).preview(view, now)!!.isEmpty())
    }

    @Test
    fun extremeTimeZonesKeepTheSameLocalDate() {
        val farEast = ZoneId.of("Pacific/Kiritimati") // UTC+14
        val farWest = ZoneId.of("Etc/GMT+12") // UTC-12
        assertEquals(instant("2026-07-17T19:00:00Z"), day.forCalendarTime(540, farEast).start)
        assertEquals(instant("2026-07-18T21:00:00Z"), day.forCalendarTime(540, farWest).start)
        assertEquals(instant("2026-07-18T00:00:00Z"), calendarDayStart(instant("2026-07-17T10:30:00Z"), farEast))
        assertEquals(instant("2026-07-18T00:00:00Z"), calendarDayStart(instant("2026-07-19T11:30:00Z"), farWest))
    }

    @Test
    fun pickedAllDayEventsStayOutOfSharedSelectGrants() {
        val select = Source(choice.id, Mode.SELECT, 0, Task.CODE, allDayMinutes = 540)
        val pickedAllDay = plan(select, pick = true).single().copy(state = State.ARMED)
        val report = CalendarReport.from(CalendarScan(listOf(day)), now, select.allDayMinutes)
        val grant = CalendarGrant.create("group", select, listOf(pickedAllDay), report = report)
        assertTrue(grant.selected.isEmpty())
        assertFalse(grant.differs(select, listOf(pickedAllDay), report))
        // A missing report after a failed read must not falsely claim the selection changed.
        assertFalse(grant.differs(select, listOf(pickedAllDay), null))
        val viewWithoutReport =
            ViewData(
                alarms = listOf(pickedAllDay),
                sources = listOf(select),
                choices = listOf(choice),
                reports = emptyMap(),
                calendarReady = true,
            )
        assertFalse(grant.stillMatches(viewWithoutReport, emptyList(), now))
        // Even if the same event is later edited into a timed event, it must not leak unreviewed.
        val turnedTimed = day.copy(allDay = false, start = now + 3_600_000L)
        val timedReport = CalendarReport.from(CalendarScan(listOf(turnedTimed)), now, select.allDayMinutes)
        val view =
            ViewData(
                alarms = listOf(pickedAllDay),
                sources = listOf(select),
                choices = listOf(choice),
                reports = mapOf(select.id to timedReport),
                calendarReady = true,
            )
        assertTrue(grant.preview(view, now)!!.isEmpty())
    }

    @Test
    fun activeSnoozedAllDayAlarmIsNotReportedAsRemovedAfterStartTime() {
        val localStart = day.forCalendarTime(540, ZoneId.systemDefault()).start
        val snoozed =
            plan(on).single().copy(
                state = State.ARMED,
                start = localStart,
                fire = localStart + 900_000L,
                snoozes = 1,
            )
        val report = CalendarReport.from(CalendarScan(listOf(day)), localStart + 300_000L, on.allDayMinutes)
        assertTrue(ruleImpact(on, report, listOf(snoozed), localStart + 300_000L).removals.isEmpty())
    }
}
