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
    fun showTheCategoryOnceWithoutAnAccountInTheAlarmList() {
        val office = CalendarChoice("office", 7, "Plans", "office@example.invalid", true, true)
        val home = office.copy(id = "home", local = 8, account = "home@example.invalid")
        val named = view.copy(choices = listOf(home, office))
        assertEquals("Árboles · Plans", named.alarmSourceText(calendar))
        assertEquals("Plans", named.alarmSourceText(calendar, groupedByCategory = true))
        assertEquals("Trabajo", named.alarmSourceText(alarm))
        assertNull(named.alarmSourceText(alarm, groupedByCategory = true))
        assertNull(named.alarmSourceText(shared))
        val same = named.copy(choices = listOf(office.copy(name = "Árboles")))
        assertEquals("Árboles", same.alarmSourceText(calendar))
        assertNull(same.alarmSourceText(calendar, groupedByCategory = true))
    }

    @Test
    fun savingAnEditRelaxesOnlyFiltersThatWouldHideIt() {
        val options =
            HomeOptions(AlarmLayout.CATEGORY, true, AlarmOrigin.PERSONAL, work.id, " cafe ", true)
        val saved = alarm.copy(title = "Café mañana", completedAt = now, daily = true, days = 127)
        assertEquals(options, options.afterPersonalEdit(saved, now, zone))
        assertEquals(
            options.copy(query = ""),
            options.afterPersonalEdit(saved.copy(title = "Mañana"), now, zone),
        )
        assertEquals(
            options.copy(category = null),
            options.afterPersonalEdit(saved.copy(categoryId = hobby.id), now, zone),
        )
        val ungrouped = options.copy(category = "")
        assertEquals(
            ungrouped,
            ungrouped.afterPersonalEdit(saved.copy(categoryId = ""), now, zone),
        )
        assertEquals(
            options.copy(completedToday = false),
            options.afterPersonalEdit(saved, now + 3600_000, zone),
        )
        assertEquals(
            options.copy(origin = AlarmOrigin.ALL),
            options.copy(origin = AlarmOrigin.SHARED).afterPersonalEdit(saved, now, zone),
        )
    }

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
    fun accentIndependentSearchCombinesWithOriginAndCategoryWithoutChangingDelivery() {
        val appointment = calendar.copy(title = "Preparar el café")
        val data = view.copy(alarms = view.alarms - calendar + appointment)
        val options =
            HomeOptions(
                layout = AlarmLayout.CATEGORY,
                byName = true,
                query = " CAFE  ",
                category = hobby.id,
                origin = AlarmOrigin.CALENDAR,
            )
        val selected = presentHome(data, options, false, now, zone = zone)
        assertEquals(appointment, selected.upcoming.single().rows.single())
        assertEquals(alarm, selected.schedule.next)
        assertTrue(selected.nextOutside)
        assertEquals(listOf(failed), selected.schedule.attention)
        assertEquals(HomeOptions(AlarmLayout.CATEGORY, true), options.clearFilter())
        assertTrue(
            presentHome(data, options.copy(category = work.id), false, now, zone = zone).noMatches,
        )
        assertFalse(HomeOptions(query = "   ").filtered)
    }

    @Test
    fun completionBelongsToTheLocalDayOfTheAnswerAndDoesNotDuplicateTomorrow() {
        val daily =
            alarm.copy(
                id = "daily",
                fire = now + 86400000L,
                start = now + 86400000L,
                daily = true,
                days = 127,
                completedAt = now - 5000,
            )
        val lastNight = alarm.copy(id = "previous", completedAt = now - 86400000L)
        val once =
            alarm.copy(
                id = "once",
                state = State.DONE,
                fire = now - 20000,
                completedAt = now - 8000,
            )
        val missed = once.copy(id = "missed", state = State.MISSED, completedAt = 0L)
        val data = view.copy(alarms = listOf(alarm, daily, once, missed, lastNight))
        for (layout in AlarmLayout.entries) {
            val filter = HomeOptions(layout, completedToday = true)
            val selected = presentHome(data, filter, false, now, zone = zone)
            assertEquals(alarm, selected.schedule.next)
            assertEquals(listOf(daily), selected.upcoming.flatMap { it.rows })
            assertEquals(listOf(once), selected.recent)
            val tomorrow = presentHome(data, filter, false, now + 3600000, zone = zone)
            assertTrue(tomorrow.noMatches)
            assertTrue(tomorrow.recent.isEmpty())
        }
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

    @Test
    fun aRepeatingAlarmStoppedTodayStaysInTheMainListAtItsNextTime() {
        val stopped =
            alarm.copy(
                id = "stopped",
                fire = now + 86400000L,
                start = now + 86400000L,
                daily = true,
                days = 127,
                completedAt = now - 5000,
            )
        assertTrue(stopped.stoppedToday(now, zone))
        // A one-time alarm, a calendar alarm or yesterday's answer isn't “stopped today”.
        assertFalse(stopped.copy(daily = false, days = 0).stoppedToday(now, zone))
        assertFalse(stopped.copy(source = "office").stoppedToday(now, zone))
        assertFalse(stopped.copy(completedAt = now - 86400000L).stoppedToday(now, zone))
        assertFalse(stopped.copy(state = State.PAUSED).stoppedToday(now, zone))
        assertFalse(stopped.stoppedToday(now + 3600000, zone))
        val data = view.copy(alarms = listOf(alarm, calendar, shared, stopped))
        for (layout in AlarmLayout.entries) {
            val home = presentHome(data, HomeOptions(layout), false, now, zone = zone)
            val listed = home.upcoming.flatMap { it.rows } + listOfNotNull(home.schedule.next)
            assertEquals(layout.name, 1, listed.count { it.id == stopped.id })
            assertTrue(stopped.editableFor(null))
        }
    }
}
