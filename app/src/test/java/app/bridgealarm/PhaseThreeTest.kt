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
        val repeat = row.copy(source = "cal", custom = true, event = "repeat")
        val alarms = listOf(updated, repeat)
        val grant = CalendarGrant.create("group", source, alarms)
        assertEquals(setOf(sharedEvent("group", repeat.eventKey())), grant.selected)
        assertFalse(grant.differs(source, alarms))
    }

    @Test fun quietWindowHoldsHourlyAlarmRecoverableInsteadOfEnding() {
        val anchor = Instant.parse("2026-12-09T08:00:00Z").toEpochMilli()
        val now = anchor - hour
        val hourly = row.copy(start = anchor, fire = anchor, anchor = anchor, hours = 2, ticks = 4, state = State.ARMED)
        // Transient window 08:00–07:00 covers every 2h tick before count expires, so stay QUEUED.
        val transient = LocalMinuteWindow(480, 420)
        val held = hourly.project(now, transient, utc)
        assertEquals(State.QUEUED, held.state)
        assertTrue(held.active)
        assertEquals(0L, held.armed)
        // Removing or widening quiet hours recovers the series cleanly.
        val revived = held.project(now, null, utc)
        assertEquals(State.DETECTED, revived.state)
        assertEquals(anchor, revived.fire)
    }

    @Test fun snoozedAndRecoveredRingsBypassQuietHours() {
        val zone = ZoneId.systemDefault()
        val baseDay = LocalDate.of(2026, 12, 9)
        val start = baseDay.atTime(21, 55).atZone(zone).toInstant().toEpochMilli()
        val snoozedAt = baseDay.atTime(22, 5).atZone(zone).toInstant().toEpochMilli()
        val quietNight = LocalMinuteWindow(22 * 60, 7 * 60)
        val hourly = row.copy(start = start, fire = start, anchor = start, hours = 1, state = State.ARMED)
        assertFalse(hourly.copy(snoozes = 1, fire = snoozedAt).suppressed(quietNight))
        val recovered = hourly.copy(state = State.RINGING).recoveredRing(baseDay.atTime(22, 1).atZone(zone).toInstant().toEpochMilli())
        assertTrue(recovered.fire > recovered.start)
        assertFalse(recovered.suppressed(quietNight))
    }

    @Test fun zoneShiftPreservesLimitedDailyAnchorBothWays() {
        val east = ZoneId.of("America/New_York")
        // Eastward: daily 23:00 (3 ticks) created in LA on Dec 9. Flying to NY at 21:00 EST Dec 9 keeps tonight's ring.
        val laAnchor = LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(west).toInstant().toEpochMilli()
        val laRow = row.copy(clock = "23:00", hours = 0, ticks = 3, anchor = laAnchor, start = laAnchor, fire = laAnchor)
        val nyNow = LocalDate.of(2026, 12, 9).atTime(21, 0).atZone(east).toInstant().toEpochMilli()
        val eastward = laRow.reanchoredForZone(west, east, nyNow)
        assertEquals(LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(east).toInstant().toEpochMilli(), eastward.fire)
        // Westward: daily 01:00 (3 ticks) created in NY on Dec 10. Flying to LA preserves Dec 10, 11, 12.
        val nyAnchor = LocalDate.of(2026, 12, 10).atTime(1, 0).atZone(east).toInstant().toEpochMilli()
        val nyRow = row.copy(clock = "01:00", hours = 0, ticks = 3, anchor = nyAnchor, start = nyAnchor, fire = nyAnchor)
        val laNow = LocalDate.of(2026, 12, 10).atTime(0, 10).atZone(west).toInstant().toEpochMilli()
        val westward = nyRow.reanchoredForZone(east, west, laNow)
        assertEquals(LocalDate.of(2026, 12, 10).atTime(1, 0).atZone(west).toInstant().toEpochMilli(), westward.fire)
        val finalRing = westward.nextRing(LocalDate.of(2026, 12, 11).atTime(2, 0).atZone(west).toInstant().toEpochMilli(), null, west)
        assertEquals(LocalDate.of(2026, 12, 12).atTime(1, 0).atZone(west).toInstant().toEpochMilli(), finalRing)
    }

    @Test fun skipCursorAndScheduleEditReset() {
        val anchor = Instant.parse("2026-12-09T12:00:00Z").toEpochMilli()
        val now = anchor + 10 * 60000L
        val rule = RepeatRule(anchor, intervalHours = 1)
        // Skipped 13:00 and then 14:00 -> reprojecting from 12:10 keeps 15:00.
        assertEquals(anchor + 3 * hour, rule.next(now, utc, skip = anchor + 2 * hour))
        val skipped = row.copy(anchor = anchor, start = anchor + 3 * hour, fire = anchor + 3 * hour,
            skipFire = anchor + 2 * hour, stopped = true, state = State.DONE)
        val edited = RepeatOptions(hours = 2).apply(skipped, anchor, now, null)
        assertEquals(0L, edited.skipFire)
        assertFalse(edited.stopped)
        assertTrue(edited.repeats)
    }

    @Test fun unknownEndAndCompactDurationPreserveCalendarSpan() {
        assertEquals(first + hour, durationEnd(first, "P3600S"))
        assertEquals(first + 90 * 60000L, durationEnd(first, "P1H30M"))
        val source = Source("cal", Mode.TIMED, 0, Task.MATH)
        val endDay = first.localDay(utc) + 7
        val item = Occurrence("span", 0, "Trip", first, spanEnd = endDay)
        val initial = Rules.merge(source, item, null, first - day, "x")!!
        val repeating = RepeatOptions(span = true, daily = true).apply(initial, first, first + 2 * day, null)
        val merged = Rules.merge(source, item.copy(spanEnd = 0L), repeating, first + 2 * day, "x")!!
        assertEquals(endDay, merged.spanEnd)
        assertTrue(merged.active)
    }

    @Test fun localRepeatKeepsNativeSharedEventAndDeduplicatesOwner() {
        val source = Source("cal", Mode.TIMED, 0, Task.CODE)
        val choice = CalendarChoice("cal", 1, "Work", "", true, false)
        val eventStart = first + day
        val native = Occurrence("meeting", 0, "Standup", eventStart)
        val birthday = Occurrence("bday", 0, "Birthday", eventStart, allDay = true)
        val repeatingLocal = row.copy(
            id = "local-repeat",
            source = "cal",
            event = "meeting",
            start = eventStart,
            fire = eventStart,
            custom = true,
            state = State.ARMED,
        )
        val pickedBirthday = row.copy(
            id = "picked-bday",
            source = "cal",
            event = "bday",
            start = eventStart,
            fire = eventStart,
            custom = true,
            pickedMinute = 540,
            hours = 0,
            daily = false,
            state = State.ARMED,
        )
        val report = CalendarReport(upcoming = listOf(native, birthday), checkedAt = first)
        val view = ViewData(
            alarms = listOf(repeatingLocal, pickedBirthday),
            sources = listOf(source),
            choices = listOf(choice),
            reports = mapOf("cal" to report),
            calendarReady = true,
        )
        val grant = CalendarGrant.create("g", source, view.alarms, feed = "feed-1", report = report)
        val entries = grant.preview(view, first)!!
        assertEquals(listOf(sharedEvent("g", native.eventKey())), entries.map { it.key })
        val feed = SharedFeed("feed-1", "alex", sharedSource("g", "cal"), grant.rule, 0, 1, first)
        val shared = SharedTime("feed-1/" + entries.single().key, 1, eventStart, feed = "feed-1", title = "")
        val group = AlarmGroup("g", "Team", "alex", "sam", 2, 3, true, events = listOf(shared), feeds = listOf(feed))
        val plan = SharedPlan.forPhone(SharedView("uid", "alex", listOf(group), first), view.alarms, first, Task.PHRASE, "x")
        assertTrue(plan.write.isEmpty())
        assertEquals("local-repeat", plan.slots.single().rowId)
    }

    @Test fun movingPickedAllDayEventToDisabledCalendarKeepsPick() {
        val zone = ZoneId.systemDefault()
        val sourceA = Source("a", Mode.SELECT, 0, Task.CODE, allDayMinutes = 540)
        val sourceB = Source("b", Mode.SELECT, 0, Task.CODE, allDayMinutes = -1)
        val calA = CalendarChoice("a", 1, "A", "acct", true, false)
        val calB = CalendarChoice("b", 2, "B", "acct", true, false)
        val eventDay = first + 10 * day
        val old = row.copy(
            id = "picked",
            source = "a",
            event = "bday",
            start = eventDay,
            fire = eventDay,
            custom = true,
            hours = 0,
            daily = false,
            pickedMinute = 540,
            state = State.ARMED,
        )
        val reads = listOf(
            ReadCalendar(sourceA, calA, CalendarScan(listOf(Occurrence("bday", 0, "Birthday", eventDay, missing = true, allDay = true)))),
            ReadCalendar(sourceB, calB, CalendarScan(listOf(Occurrence("bday", 0, "Birthday", eventDay, allDay = true)))),
        )
        val change = CalendarPlanner.changes(reads, listOf(old), first).single().next
        assertEquals("b", change.source)
        assertEquals(540, change.pickedMinute)
        assertTrue(change.custom)
        assertEquals(Occurrence("bday", 0, "Birthday", eventDay, allDay = true).forCalendarTime(540, zone).start, change.fire)
    }

    @Test fun dailyAlarmOnDstGapUsesConfiguredWallTime() {
        val gapStart = LocalDate.of(2027, 3, 14).atTime(2, 30).atZone(west).toInstant().toEpochMilli()
        val daily = row.copy(
            clock = "02:30",
            hours = 0,
            daily = true,
            days = 127,
            ticks = 3,
            anchor = gapStart,
            start = gapStart,
            fire = gapStart,
        )
        val expected = LocalDate.of(2027, 3, 15).atTime(2, 30).atZone(west).toInstant().toEpochMilli()
        assertEquals(expected, daily.nextRing(gapStart, null, west))
    }

    @Test fun equalZoneKeepsSkipAndCrossZoneShiftsSkipAndPausedOrSnoozedAnchors() {
        val east = ZoneId.of("America/New_York")
        val laAnchor = LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(west).toInstant().toEpochMilli()
        val laNow = LocalDate.of(2026, 12, 9).atTime(20, 0).atZone(west).toInstant().toEpochMilli()
        val skippedTonight = row.copy(
            clock = "23:00",
            hours = 0,
            ticks = 3,
            anchor = laAnchor,
            start = laAnchor,
            fire = laAnchor,
            skipFire = laAnchor,
            state = State.ARMED,
        )
        // Equal-zone clock correction keeps skipFire and stays on Dec 10.
        val sameZone = skippedTonight.reanchoredForZone(west, west, laNow)
        assertEquals(laAnchor, sameZone.skipFire)
        assertEquals(LocalDate.of(2026, 12, 10).atTime(23, 0).atZone(west).toInstant().toEpochMilli(), sameZone.fire)

        // Cross-zone move shifts skipFire to Dec 10 / keeps tonight skipped in NY.
        val nyNow = LocalDate.of(2026, 12, 9).atTime(21, 0).atZone(east).toInstant().toEpochMilli()
        val shifted = skippedTonight.reanchoredForZone(west, east, nyNow)
        assertEquals(LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(east).toInstant().toEpochMilli(), shifted.skipFire)
        assertEquals(LocalDate.of(2026, 12, 10).atTime(23, 0).atZone(east).toInstant().toEpochMilli(), shifted.fire)

        // Paused and snoozed rows update anchor without changing state or snooze count.
        val paused = skippedTonight.copy(state = State.PAUSED, skipFire = 0L)
        val pausedMoved = paused.reanchoredForZone(west, east, nyNow)
        assertEquals(State.PAUSED, pausedMoved.state)
        assertEquals(LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(east).toInstant().toEpochMilli(), pausedMoved.anchor)

        val snoozed = skippedTonight.copy(snoozes = 1, skipFire = 0L)
        val snoozedMoved = snoozed.reanchoredForZone(west, east, nyNow)
        assertEquals(1, snoozedMoved.snoozes)
        assertEquals(LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(east).toInstant().toEpochMilli(), snoozedMoved.anchor)
        assertEquals(snoozed.fire, snoozedMoved.fire)
    }

    @Test fun unrelatedManualEditKeepsSkipWhileScheduleChangeClearsIt() {
        val anchor = Instant.parse("2026-12-09T12:00:00Z").toEpochMilli()
        val now = anchor + 10 * 60000L
        val existing = row.copy(
            title = "Old",
            anchor = anchor,
            hours = 1,
            daily = true,
            days = 127,
            start = anchor + 2 * hour,
            fire = anchor + 2 * hour,
            skipFire = anchor + hour,
            state = State.ARMED,
        )
        // Fresh row built by manualRow zeroes anchor and skipFire.
        val renamedRow = row.copy(title = "New", anchor = 0L, skipFire = 0L, hours = 1, daily = true, days = 127)
        val renamed = RepeatOptions(hours = 1).apply(renamedRow, anchor, now, null, previous = existing)
        assertEquals(anchor + hour, renamed.skipFire)
        assertEquals(anchor + 2 * hour, renamed.fire)

        // Changing leadSeconds clears skipFire.
        val earlier = RepeatOptions(hours = 1).apply(renamedRow.copy(leadSeconds = 300), anchor, now, null, previous = existing)
        assertEquals(0L, earlier.skipFire)
        // Changing interval clears skipFire.
        val slower = RepeatOptions(hours = 2).apply(renamedRow, anchor, now, null, previous = existing)
        assertEquals(0L, slower.skipFire)
    }

    @Test fun armedHourlyAlarmNoOpAndRecoveredRingWithLeadBypassQuiet() {
        val zone = ZoneId.systemDefault()
        val baseDay = LocalDate.of(2026, 12, 9)
        val start = baseDay.atTime(22, 25).atZone(zone).toInstant().toEpochMilli()
        val lead = 1800 // 30-min Ring early -> fire at 21:55
        val fire = start - lead * 1000L
        val quietNight = LocalMinuteWindow(22 * 60, 7 * 60)
        val hourly = row.copy(
            start = start,
            fire = fire,
            leadSeconds = lead,
            anchor = start,
            hours = 1,
            state = State.ARMED,
        )
        // Recovered at 22:01 -> fire 22:01:04 is <= start (22:25) yet > start - advanceMillis (21:55).
        val recovered = hourly.copy(state = State.RINGING).recoveredRing(baseDay.atTime(22, 1).atZone(zone).toInstant().toEpochMilli())
        assertTrue(recovered.fire <= recovered.start)
        assertTrue(recovered.fire > recovered.start - recovered.advanceMillis)
        assertFalse(recovered.suppressed(quietNight))

        // Unchanged ARMED hourly alarm must not trigger cancel/re-arm.
        val next = hourly.project(fire - 60000L, quietNight, zone)
        val unchanged = next.fire == hourly.fire &&
            (next.state == State.QUEUED) == (hourly.state == State.QUEUED) &&
            (next.state != State.QUEUED || hourly.armed == 0L)
        assertTrue(unchanged)
    }

    @Test fun ringingAlarmRecoversOnBootEvenWhenZoneChangedAndSnoozedRepeatsRearm() {
        val east = ZoneId.of("America/New_York")
        val laAnchor = LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(west).toInstant().toEpochMilli()
        val now = LocalDate.of(2026, 12, 9).atTime(21, 0).atZone(east).toInstant().toEpochMilli()

        // M1: Manual one-off/weekly and anchored repeating alarms in RINGING must recover on reset + zoneMoved.
        val weeklyRinging = row.copy(
            clock = "23:00",
            hours = 0,
            daily = true,
            days = 127,
            anchor = 0L,
            state = State.RINGING,
        )
        val weeklyUpdate = weeklyRinging.reconciledForRefresh(
            reset = true, zoneMoved = true, firstRun = true, previousZone = west, currentZone = east, now = now,
        )!!
        assertEquals(State.DETECTED, weeklyUpdate.row.state)
        assertEquals(now + RING_RECOVERY_MS, weeklyUpdate.row.fire)
        assertFalse(weeklyUpdate.save)

        val anchoredRinging = weeklyRinging.copy(anchor = laAnchor, ticks = 3)
        val anchoredUpdate = anchoredRinging.reconciledForRefresh(
            reset = true, zoneMoved = true, firstRun = true, previousZone = west, currentZone = east, now = now,
        )!!
        assertEquals(State.DETECTED, anchoredUpdate.row.state)
        assertEquals(now + RING_RECOVERY_MS, anchoredUpdate.row.fire)
        assertFalse(anchoredUpdate.save)

        // Without reset, a zone move never touches a live ringing alarm's state or time.
        assertNull(weeklyRinging.reconciledForRefresh(
            reset = false, zoneMoved = true, firstRun = false, previousZone = west, currentZone = east, now = now,
        ))

        // Minor 3: First refresh after force stop with zone change re-arms snoozed anchored repeats.
        val snoozedArmed = row.copy(
            clock = "23:00",
            hours = 0,
            daily = true,
            days = 127,
            anchor = laAnchor,
            start = laAnchor,
            fire = laAnchor,
            ticks = 3,
            snoozes = 1,
            state = State.ARMED,
        )
        val snoozedUpdate = snoozedArmed.reconciledForRefresh(
            reset = false, zoneMoved = true, firstRun = true, previousZone = west, currentZone = east, now = now,
        )!!
        assertEquals(State.DETECTED, snoozedUpdate.row.state)
        assertEquals(LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(east).toInstant().toEpochMilli(), snoozedUpdate.row.anchor)
        assertEquals(1, snoozedUpdate.row.snoozes)
        assertTrue(snoozedUpdate.save)
    }

    @Test fun aZoneChangeWhileRingingMovesOnlyTheRepeatAnchor() {
        val east = ZoneId.of("America/New_York")
        val laAnchor = LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(west).toInstant().toEpochMilli()
        val nyAnchor = LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(east).toInstant().toEpochMilli()
        val ringing = row.copy(clock = "23:00", hours = 0, daily = true, days = 127, ticks = 3,
            anchor = laAnchor, start = laAnchor, fire = laAnchor, state = State.RINGING)
        val live = ringing.reconciledForRefresh(
            reset = false, zoneMoved = true, firstRun = false, previousZone = west, currentZone = east, now = laAnchor,
        )!!
        assertEquals(State.RINGING, live.row.state)
        assertEquals(laAnchor, live.row.fire)
        assertEquals(nyAnchor, live.row.anchor)
        assertFalse(live.save)
        val booted = ringing.reconciledForRefresh(
            reset = true, zoneMoved = true, firstRun = true, previousZone = west, currentZone = east, now = laAnchor,
        )!!
        assertEquals(nyAnchor, booted.row.anchor)
        assertEquals(laAnchor + RING_RECOVERY_MS, booted.row.fire)
    }

    @Test fun aZoneOrClockChangeDuringRecoveryStillRingsAgain() {
        val east = ZoneId.of("America/New_York")
        val rang = LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(west).toInstant().toEpochMilli()
        val now = rang + 60_000L
        val clockOnly = row.copy(clock = "23:00", hours = 0, daily = true, days = 127, anchor = 0L,
            start = rang, fire = rang, state = State.RINGING)
        val anchored = clockOnly.copy(anchor = rang, ticks = 3)
        for (ringing in listOf(clockOnly, anchored)) {
            // Armed again for its recovered ring when the broadcast arrives.
            val waiting = ringing.recoveredRing(now).copy(state = State.ARMED)
            for (zone in listOf(east, west)) {
                val update = waiting.reconciledForRefresh(
                    reset = false, zoneMoved = true, firstRun = false, previousZone = west, currentZone = zone, now = now + 1000,
                )
                assertEquals(waiting.fire, update?.row?.fire ?: waiting.fire)
            }
        }
    }

    @Test fun calendarLeadEditClearsSkipAndStatusTextExplainsQuietHours() {
        val anchor = Instant.parse("2026-12-09T12:00:00Z").toEpochMilli()
        val stored = row.copy(
            source = "cal",
            event = "ev",
            anchor = anchor,
            start = anchor + 2 * hour,
            fire = anchor + 2 * hour,
            leadSeconds = 0,
            hours = 1,
            daily = true,
            days = 127,
            skipFire = anchor + hour,
            state = State.ARMED,
        )
        val change = stored.editEventRule(stored, 7200, Task.SIMPLE, anchor + 10 * 60000L)!!
        val base = change.copy(daily = false, hours = 0, ticks = 0, endDay = 0, followSpan = false,
            anchor = 0, bypassQuiet = false, skipFire = 0)
        val updated = RepeatOptions(hours = 1).apply(base, anchor, anchor + 10 * 60000L, null, previous = stored)
        assertEquals(0L, updated.skipFire)

        val zone = ZoneId.systemDefault()
        val quietStart = LocalDate.of(2026, 12, 9).atTime(23, 0).atZone(zone).toInstant().toEpochMilli()
        val quietNight = LocalMinuteWindow(22 * 60, 7 * 60)
        val held = row.copy(start = quietStart, fire = quietStart, hours = 1, state = State.QUEUED)
        assertEquals("Held by quiet hours", held.statusText(quietNight))
        assertEquals("Waiting for earlier alarms", held.statusText(null))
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
