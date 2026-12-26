package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

/** The phone says that a group alarm is gone, also when the service no longer sends word of it. */
class LostAlarmsTest {
    private val now = 2_000_000L
    private val run = SharedAlarm("run", "alex", "Trail run", now + 1000, "UTC", 0, 0)
    private val club =
        AlarmGroup("club", "Saturday club", "alex", "sam", 1, 0, true, alarms = listOf(run))

    private fun view(vararg groups: AlarmGroup) = SharedView("id", "sam", groups.toList(), now)

    private fun lost(before: AlarmGroup, vararg after: AlarmGroup) =
        view(before).lostAlarms(view(*after), now)

    @Test
    fun aMissingGroupOrAlarmThatWasStillToRingIsLost() {
        assertTrue(lost(club))
        assertTrue(lost(club, club.copy(joined = false)))
        assertTrue(lost(club, club.copy(alarms = emptyList())))
        val weekly = club.copy(alarms = listOf(run.copy(at = now - 1000, days = 1)))
        assertTrue(lost(weekly, weekly.copy(alarms = emptyList())))
    }

    @Test
    fun whatRangOrWasNeverAcceptedIsNotLost() {
        assertFalse(lost(club, club))
        assertFalse(lost(club, club.copy(alarms = listOf(run.copy(title = "Hill run"), run))))
        val rang = club.copy(alarms = listOf(run.copy(at = now)))
        assertFalse(lost(rang, rang.copy(alarms = emptyList())))
        assertFalse(lost(club.copy(joined = false)))
    }
}
