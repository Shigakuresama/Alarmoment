package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

/** The phone says that a group alarm is gone, also when the service no longer sends word of it. */
class LostAlarmsTest {
    private val now = 2_000_000L
    private val run = SharedAlarm("run", "alex", "Trail run", now + 1000, "UTC", 0, 0)
    private val start = SharedTime("run/once", 1, run.at, alarm = "run")
    private val club =
        AlarmGroup(
            "club",
            "Saturday club",
            "alex",
            "sam",
            1,
            0,
            true,
            alarms = listOf(run),
            events = listOf(start),
        )
    private val feed = SharedFeed("work", "alex", "source", "rule", 0, 1, now)
    private val shift = SharedTime("work/shift", 1, now + 1000, feed = "work")
    private val shared =
        club.copy(alarms = emptyList(), feeds = listOf(feed), events = listOf(shift))

    private fun view(vararg groups: AlarmGroup) = SharedView("id", "sam", groups.toList(), now)

    private fun lost(before: AlarmGroup, vararg after: AlarmGroup) =
        view(before).lostAlarms(view(*after), now)

    private fun AlarmGroup.emptied() =
        copy(alarms = emptyList(), feeds = emptyList(), events = emptyList())

    @Test
    fun aMissingGroupOrAlarmThatWasStillToRingIsLost() {
        assertTrue(lost(club))
        assertTrue(lost(club, club.copy(joined = false)))
        assertTrue(lost(club, club.emptied()))
        val weekly = club.copy(alarms = listOf(run.copy(at = now - 1000, days = 1)))
        assertTrue(lost(weekly, weekly.emptied()))
    }

    @Test
    fun whatRangOrWasNeverAcceptedIsNotLost() {
        assertFalse(lost(club, club))
        assertFalse(lost(club, club.copy(alarms = listOf(run.copy(title = "Hill run"), run))))
        val rang =
            club.copy(
                alarms = listOf(run.copy(at = now)),
                events = listOf(start.copy(at = now)),
            )
        assertFalse(lost(rang, rang.emptied()))
        assertFalse(lost(club.copy(joined = false)))
    }

    @Test
    fun aSharedCalendarIsLostWhenItIsTakenOutButNotWhenItMoves() {
        val another = listOf(feed.copy(rule = "another"))
        assertTrue(lost(shared, shared.emptied()))
        assertTrue("Shares less", lost(shared, shared.copy(feeds = another, events = emptyList())))
        assertFalse("Shares more", lost(shared, shared.copy(feeds = another)))
        // Its owner deletes and moves events all the time.
        assertFalse(lost(shared, shared.copy(events = emptyList())))
        val over = shared.copy(events = listOf(shift.copy(at = now)))
        assertFalse(lost(over, over.emptied()))
        val mine = shared.copy(feeds = listOf(feed.copy(by = "sam")))
        assertFalse("Their own calendar still rings", lost(mine, mine.emptied()))
    }

    @Test
    fun anAlarmThatSomeoneStoppedBeforeItsTimeIsNotLost() {
        // It can ring an hour before the event, or earlier still on a phone that asks for it.
        for ((group, time) in listOf(shared to shift, club to start)) {
            fun after(name: String, state: String) =
                lost(
                    group.copy(
                        receipts = listOf(PhoneReceipt(name, time.id, 1, now - 1000, state, now)),
                    ),
                    group.emptied(),
                )
            assertFalse(after("sam", "stopped"))
            assertTrue("It rings once more", after("sam", "snoozed"))
            assertTrue("Someone else stopped theirs", after("alex", "stopped"))
        }
    }

    @Test
    fun aCheckInIsLostWhenTheFriendCancelsIt() {
        val check = SharedCheck("check", "sam", "Early train", now + 1000, "accepted", 1)
        fun after(before: SharedCheck, vararg left: SharedCheck) =
            lost(club.copy(checks = listOf(before)), club.copy(checks = left.toList()))
        assertTrue(after(check, check.copy(state = "cancelled")))
        assertTrue("The service has forgotten it", after(check))
        assertFalse(after(check, check.copy(revision = 2)))
        assertFalse("It is over", after(check.copy(at = now)))
        assertFalse("It rings on the other phone", after(check.copy(by = "alex")))
        assertFalse("Nobody has accepted it", after(check.copy(state = "pending")))
    }

    @Test
    fun aPersonKnowsWhatTheirOwnChangeEnds() {
        val team =
            AlarmGroup(
                "team",
                "Runners",
                "sam",
                "alex",
                1,
                0,
                true,
                team = true,
                members = listOf(GroupMember("alex", true), GroupMember("kai", true)),
            )
        val book = club.copy(id = "book", owner = "robin")
        val all = view(club, team, book)
        assertEquals(emptySet<String>(), all.endedBy(null))
        assertEquals(emptySet<String>(), all.endedBy(groupAction("invitations", "muted" to true)))
        assertEquals(setOf("club"), all.endedBy(club.action("remove", "alarm" to "run")))
        // Blocking someone ends every group with them.
        assertEquals(setOf("club", "team"), all.endedBy(club.action("block")))
        assertEquals(setOf("team"), all.endedBy(team.action("block", "member" to "kai")))
    }
}
