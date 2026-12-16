package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AssistantAdvanceTest {
    private val now = ZonedDateTime.of(2026, 12, 15, 19, 5, 0, 0, ZoneId.of("America/Los_Angeles"))

    private fun parse(text: String, previous: AlarmIdea? = null) =
        AlarmInterpreter.parse(text, now, true, previous)

    @Test
    fun aPreciseAdvanceKeepsTheIntendedTargetDateAcrossMidnight() {
        val idea =
            checkNotNull(
                parse(
                    "Mañana a las 00:15 con 1 hora, 5 minutos y 30 segundos de anticipación para correr",
                ),
            )
        assertEquals("correr", idea.title)
        assertEquals("00:15", idea.clock)
        assertEquals(now.toLocalDate().plusDays(1).toEpochDay(), idea.scheduledDay)
        assertEquals(3930, idea.leadSeconds)
        val fire = idea.ringAt(now.toInstant().toEpochMilli(), now.zone)
        assertEquals(now.withHour(23).withMinute(9).withSecond(30).toInstant().toEpochMilli(), fire)
        val en =
            checkNotNull(
                parse(
                    "Tomorrow at 12:15 AM for running with 1 hour 5 minutes and 30 seconds early",
                ),
            )
        assertEquals(idea.leadSeconds, en.leadSeconds)
        assertEquals(idea.clock, en.clock)
        assertEquals("running", en.title)
    }

    @Test
    fun periodQuestionAndFollowUpsDoNotLoseAdvanceOrRepeats() {
        val text =
            "De lunes a viernes a las siete y media con 45 segundos de antelación para el trabajo"
        val choices = checkNotNull(AlarmInterpreter.choices(text))
        val first = checkNotNull(parse(choices.first))
        assertEquals("07:30", first.clock)
        assertEquals(31, first.days)
        assertEquals(45, first.leadSeconds)
        assertEquals("el trabajo", first.title)
        assertEquals(first.copy(clock = "19:30"), parse(choices.second))
        val changed = checkNotNull(parse("Usar memoria", first))
        assertEquals(first.copy(task = Task.MEMORY, explicitTask = true), changed)
        val earlier = checkNotNull(parse("15 minutos antes", changed))
        assertEquals(changed.copy(clock = "07:15"), earlier)
        assertEquals(changed.copy(leadSeconds = 90), parse("90 seconds early", changed))
        assertEquals(
            changed.copy(leadSeconds = 300),
            parse("con cinco minutos de anticipación", changed),
        )
        assertEquals(changed.copy(leadSeconds = 0), parse("Sin anticipación", changed))
        assertEquals(changed.copy(leadSeconds = 0), parse("On time", changed))
        assertEquals(0, parse("In 15 minutes", changed)?.leadSeconds)
    }

    @Test
    fun aClockAndExplicitOffsetMustBeUnambiguousAndInTheFuture() {
        assertEquals(90, parse("At 9 am 90 seconds early")?.leadSeconds)
        assertEquals(90, parse("A las 09:00 un minuto y treinta segundos antes")?.leadSeconds)
        assertEquals(5400, parse("At 9 am 90 min early")?.leadSeconds)
        assertEquals(86399, parse("Every day at noon 23h59m59s early")?.leadSeconds)
        for (text in
            listOf(
                "Today at 7:10 pm 10 min early",
                "At 9 am with 24 hours early",
                "A las 7 am con 1 hora y 60 minutos de anticipación",
                "At 10 am 20 min early and 50 min early",
                "At 10 am with 40 seconds and 3 minutes early",
                "At noon 1h30m90s early",
                "A las 7 am con 1 minuto y 10 minutos de anticipación",
                "At 10 am or 11 am with 1 minute early",
                "in 10 minutes 15 minutes early",
            )) assertNull(text, parse(text))
    }

    @Test
    fun advancesConsumeWholeAmountsAndNeverGuessFromTheLastWord() {
        for ((phrase, seconds) in
            mapOf(
                "with half an hour early" to 1800,
                "con media hora antes" to 1800,
                "con un cuarto de hora de anticipación" to 900,
                "a quarter of an hour early" to 900,
                "twenty five minutes early" to 1500,
                "twenty-five minutes in advance" to 1500,
                "con veinticinco minutos antes" to 1500,
                "with half an hour and ten seconds early" to 1810,
            )) {
            val request = "Tomorrow at 7 am $phrase"
            assertEquals(request, seconds, parse(request)?.leadSeconds)
            assertEquals(request, "07:00", parse(request)?.clock)
        }
        for (phrase in
            listOf(
                "one hundred five minutes early",
                "three quarters of an hour early",
                "one and a half hours early",
                "an hour and twenty minutes and ten minutes early",
                "half an hour early and a quarter of an hour early",
                "one hour and thirty",
                "1.5 minutes early",
                "thirteen minutes early",
            )) assertNull(phrase, parse("Tomorrow at 7 am with $phrase"))
    }
}
