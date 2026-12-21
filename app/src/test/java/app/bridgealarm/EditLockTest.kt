package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class EditLockTest {
    private val now = 1_800_000_000_000L
    private val alarm =
        Alarm("walk", "Bring the water", now + 3_600_000L, Task.MATH, state = State.ARMED)

    @Test
    fun anUnlockedAlarmStaysEditable() {
        assertFalse(alarm.editsLocked(now))
        assertFalse(alarm.copy(fire = now + 60_000L).editsLocked(now))
    }

    @Test
    fun theLockStartsExactlyAtItsWindow() {
        val locked = alarm.copy(lockEditsMinutes = 30)
        assertFalse(locked.editsLocked(now))
        assertFalse(locked.editsLocked(locked.fire - 30 * 60_000L - 1))
        assertTrue(locked.editsLocked(locked.fire - 30 * 60_000L))
        assertTrue(locked.editsLocked(locked.fire - 1))
        assertTrue(alarm.copy(lockEditsMinutes = 60).editsLocked(now))
        assertTrue(alarm.copy(lockEditsMinutes = 120).editsLocked(now))
    }

    @Test
    fun lockImmediatelyHoldsUntilItRings() {
        val locked = alarm.copy(lockEditsMinutes = LOCK_UNTIL_RINGS)
        assertTrue(locked.editsLocked(now))
        assertTrue(locked.copy(state = State.DETECTED).editsLocked(now))
        // Answered: a one-time alarm is done and unlocked.
        assertFalse(locked.copy(state = State.DONE, completedAt = now).editsLocked(now))
        // Paused alarms aren't active, so nothing is locked.
        assertFalse(locked.copy(state = State.PAUSED).editsLocked(now))
    }

    @Test
    fun aLockedRepeatOpensBrieflyAfterEachAnswer() {
        val daily =
            alarm.copy(lockEditsMinutes = LOCK_UNTIL_RINGS, daily = true, days = 127, clock = "07:00")
        assertTrue(daily.editsLocked(now))
        val answered = daily.copy(completedAt = now - 60_000L)
        assertFalse(answered.editsLocked(now))
        assertTrue(answered.editsLocked(now - 60_000L + EDIT_WINDOW_AFTER_ANSWER_MS))
    }

    @Test
    fun aStrictAlarmIsLockedWhileItRings() {
        val ringing = alarm.copy(state = State.RINGING, fire = now - 5_000L)
        assertFalse(ringing.editsLocked(now))
        assertTrue(ringing.copy(strictAccountability = true).editsLocked(now))
        // Strict alone doesn't lock edits before it rings.
        assertFalse(alarm.copy(strictAccountability = true).editsLocked(now))
    }

    @Test
    fun presetsAndLabelsInBothLanguages() {
        assertEquals(listOf(0, 15, 30, 60, 120, -1), editLockPresets)
        val saved = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.ENGLISH)
            assertEquals(
                listOf("Off", "15 min before", "30 min before", "1 h before", "2 h before", "Lock immediately until it rings"),
                editLockPresets.map(::editLockLabel),
            )
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("es"))
            assertEquals("Desactivado", editLockLabel(0))
            assertEquals("15 min antes", editLockLabel(15))
            assertEquals("2 h antes", editLockLabel(120))
            assertEquals("Bloquear hasta que suene", editLockLabel(-1))
        } finally {
            java.util.Locale.setDefault(saved)
        }
    }
}
