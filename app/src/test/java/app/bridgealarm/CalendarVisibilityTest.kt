package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class CalendarVisibilityTest {
    @Test
    fun hidingEvenTheLastCalendarOnlyChangesTheBrowser() {
        val ids = listOf("work", "home")
        val all =
            ViewData(
                choices =
                    ids.mapIndexed { i, id ->
                        CalendarChoice(id, i.toLong(), "Daily", id, true, false)
                    },
                sources = ids.map { Source(it, Mode.TIMED, 0, Task.MATH) },
                alarms = ids.map { Alarm(it, "Test", 1234, Task.MATH, source = it) },
                links = mapOf("work" to "test"),
            )
        val shown = all.calendarDisplay(setOf("work"))
        assertEquals(listOf("home"), shown.choices.map { it.id })
        assertEquals(listOf("home"), shown.sources.map { it.id })
        assertEquals(listOf("home"), shown.alarms.map { it.source })
        assertEquals(all.links, shown.links)
        assertTrue(all.calendarDisplay(ids.toSet()).alarms.isEmpty())
        assertSame(all, all.calendarDisplay(emptySet()))
        assertEquals(2, all.alarms.size)
        assertEquals(2, all.sources.size)
    }
}
