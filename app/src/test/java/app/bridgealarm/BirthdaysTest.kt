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

    @Test
    fun aContactThatChangesOrGoesTakesItsAlarmWithIt() {
        val now = at(2026, 12, 21)
        val source = birthdaySource()
        val calendar =
            CalendarChoice(
                CONTACT_BIRTHDAYS,
                -1L,
                "Birthdays from contacts",
                "This phone",
                sync = true,
                primary = false,
                deviceOnly = true,
                accountTypeBucket = AccountTypeBucket.LOCAL,
            )
        fun sync(people: List<ContactBirthday>, saved: List<Alarm>, time: Long): List<Alarm> {
            val scan = birthdayScan(people, time, saved, zone)
            val changes = CalendarPlanner.changes(listOf(ReadCalendar(source, calendar, scan)), saved, time)
            val rows = saved.associateBy { it.id }.toMutableMap()
            for (change in changes) rows[change.next.id] = change.next
            return rows.values.toList()
        }
        fun dates(rows: List<Alarm>) = rows.filter { it.active }.map { it.slot }.sorted()

        val first =
            sync(
                listOf(person(MonthDay.of(12, 28), "a"), person(MonthDay.of(12, 30), "b")),
                emptyList(),
                now,
            )
        assertEquals(listOf(utcDay(2026, 12, 28), utcDay(2026, 12, 30)), dates(first))
        // One birthday moves to the 29th and the other contact is deleted.
        val later = listOf(person(MonthDay.of(12, 29), "a"))
        val second = sync(later, first, now + 60_000)
        val third = sync(later, second, now + 1_000_000)
        assertEquals(listOf(utcDay(2026, 12, 29)), dates(third))
    }

    @Test
    fun lostAccessNamesThePermissionThatKeepsItCurrent() {
        fun source(id: String) = Source(id, Mode.TIMED, 0, Task.PHRASE)
        assertTrue(permissionNote(listOf(source(CONTACT_BIRTHDAYS))).contains("contacts"))
        assertTrue(permissionNote(listOf(source(CONTACT_BIRTHDAYS), source("work"))).contains("calendar"))
        assertEquals("", permissionNote(emptyList()))
    }
}
