package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class CalendarPreviewTest {
    private val source = Source("studio", Mode.TIMED, 15 * 60, Task.PHRASE)
    private val atEight = 8 * 3_600_000L
    private val early = atEight - 15 * 60_000L
    private val event = Occurrence("lesson", 0L, "Studio class", atEight)
    private val row =
        Alarm(
            "one",
            event.title,
            event.start,
            Task.PHRASE,
            source.id,
            event.event,
            leadSeconds = 15 * 60,
            state = State.ARMED,
        )
    private val report = CalendarReport(listOf(event), allDay = 1, declined = 2)

    @Test
    fun leadOnlyEditAndLateReadChangeTheOfferedReceipt() {
        val plan = ruleImpact(source, report, emptyList(), 0)
        assertEquals(early, plan.times.single().fire)
        assertEquals(1, plan.allDay)
        assertEquals(2, plan.declined)
        assertTrue(plan.times.none { it.fallback })
        val edited = ruleImpact(source.copy(leadSeconds = 30 * 60), report, listOf(row), 0)
        assertEquals(early, edited.revised.single().previous)
        assertEquals(atEight - 1_800_000, edited.revised.single().fire)
        val late = ruleImpact(source, report, emptyList(), early + 1)
        assertNotEquals(plan, late)
        assertTrue(late.times.single().fallback)
        assertEquals(atEight, late.times.single().fire)
        assertTrue(ruleImpact(source, report, emptyList(), atEight).times.isEmpty())
    }

    @Test
    fun oneTimeOverridesAndSnoozesStayPutInPreview() {
        val manual = source.copy(mode = Mode.SELECT)
        assertEquals(0, ruleImpact(manual, report, emptyList(), 0).total)
        val personal = row.copy(custom = true, leadSeconds = 0, fire = atEight)
        assertEquals(atEight, ruleImpact(manual, report, listOf(personal), 0).times.single().fire)
        val snoozed = row.copy(snoozes = 1, fire = early + 10_000)
        assertEquals(
            snoozed.fire,
            ruleImpact(source, report, listOf(snoozed), 0).times.single().fire,
        )
        assertEquals(0, ruleImpact(source, report, listOf(row.copy(state = State.DONE)), 0).total)
    }

    @Test
    fun checkNeedsTheRightOccurrenceAndAnActualAcceptedAlarm() {
        assertEquals(early, checkEvent(source, event, listOf(row), true, 0).confirmed)
        assertNull(checkEvent(source, event, listOf(row), false, 0).confirmed)
        for (other in
            listOf(
                row.copy(start = atEight + 1),
                row.copy(state = State.QUEUED),
                row.copy(source = "another"),
                row.copy(slot = 1L),
                row.copy(missingSince = 1L),
            )) assertNull(checkEvent(source, event, listOf(other), true, 0).confirmed)
        for (mode in listOf(Mode.PREFIX, Mode.SELECT)) {
            val rule = source.copy(mode = mode)
            val excluded = checkEvent(rule, event, emptyList(), true, 0)
            assertFalse(excluded.matches)
            assertTrue(excluded.canInclude)
            assertNull(excluded.confirmed)
            assertEquals(
                early,
                checkEvent(rule, event, listOf(row.copy(custom = true)), true, 0).confirmed,
            )
        }
    }

    @Test
    fun failedOrPartialRecheckCannotLookLikeZeroMatches() {
        val feed =
            object : Feed {
                var synced = true
                var scan: CalendarScan? = null

                override fun choices() =
                    listOf(CalendarChoice(source.id, 1, "Studio", "account", synced, false))

                override fun read(calendar: CalendarChoice, now: Long, previous: List<Alarm>) =
                    scan ?: throw SecurityException()
            }
        fun read() = readRuleReport(feed, source.id, listOf(row), 0)
        assertNull(read())
        feed.scan = CalendarScan(emptyList(), reduced = true)
        assertNull(read())
        feed.scan = CalendarScan(emptyList(), seriesUnavailable = true)
        assertNull(read())
        feed.scan = CalendarScan(emptyList())
        assertEquals(0, read()!!.upcoming.size)
        feed.synced = false
        assertNull(read())
    }
}
