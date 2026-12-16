package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class GroupReminderTest {
    private val now = 1_820_000_000_000L
    private val next = SharedTime("walk/day", 4, now + 9_000_000, title = "Hike", alarm = "walk")
    private val group =
        AlarmGroup(
            "trail",
            "Outdoors",
            "alex",
            "sam",
            4,
            0,
            true,
            events = listOf(next),
            team = true,
        )
    private val view = SharedView("sam-phone", "sam", listOf(group), now)

    private fun plan(rows: List<Alarm> = emptyList(), event: SharedTime = next) =
        SharedPlan.forPhone(
            view.copy(groups = listOf(group.copy(events = listOf(event)))),
            rows,
            now,
            Task.MEMORY,
            "Wake up",
        )

    private val row = plan().write.single().copy(state = State.ARMED)

    private fun local() =
        checkNotNull(row.withGroupReminder(row, view, 3930, now)).copy(state = State.ARMED)

    @Test
    fun customTimeStaysLocalAndTheActualInstantIsReported() {
        val chosen = local()
        assertTrue(chosen.custom)
        assertEquals(next.at, chosen.start)
        assertEquals(next.at - 3_930_000, chosen.fire)
        val again = plan(listOf(chosen))
        assertTrue(again.write.isEmpty())
        val receipt = again.receipts(listOf(chosen), now).getJSONObject(0)
        assertEquals("personal", receipt.getString("state"))
        assertEquals(chosen.fire, receipt.getLong("at"))
        assertEquals(next.at, plan().write.single().fire)
        val reset = checkNotNull(chosen.withGroupReminder(chosen, view, null, now))
        assertFalse(reset.custom)
        assertEquals(next.at, reset.fire)
        assertEquals(0, reset.leadSeconds)
    }

    @Test
    fun aMovedOccurrenceKeepsItsAdvanceButANewOccurrenceUsesGroupTime() {
        val chosen = local()
        val moved = next.copy(at = next.at + 600_000, revision = 5)
        val changed = plan(listOf(chosen), moved).write.single()
        assertEquals(chosen.fire + 600_000, changed.fire)
        assertEquals(3930, changed.leadSeconds)
        assertTrue(changed.custom)
        assertEquals(5L, changed.slot)
        val other = moved.copy(id = "walk/next")
        val replacement = plan(listOf(chosen), other)
        assertEquals(moved.at, replacement.write.single().fire)
        assertFalse(replacement.write.single().custom)
        assertEquals(chosen, replacement.withdraw.single())
        val tooSoon = plan(listOf(chosen), next.copy(at = now + 50_000)).write.single()
        assertTrue(tooSoon.atStartInsteadOfLead)
        assertEquals(now + 50_000, tooSoon.fire)
        assertTrue(tooSoon.custom)
    }

    @Test
    fun matchingTheTargetCanAlsoBeAnExplicitPersonalChoiceOnSharedCalendars() {
        val item = next.copy(lead = 15, feed = "feed")
        val calendar = view.copy(groups = listOf(group.copy(events = listOf(item))))
        val seed = plan(event = item).write.single().copy(state = State.ARMED)
        val onTime =
            checkNotNull(seed.withGroupReminder(seed, calendar, 0, now)).copy(state = State.ARMED)
        assertTrue(onTime.custom)
        assertEquals(item.at, onTime.fire)
        val receipt = plan(listOf(onTime), item).receipts(listOf(onTime), now).getJSONObject(0)
        assertEquals("personal", receipt.getString("state"))
        val reset = checkNotNull(onTime.withGroupReminder(onTime, calendar, null, now))
        assertEquals(900, reset.leadSeconds)
        assertEquals(next.at - 900_000, reset.fire)
        assertFalse(reset.custom)
    }

    @Test
    fun staleEditsFriendChecksAndActiveChallengesStayUntouched() {
        for (wrong in
            listOf(
                view.copy(uid = "other"),
                view.copy(me = "other"),
                view.copy(groups = emptyList()),
                view.copy(restricted = true),
                view.copy(restored = true),
                view.copy(groups = listOf(group.copy(joined = false))),
            )) assertNull(row.withGroupReminder(row, wrong, 45, now))
        for (other in
            listOf(
                row.copy(source = "check:trail"),
                row.copy(source = ""),
                row.copy(source = "calendar"),
                row.copy(slot = 5),
                row.copy(start = row.start + 1000),
                row.copy(snoozes = 1),
                row.copy(state = State.DONE),
                row.copy(state = State.RINGING),
                row.copy(state = State.MISSED),
                row.copy(fire = now),
            )) assertNull(other.withGroupReminder(other, view, 45, now))
        assertNull(row.withGroupReminder(row.copy(fire = row.fire - 5000), view, 45, now))
        for (early in listOf(-1, 86_400, 9000, 9001)) assertNull(
            row.withGroupReminder(row, view, early, now),
        )
        for (active in
            listOf(
                local().copy(state = State.DONE),
                local().copy(state = State.RINGING),
                local().copy(snoozes = 1),
            )) {
            val changed = plan(listOf(active), next.copy(at = next.at + 60_000, revision = 5)).write
            assertEquals(active.fire, changed.firstOrNull()?.fire ?: active.fire)
        }
    }
}
