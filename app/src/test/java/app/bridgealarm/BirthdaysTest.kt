package app.bridgealarm

import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class BirthdaysTest {
    private val zone = ZoneId.of("America/Los_Angeles")

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12) =
        ZonedDateTime.of(LocalDate.of(year, month, day), LocalTime.of(hour, 0), zone)
            .toInstant()
            .toEpochMilli()

    private fun utcDay(year: Int, month: Int, day: Int) =
        LocalDate.of(year, month, day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun person(day: MonthDay, key: String = "k1", name: String = "Robin") =
        ContactBirthday(key, name, day)

    @Test
    fun readsTheDateFormatsContactsUse() {
        val day = MonthDay.of(12, 26)
        for (text in listOf("1990-12-26", "--12-26", "19901226", "--1226", "1990-12-26T00:00:00.000Z"))
            assertEquals(text, day, parseBirthday(text))
        for (text in listOf("", "December 26", "1990-13-01", "--02-30", "12/26/1990"))
            assertNull(text, parseBirthday(text))
    }

    @Test
    fun listsTheNextBirthdayAsAnAllDayDateWithinSixWeeks() {
        val events = birthdayEvents(listOf(person(MonthDay.of(12, 26))), at(2026, 12, 21), zone)
        val event = events.single()
        assertEquals(utcDay(2026, 12, 26), event.start)
        assertEquals(event.start, event.slot)
        assertTrue(event.allDay)
        assertEquals("Robin's birthday", event.title)
    }

    @Test
    fun includesTodayAndCrossesTheNewYear() {
        val people = listOf(person(MonthDay.of(12, 21), "a"), person(MonthDay.of(1, 5), "b"))
        val starts = birthdayEvents(people, at(2026, 12, 21, 23), zone).map { it.start }
        assertEquals(setOf(utcDay(2026, 12, 21), utcDay(2027, 1, 5)), starts.toSet())
    }

    @Test
    fun leavesOutDatesFurtherThanFortyFiveDaysAway() {
        assertTrue(birthdayEvents(listOf(person(MonthDay.of(3, 1))), at(2026, 12, 21), zone).isEmpty())
    }

    @Test
    fun aLeapDayBirthdayRingsOnTheTwentyEighthOtherYears() {
        val events = birthdayEvents(listOf(person(MonthDay.of(2, 29))), at(2027, 2, 1), zone)
        assertEquals(utcDay(2027, 2, 28), events.single().start)
    }

    @Test
    fun duplicateContactRowsMakeOneEventAndEachPersonKeepsAnIdentity() {
        val day = MonthDay.of(12, 26)
        val people = listOf(person(day, "a", "Robin"), person(day, "a", "Robin"), person(day, "b", "Sam"))
        val events = birthdayEvents(people, at(2026, 12, 21), zone)
        assertEquals(2, events.size)
        assertEquals(2, events.map { it.event }.distinct().size)
        val later = birthdayEvents(people, at(2026, 12, 25), zone)
        assertEquals(events.map { it.eventKey() }.toSet(), later.map { it.eventKey() }.toSet())
    }
}
