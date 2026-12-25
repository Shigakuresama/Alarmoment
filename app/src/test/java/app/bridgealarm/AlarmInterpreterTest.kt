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
        assertEquals("Work", first.title)
        assertEquals(Task.SIMPLE, first.task)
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
        val short = "5 minutes before my next meeting"
        assertNull(AlarmInterpreter.choices(short))
        assertEquals("10:55", AlarmInterpreter.parse(short, now, false, nextEvent = event)!!.clock)
        assertNull(AlarmInterpreter.parse(short, now, false))
    }

    @Test
    fun enteringJustANewClockKeepsTheDateRepeatLabelAndChallenge() {
        val tomorrow = parse("Tomorrow at 8 am for work with math")!!
        val night = parse("8:15 pm", tomorrow)!!
        assertEquals(tomorrow.copy(clock = "20:15"), night)
        val weekly = parse("Weekdays at 07:30 for school with math")!!
        assertEquals(
            weekly.copy(clock = "08:45", task = Task.MEMORY),
            parse("A las 08:45 con memoria", weekly),
        )
        assertEquals(
            weekly.copy(clock = "08:45", days = 96),
            parse("Weekends at 08:45", weekly),
        )
        assertNull(parse("7 pm or 8 pm", tomorrow))
    }

    @Test
    fun mixedDurationsAreOneRequestInEitherLanguage() {
        assertEquals("20:25", parse("in 1 hour and 20 minutes")!!.clock)
        assertEquals("20:35", parse("en una hora y media")!!.clock)
        assertEquals("20:35", parse("In an hour and a half with math")!!.clock)
        assertEquals("19:35", parse("en media hora")!!.clock)
        assertEquals("19:35", parse("in half an hour")!!.clock)
        val midnight = parse("dentro de 4 horas y 55 minutos")!!
        assertEquals("00:00", midnight.clock)
        assertEquals(today.plusDays(1).toEpochDay(), midnight.scheduledDay)
        val changed = parse("an hour later", midnight)!!
        assertEquals("01:00", changed.clock)
        assertEquals(midnight, parse("una hora antes", changed))
        val event = now.plusHours(4).toInstant().toEpochMilli()
        val next =
            AlarmInterpreter.parse(
                "An hour before my next meeting",
                now,
                false,
                nextEvent = event,
            )!!
        assertEquals("22:05", next.clock)
        assertTrue(next.fromEvent)
        for (bad in
            listOf(
                "in 1h 70 minutes",
                "en 2 horas a las 9 am",
                "in 1 hour plus 8 hours",
                "in 0 hours",
                "in 8 days",
                "in 1 hour or in 1 hour",
                "in 170 hours",
                "in 20 minutes at noon",
            )) {
            assertNull(bad, parse(bad))
        }
    }

    @Test
    fun scheduleWordsDoNotBecomeLabelsOrLoseTheMiddleOfTheWeek() {
        assertEquals("Wake up", parse("Wake me up for tomorrow at 7 AM")!!.title)
        assertEquals(
            "Despertar",
            AlarmInterpreter.parse("Despiértame para mañana a las 7 am", now, true)!!.title,
        )
        assertEquals(
            "Gardening",
            parse("Set an alarm for December 20 at 06:30 for gardening")!!.title,
        )
        assertEquals("Yoga", parse("For tomorrow at 6 am for yoga")!!.title)
        assertEquals("El trabajo", parse("Mañana a las 07:15 para el trabajo")!!.title)
        assertEquals(31, parse("Monday-Friday at 7:30 AM")!!.days)
        assertEquals(14, parse("Tuesday–Thursday at 7:30 AM")!!.days)
        assertEquals(31, parse("Lunes a viernes a las 7:30")!!.days)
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

    @Test
    fun wordsWithoutAChallengeUseTheDefaultOne() {
        for (text in listOf("Weekdays at 7 am for work", "at 6 am for the gym", "at 10 pm to sleep")) {
            val plain = parse(text)!!
            assertEquals(text, Task.SIMPLE, plain.task)
            assertFalse(text, plain.explicitTask)
            val starred = AlarmInterpreter.parse(text, now, false, usual = Task.QR)!!
            assertEquals(text, Task.QR, starred.task)
            assertFalse(text, starred.explicitTask)
        }
        val named = AlarmInterpreter.parse("at 6 am with math", now, false, usual = Task.QR)!!
        assertEquals(Task.MATH, named.task)
        assertTrue(named.explicitTask)
    }

    @Test
    fun theNewAlarmEditorExamplesFillADraftInBothLanguages() {
        for ((text, spanish) in
            listOf(
                "Weekdays at 7 am with memory" to false,
                "De lunes a viernes a las 7 de la mañana con memoria" to true,
            )) {
            val idea = AlarmInterpreter.parse(text, now, spanish)
            assertNotNull(text, idea)
            assertEquals(text, "07:00", idea!!.clock)
            assertEquals(text, Pattern.WEEKDAYS.days, idea.days)
            assertEquals(text, Task.MEMORY, idea.task)
            assertTrue(text, idea.explicitTask)
        }
        // Without a period the editor asks Morning or evening? instead of guessing.
        assertNull(AlarmInterpreter.parse("Weekdays at 7 with memory", now, false))
        assertNotNull(AlarmInterpreter.choices("Weekdays at 7 with memory"))
    }
}
