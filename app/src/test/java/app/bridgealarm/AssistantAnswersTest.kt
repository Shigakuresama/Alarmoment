package app.bridgealarm

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantAnswersTest {
    private val zone = ZoneId.of("America/New_York")

    // Monday, December 21, 2026.
    private fun at(day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private val now = at(21, 12)

    private fun row(title: String, fire: Long, source: String = "", state: State = State.ARMED) =
        Alarm(title, title, fire, Task.SIMPLE, source, state = state)

    private fun daily(title: String, fire: Long, clock: String, days: Int = 127) =
        row(title, fire).copy(daily = true, days = days, clock = clock)

    private fun List<Alarm>.titles(day: Int? = null) =
        saved(day?.let { LocalDate.of(2026, 12, it) }, now, zone = zone).map { it.title }

    @Test
    fun everythingSavedComesNextFirstAndPausedLast() {
        val rows =
            listOf(
                row("Paused", at(21, 13), state = State.PAUSED),
                row("Friday", at(25, 9)),
                daily("Every day", at(22, 7), "07:00"),
                row("Meeting", at(21, 15), source = "work"),
                row("Finished", at(21, 9), state = State.DONE),
            )
        assertEquals(listOf("Meeting", "Every day", "Friday", "Paused"), rows.titles())
    }

    @Test
    fun oneDayListsOnlyWhatStillRingsThen() {
        val rows =
            listOf(
                daily("Morning", at(22, 7), "07:00"),
                daily("Evening", at(21, 21), "21:00"),
                daily("Weekends", at(26, 9), "09:00", days = 96),
                row("Dentist", at(23, 8, 30), source = "work"),
                row("Paused", at(23, 6), state = State.PAUSED),
            )
        // The morning alarm already rang today, so its next time is tomorrow.
        assertEquals(listOf("Evening"), rows.titles(21))
        assertEquals(listOf("Morning", "Evening"), rows.titles(22))
        assertEquals(listOf("Morning", "Dentist", "Evening"), rows.titles(23))
        assertEquals(listOf("Morning", "Weekends", "Evening"), rows.titles(26))
    }

    @Test
    fun aSkippedDayIsNotListed() {
        val skipped = checkNotNull(daily("Gym", at(22, 7), "07:00").skipOnce(now, zone))
        assertEquals(emptyList<String>(), listOf(skipped).titles(22))
        assertEquals(listOf("Gym"), listOf(skipped).titles(23))
    }

    @Test
    fun aNamedAlarmIsListedHoweverFarAwayItIs() {
        val rows = List(30) { row("Class $it", at(22, 8) + it * 60_000L) } + row("Gimnasio", at(28, 8))
        assertEquals(8, rows.listedFor("What do I have?").size)
        assertEquals(
            rows.take(8) + rows.last(),
            rows.listedFor("¿Puedes borrar la del GIMNASIO?"),
        )
        assertEquals("A word they all share", 16, rows.listedFor("Move my class").size)
    }
}
