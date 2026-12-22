package app.bridgealarm

import java.util.Locale
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class DeleteAlarmTest {
    private val previous = Locale.getDefault()

    @Before fun english() = Locale.setDefault(Locale.US)

    @After fun restore() = Locale.setDefault(previous)

    private val once = Alarm("walk", "Bring the water", 1_800_000_000_000L, Task.MATH, state = State.ARMED)
    private val daily = once.copy(daily = true, days = 127, clock = "07:00")

    private fun Alarm.lines(paused: Boolean = false, check: Boolean = false) =
        deleteSummary(paused, check, { "Fri 7:00 AM" }, { "7:00 AM" })

    @Test
    fun eachStateSaysWhatIsRemoved() {
        assertEquals(listOf("Rings once: Fri 7:00 AM."), once.lines())
        val repeat = daily.lines()
        assertEquals("Daily · 7:00 AM", repeat.first())
        assertEquals("This removes every future ring.", repeat.last())
        assertTrue(once.copy(snoozes = 1).lines().single().contains("It rings next: Fri 7:00 AM"))
        assertTrue(daily.copy(snoozes = 1).lines().contains("This removes every future ring."))
        assertTrue(daily.copy(state = State.PAUSED).lines(paused = true).contains("This alarm is paused."))
        assertEquals("Its wake-up check will also be removed.", daily.lines(check = true).last())
    }
}
