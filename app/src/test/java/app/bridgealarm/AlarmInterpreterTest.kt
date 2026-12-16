package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AlarmInterpreterTest {
    val now: ZonedDateTime =
        ZonedDateTime.of(2026, 12, 15, 19, 5, 0, 0, ZoneId.of("America/Los_Angeles"))
    private val today = now.toLocalDate()

    private fun parse(input: String, previous: AlarmIdea? = null) =
        AlarmInterpreter.parse(input, now, false, previous)

    @Test
    fun bilingualDurationsThenFollowUpChangeTheExistingDraft() {
        val first = parse("Ponme una alarma in 45 minutes with a math challenge.")!!
        assertEquals("19:50", first.clock)
        assertEquals(today.toEpochDay(), first.scheduledDay)
        assertEquals(Task.MATH, first.task)
        val later = parse("Move it 15 minutos later y cámbialo a memory challenge.", first)!!
        assertEquals(Task.MEMORY, later.task)
        assertEquals("20:05", later.clock)
        val tomorrow = parse("en 6 horas")!!
        assertEquals("01:05", tomorrow.clock)
        assertEquals(today.plusDays(1).toEpochDay(), tomorrow.scheduledDay)
    }

    @Test
    fun calendarDatesAndMixedLanguageDays() {
        val explicit =
            parse("Set an alarm para el 20 de diciembre at 6:30 AM con camera challenge.")!!
        assertEquals("06:30", explicit.clock)
        assertEquals(today.plusDays(5).toEpochDay(), explicit.scheduledDay)
        assertEquals(Task.PHOTO, explicit.task)
        assertEquals(explicit.scheduledDay, parse("December 20 at 6:30 am")!!.scheduledDay)
        val recurring =
            parse(
                "Despiértame every lunes, miércoles, and viernes at 7:15 AM with a phrase challenge.",
            )!!
        assertEquals(21, recurring.days)
        assertEquals("07:15", recurring.clock)
        assertEquals(Task.PHRASE, recurring.task)
        assertEquals(31, parse("De lunes a viernes a las 07:00 para la escuela")!!.days)
        assertEquals(96, parse("Weekends at 9 AM with a QR code")!!.days)
        assertEquals(Task.QR, parse("Weekends at 9 AM with a QR code")!!.task)
        assertEquals(127, parse("Every day at noon for lunch")!!.days)
        assertEquals("00:00", parse("a las 12 am")!!.clock)
    }

    @Test
    fun uncertainTimesMissingDatesOrImpossibleInputsNeverGuess() {
        val raw = "Alarma a las 8 with a math challenge."
        assertNull(parse(raw))
        val (morning, evening) = AlarmInterpreter.choices(raw)!!
        assertEquals("08:00", parse(morning)!!.clock)
        assertEquals("20:00", parse(evening)!!.clock)
        for (text in
            listOf(
                "Set a camera alarm para el próximo lunes.",
                "mañana",
                "at 27:50",
                "El 31 de febrero a las 7 AM",
                "9:67",
                "today at 7:30 AM",
                "7 pm or 8 pm",
                "in 0 minutes",
                "at 10 am with math and memory",
                "6 pm every day except Monday",
                "delete my 6 pm alarm",
            )) {
            assertNull(text, parse(text))
        }
    }

    @Test
    fun earlierHonorsWeekdayMaskAndKeepsLabel() {
        val first = parse("Weekdays at 7:30 AM for work")!!
        assertEquals("work", first.title)
        assertEquals(Task.MATH, first.task)
        val earlier = parse("15 minutes earlier", first)!!
        assertEquals("07:15", earlier.clock)
        assertEquals(31, earlier.days)
        assertEquals(first.title, earlier.title)
        assertEquals(Task.MEMORY, parse("use memory instead", earlier)!!.task)
        assertEquals("18:45", parse("mañana a las 6:45 de la tarde")!!.clock)
        assertEquals("07:00", parse("a las 7 de la mañana")!!.clock)
    }

    @Test
    fun visibleEventProducesSnapshotWithoutAnEventTitleOrIdentifier() {
        val event = now.plusDays(2).withHour(11).withMinute(0).toInstant().toEpochMilli()
        val es =
            AlarmInterpreter.parse(
                "30 minutos antes de mi próxima reunión",
                now,
                true,
                nextEvent = event,
            )!!
        val en =
            AlarmInterpreter.parse("30 min before my next event", now, false, nextEvent = event)!!
        assertTrue(es.fromEvent)
        assertEquals("10:30", es.clock)
        assertEquals(today.plusDays(2).toEpochDay(), es.scheduledDay)
        assertEquals(es.clock, en.clock)
        assertNull(parse("30 min before my next event"))
    }

    @Test
    fun explicitDatesNeverCollapseIntoAnEarlierDayOnEditOrTimeZoneChange() {
        val idea = parse("Tomorrow at 9:30 PM with memory")!!
        val current = now.toInstant().toEpochMilli()
        val first = manualTiming(null, idea.clock, 0, current, now.zone, idea.scheduledDay)
        val alarm =
            Alarm(
                "1",
                "Test",
                first.at,
                idea.task,
                clock = idea.clock,
                scheduledDay = idea.scheduledDay,
            )
        val edited = manualTiming(alarm, "21:45", 0, current, now.zone)
        assertEquals(
            today.plusDays(1).atTime(21, 45).atZone(now.zone).toInstant().toEpochMilli(),
            edited.at,
        )
        val other = ZoneId.of("America/New_York")
        assertEquals(
            today.plusDays(1).atTime(21, 30).atZone(other).toInstant().toEpochMilli(),
            alarm.nextLocal(current, other),
        )
        assertNull(AlarmInterpreter.parse("March 14 2027 at 2:30 am", now, true))
    }
}
