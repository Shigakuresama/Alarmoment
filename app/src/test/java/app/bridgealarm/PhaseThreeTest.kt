package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class PhaseThreeTest {
    private val utc = ZoneOffset.UTC
    private val west = ZoneId.of("America/Los_Angeles")
    private val hour = 3600000L
    private val day = hour * 24
    private val first = Instant.parse("2026-12-09T00:00:00Z").toEpochMilli()
    private val quiet = LocalMinuteWindow(1320, 420)
    private val row = Alarm("a", "Example", first, Task.SIMPLE, clock = "00:00",
        anchor = first, daily = true, days = 127, hours = 1, state = State.ARMED)

    @Test fun boundariesAndMinAwakeTime() {
        assertTrue(quiet.inWindow(1320))
        assertTrue(quiet.inWindow(419))
        assertFalse(quiet.inWindow(420))
        assertFalse(quiet.inWindow(1319))
        assertTrue(runCatching { LocalMinuteWindow(0, 0) }.isFailure)
        assertTrue(runCatching { LocalMinuteWindow(0, 1381) }.isFailure)
        assertEquals(1380, LocalMinuteWindow(0, 1380).until)
        assertEquals(first + 7 * hour, quiet.nextOpening(first, utc))
    }

    @Test fun directJumpAndFiniteBounds() {
        val rule = RepeatRule(first, intervalHours = 1)
        assertEquals(first + 1000001 * hour, rule.next(first + 1000000 * hour, utc))
        assertEquals(first + 7 * hour, rule.next(first, utc, quiet))
        assertEquals(first + 8 * hour, rule.copy(intervalHours = 2).next(first, utc, quiet))
        assertNull(rule.copy(count = 7).next(first, utc, quiet))
        assertNull(rule.copy(endDay = first.localDay(utc)).next(first + 21 * hour, utc, quiet))
        assertEquals(first + 7 * hour + hour / 2, rule.copy(leadSeconds = 1800).next(first, utc, quiet))
        assertTrue(runCatching { rule.copy(intervalHours = -1) }.isFailure)
        assertEquals(first + 2 * hour, rule.next(first, utc, skip = first + hour))
        assertNull(rule.copy(count = 2).next(first + hour, utc))
    }

    @Test fun wallDaysAndElapsedHoursAcrossTransitions() {
        fun at(value: String) = Instant.parse(value).toEpochMilli()
        val spring = at("2026-03-07T10:30:00Z")
        val daily = RepeatRule(spring, count = 3)
        assertEquals(at("2026-03-08T10:30:00Z"), daily.next(spring, west))
        assertEquals(at("2026-03-09T09:30:00Z"), daily.next(spring + day, west))
        assertNull(daily.next(spring + 2 * day, west))
        val fall = at("2026-11-01T08:30:00Z")
        assertEquals(fall + hour, RepeatRule(fall, intervalHours = 1).next(fall, west))
        assertEquals(fall + 25 * hour, RepeatRule(fall).next(fall, west))
        assertEquals(fall + 24 * hour, RepeatRule(fall).next(fall, utc))
        assertEquals(at("2026-03-08T10:00:00Z"), LocalMinuteWindow(0, 150)
            .nextOpening(at("2026-03-08T09:30:00Z"), west))
        assertEquals(first + 3 * day, RepeatRule(first, Pattern.WEEKEND.days).next(first, utc))
        assertNull(RepeatRule(first, 0).next(first, utc))
    }

    @Test fun quotaLockAndTermination() {
        val rows = (1..10).map { row.copy(id = it.toString()) }
        assertFalse(rows.hourlyRoom("new"))
        assertTrue(rows.hourlyRoom("1"))
        assertTrue(rows.drop(1).hourlyRoom("new"))
        assertFalse(row.repeatOptions().allowsLock(60))
        assertTrue(row.repeatOptions().allowsLock(30))
        assertFalse(row.copy(state = State.RINGING).canStopSeriesEarly(first - hour))
        val locked = row.copy(lockEditsMinutes = -1, ticks = 2)
        assertFalse(locked.canStopSeriesEarly(first - hour))
        val last = locked.project(first).copy(completedAt = first)
        assertEquals(first + 900000, last.editGraceUntil(first + 1))
        assertNull(last.project(last.fire).editGraceUntil(last.fire + 1))
        assertNull(last.copy(daily = false, hours = 0).editGraceUntil(first + 1))
        assertEquals(first + hour, row.skipOnce(first - 1)?.fire)
    }

    @Test fun exclusiveCalendarSpanAndMerge() {
        val source = Source("cal", Mode.TIMED, 0, Task.MATH)
        val end = inclusiveEndDay(first, first + 8 * day, true)
        assertEquals(first.localDay(utc) + 7, end)
        assertEquals(first.localDay(utc), inclusiveEndDay(first, first + day, true))
        assertEquals(first + 8 * day, durationEnd(first, "P8D"))
        val item = Occurrence("event", 0, "Old", first, spanEnd = end)
        val base = Rules.merge(source, item, null, first - day, "x")!!
        assertFalse(base.repeats)
        val now = first + 2 * day
        val active = RepeatOptions(span = true, daily = true).apply(base, first, now, null)
        assertEquals(first + 3 * day, active.fire)
        fun merge(next: Occurrence, old: Alarm = active, time: Long = now) =
            Rules.merge(source, next, old, time, "x")!!
        assertEquals(active.fire, merge(item.copy(title = "New")).fire)
        assertEquals("New", merge(item.copy(title = "New")).title)
        assertEquals(now + hour, merge(item.copy(start = first + hour)).fire)
        assertEquals(State.DONE, merge(item.copy(spanEnd = now.localDay() - 1)).state)
        assertEquals(State.CANCELLED, merge(item.copy(cancelled = true)).state)
        val missing = item.copy(missing = true)
        assertEquals(State.CANCELLED, merge(missing, merge(missing), now + 5000).state)
        val hourly = RepeatOptions(hours = 1).apply(base, first, now, null)
        assertEquals(now + hour, merge(item, hourly).fire)
        assertEquals(State.DONE, merge(item, hourly.copy(stopped = true, state = State.DONE)).state)
    }

    @Test fun spansAreDiscoverableMidEventAndNeverAutomaticallyReplayDayOne() {
        val date = AllDayEntry(1, first, "Test", false, false, first.localDay(utc) + 7)
        assertEquals(date, allDayPreview(sequenceOf(date), first + 2 * day).entries.single())
        val source = Source("cal", Mode.TIMED, 0, Task.CODE, allDayMinutes = 540)
        val calendar = CalendarChoice("cal", 1, "Test", "", true, false)
        val item = Occurrence("test", 0, "Test", first, allDay = true, spanEnd = date.spanEnd)
        val read = ReadCalendar(source, calendar, CalendarScan(listOf(item)))
        assertTrue(CalendarPlanner.changes(listOf(read), emptyList(), first + 2 * day).isEmpty())
    }

    @Test fun replacementByNativeSeriesLeavesOnlyOneActiveOccurrence() {
        val source = Source("cal", Mode.TIMED, 0, Task.CODE)
        val calendar = CalendarChoice("cal", 1, "Test", "", true, false)
        val old = row.copy(source = "cal", event = "meeting", custom = true)
        val native = Occurrence("meeting", first, "Meeting", first, series = "weekly")
        val read = ReadCalendar(source, calendar, CalendarScan(listOf(native)))
        val changes = CalendarPlanner.changes(listOf(read), listOf(old), first - day)
        assertEquals(State.CANCELLED, changes.single { it.previous == old }.next.state)
        assertEquals(first, changes.single { it.next.active }.next.fire)
    }

    @Test fun originalV1FixtureHasNoNewDefaults() {
        val fixture = """{"v":1,"alarms":[{"id":"copy-${"a".repeat(64)}","title":"Old","clock":"07:10","days":127,"date":0,"task":"CODE","phrase":"Ready","mode":"FIXED"}],"reminders":[]}"""
        val restored = BackupArchive.decode(fixture.toByteArray(), first).alarms.single()
        assertEquals("07:10", restored.clock)
        assertFalse(restored.isHourly)
        assertEquals(0L, restored.anchor)
        assertFalse(restored.bypassQuiet)
    }

    @Test fun pickedDateStaysLocalBeyondHorizon() {
        val source = Source("cal", Mode.SELECT, 0, Task.CODE)
        val calendar = CalendarChoice("cal", 1, "Test", "", true, false)
        val picked = row.copy(source = "cal", event = "birthday", custom = true,
            hours = 0, daily = false, pickedMinute = 540)
        val item = Occurrence("birthday", 0, "Date", first, allDay = true)
        val now = first - 70 * day
        assertEquals(picked, Rules.merge(source, item.copy(missing = true), picked, now, "x"))
        val read = ReadCalendar(source, calendar, CalendarScan(listOf(item)))
        val updated = CalendarPlanner.changes(listOf(read), listOf(picked), now).single().next
        assertEquals(item.forCalendarTime(540, ZoneId.systemDefault()).start, updated.fire)
        assertEquals(-1, source.allDayMinutes)
        val alarms = listOf(updated, row.copy(source = "cal", custom = true, event = "repeat"))
        val grant = CalendarGrant.create("group", source, alarms)
        assertTrue(grant.selected.isEmpty())
        assertFalse(grant.differs(source, alarms))
    }

    @Test fun simpleIsPersonalAndBackupIsAdditive() {
        assertFalse(Task.SIMPLE.eligibleForRandom)
        assertFalse(Task.SIMPLE.isChallenge)
        assertFalse(Task.SIMPLE.allowedWithStrictLock)
        assertFalse(Task.SIMPLE.supportsMathFallback)
        assertEquals(listOf(Task.PHRASE, Task.CODE, Task.MATH), Task.basics)
        val alarm = row.copy(ticks = 123, bypassQuiet = true)
        fun encode(a: Alarm) = BackupArchive.encode(RestoreSet(listOf(a), emptyList()))
        val data = encode(alarm)
        assertTrue(data.size - encode(row.copy(anchor = 0, hours = 0)).size <= 40)
        val restored = BackupArchive.decode(data, first).alarms.single()
        assertEquals(alarm.repeatOptions(), restored.repeatOptions())
        assertEquals(Task.SIMPLE, restored.task)
        assertEquals("00:00", restored.clock)
        val json = org.json.JSONObject(String(data))
        json.getJSONArray("alarms").getJSONObject(0).put("strictAccountability", true)
        assertTrue(runCatching { BackupArchive.decode(json.toString().toByteArray(), first) }.isFailure)
    }
}
