package app.bridgealarm

import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class HomePresentationTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val now = ZonedDateTime.parse("2026-12-16T23:30:00-08:00").toInstant().toEpochMilli()
    private val work = Category("work", "Trabajo", 0, "work")
    private val hobby = Category("play", "Árboles", 1, "leaf")
    private val alarm =
        Alarm(
            "a",
            "Morning",
            now + 600000,
            Task.MATH,
            state = State.ARMED,
            clock = "23:40",
            categoryId = work.id,
        )
    private val calendar =
        alarm.copy(
            id = "c",
            title = "Zinc",
            categoryId = "",
            source = "office",
            start = now + 2200000,
            fire = now + 1000000,
        )
    private val shared =
        alarm.copy(
            id = "s",
            title = "Train",
            categoryId = "",
            source = "group:train",
            start = now + 1200000,
            fire = now + 1200000,
        )
    private val paused = alarm.copy(id = "p", state = State.PAUSED)
    private val failed = alarm.copy(id = "e", fire = now + 1000, state = State.ERROR)
    private val view =
        ViewData(
            alarms = listOf(shared, calendar, failed, alarm, paused),
            links = mapOf("office" to hobby.id),
            categories = listOf(work, hobby),
        )

    private fun home(options: HomeOptions) =
        presentHome(view, options, false, now, Locale.forLanguageTag("es"), zone)

    @Test
    fun everyModeShowsEachUpcomingAlarmOnceAndKeepsUrgentFailures() {
        for (layout in AlarmLayout.entries) {
            val model = home(HomeOptions(layout))
            val rendered =
                listOfNotNull(model.schedule.next.takeIf { model.featured }) +
                    model.upcoming.flatMap { it.rows }
            assertEquals(
                listOf(alarm, calendar, shared).map { it.id },
                rendered.map { it.id }.sorted(),
            )
            assertEquals(listOf(failed), model.schedule.attention)
            assertEquals(listOf(paused), model.paused)
        }
    }

    @Test
    fun filtersNeverAlterThePhoneScheduleAndRemovedCategoriesReset() {
        val options = HomeOptions(category = hobby.id)
        val filtered = home(options)
        assertEquals(alarm, filtered.schedule.next)
        assertTrue(filtered.nextOutside)
        assertFalse(filtered.featured)
        assertEquals(listOf(calendar), filtered.upcoming.single().rows)
        assertTrue(filtered.paused.isEmpty())
        assertFalse(filtered.noMatches)
        assertTrue(home(options.copy(origin = AlarmOrigin.SHARED)).noMatches)
        assertEquals(home(HomeOptions()), home(options.copy(category = "gone")))
        assertEquals(listOf(shared), home(options.copy(category = "")).upcoming.single().rows)
    }

    @Test
    fun eventDayUsesAppointmentDateEvenWhenTheAlarmRingsTheNightBefore() {
        val groups = home(HomeOptions(layout = AlarmLayout.EVENT)).upcoming
        assertEquals(listOf(alarm, shared), groups.first().rows)
        assertEquals(listOf(calendar), groups.last().rows)
        assertNotEquals(calendar.fire.localDay(zone), groups.last().eventDay)
        assertEquals(calendar.start.localDay(zone), groups.last().eventDay)
    }

    @Test
    fun categoriesUseLocaleOrderingWithUngroupedLast() {
        val grouped = home(HomeOptions(layout = AlarmLayout.CATEGORY))
        assertEquals(listOf(hobby, work, null), grouped.upcoming.map { it.category })
        val cards = home(HomeOptions(byName = true))
        assertEquals(listOf(shared, calendar), cards.upcoming.single().rows)
    }
}
