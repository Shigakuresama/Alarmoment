package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AssistantClockTest {
    private val now = ZonedDateTime.of(2026, 12, 15, 19, 5, 0, 0, ZoneId.of("America/Los_Angeles"))

    private fun parse(text: String) = AlarmInterpreter.parse(text, now, true)

    @Test
    fun quarterToTwelvePreservesNoonMidnightAndTheQuotedLabel() {
        val dinner =
            checkNotNull(parse("Tomorrow at quarter to twelve pm called \"Dinner at eight\""))
        assertEquals("11:45", dinner.clock)
        assertEquals("Dinner at eight", dinner.title)
        assertEquals("23:45", parse("Tomorrow at a quarter to 12 a.m.")?.clock)
        assertEquals("11:45", parse("A las doce menos cuarto p. m. con memoria")?.clock)
        assertEquals("23:45", parse("A las doce menos cuarto de la noche")?.clock)
        assertEquals("11:45", parse("At quarter to twelve in the morning")?.clock)
        assertEquals("12:45", parse("At quarter to one pm")?.clock)
        assertEquals("00:45", parse("A la una menos cuarto am")?.clock)
        assertEquals("23:45", parse("At eleven forty-five pm")?.clock)
        val choices = checkNotNull(AlarmInterpreter.choices("At quarter to twelve"))
        assertEquals("11:45", parse(choices.first)?.clock)
        assertEquals("23:45", parse(choices.second)?.clock)
    }

    @Test
    fun combiningMarksKeepTheDayAndAskWhichHalfOfTheDay() {
        for (prefix in listOf("Mañana", "Man\u0303ana", "¡Despie\u0301rtame man\u0303ana!")) {
            val text = "$prefix a las siete y media"
            assertNull(text, parse(text))
            val choices = checkNotNull(AlarmInterpreter.choices(text))
            assertEquals("07:30", parse(choices.first)?.clock)
            assertEquals("19:30", parse(choices.second)?.clock)
            assertEquals(
                now.toLocalDate().plusDays(1).toEpochDay(),
                parse(choices.first)?.scheduledDay,
            )
        }
    }

    @Test
    fun onlyTheAmbiguousHourChangesAfterAnAccentDateLabelAndAdvance() {
        val label = "Cafe\u0301 7"
        val prefix = "Despie\u0301rtame el 7 de enero «$label» con 7 minutos antes"
        val text = "$prefix a las 7"
        val choices = checkNotNull(AlarmInterpreter.choices(text))
        assertEquals("$text am" to "$text pm", choices)
        val evening = checkNotNull(parse(choices.second))
        assertEquals("19:00", evening.clock)
        assertEquals(label, evening.title)
        assertEquals(LocalDate.of(2027, 1, 7).toEpochDay(), evening.scheduledDay)
        assertEquals(420, evening.leadSeconds)
    }

    @Test
    fun pastedSpanishIncludesTheWholeAdvanceAndRespectsExplicitPeriods() {
        val raw = "Cada di\u0301a a las siete con una media hora de anticipacio\u0301n"
        val choices = checkNotNull(AlarmInterpreter.choices(raw))
        assertEquals(1800, parse(choices.first)?.leadSeconds)
        val explicit = "Man\u0303ana a las siete P. M. con media hora de antelacio\u0301n"
        assertNull(AlarmInterpreter.choices(explicit))
        val idea = checkNotNull(parse(explicit))
        assertEquals("19:00", idea.clock)
        assertEquals(1800, idea.leadSeconds)
        assertEquals(
            idea.copy(leadSeconds = 0),
            AlarmInterpreter.parse("Sin anticipacio\u0301n", now, true, idea),
        )
    }

    @Test
    fun anArticleCannotHideAnUnfinishedAmount() {
        for (text in
            listOf(
                "At seven and a half in the morning",
                "Tomorrow at seven and a half in the morning",
                "At seven and a quarter am",
                "Mañana a las siete y un cuarto de la mañana",
                "At seven plus an hour",
                "A las siete y una media de la mañana",
                "In ten minutes and a half",
            )) {
            assertNull(text, parse(text))
            assertNull(text, AlarmInterpreter.choices(text))
        }
        assertEquals("07:00", parse("Tomorrow at seven a. m. for a meeting")?.clock)
        assertEquals(900, parse("Every day at 7 am with a quarter hour early")?.leadSeconds)
        assertEquals("07:15", parse("A las siete y cuarto de la mañana")?.clock)
        assertEquals("20:35", parse("In an hour and a half")?.clock)
    }

    @Test
    fun everydayClockPhrasesUseTheSpokenPartOfTheDay() {
        val cases =
            mapOf(
                "Despiértame mañana a las siete y media de la mañana" to "07:30",
                "A las ocho menos cuarto de la noche con memoria" to "19:45",
                "Para las seis y cuarto de la tarde" to "18:15",
                "A la una en punto de la madrugada" to "01:00",
                "A las doce y media de la noche" to "00:30",
                "Wake me at half past six in the morning" to "06:30",
                "Tomorrow at a quarter to eight pm" to "19:45",
                "Every day at seven thirty am with memory" to "07:30",
                "Weekdays at quarter past seven in the morning" to "07:15",
                "At twelve thirty at night" to "00:30",
                "A las 7 y media de la tarde para estudiar" to "19:30",
                "At 7:15 am" to "07:15",
            )
        for ((input, clock) in cases) assertEquals(input, clock, parse(input)?.clock)
    }

    @Test
    fun commonMixedDurationsAndLabelsStayDistinctFromClockPhrases() {
        for ((text, expected) in
            mapOf(
                "En una hora y quince" to "20:20",
                "En una hora y cuarto" to "20:20",
                "En dos horas y media" to "21:35",
                "Dentro de un cuarto de hora" to "19:20",
                "In an hour and fifteen minutes" to "20:20",
                "In a quarter of an hour" to "19:20",
                "in twenty minutes for work" to "19:25",
                "En quince minutos para caminar" to "19:20",
            )) assertEquals(text, expected, parse(text)?.clock)
        assertEquals("la escuela", parse("A las siete de la mañana para la escuela")?.title)
        assertEquals("Mi alarma", parse("Para las seis y cuarto de la tarde")?.title)
        assertNull(parse("en una hora y veintisiete minutos"))
        assertNull(parse("In one hour and seventy minutes"))
    }

    @Test
    fun ambiguousSpokenHourAsksAndKeepsTheRestOfTheRequest() {
        val text = "De lunes a viernes a las siete y media para el trabajo con memoria"
        assertNull(parse(text))
        val choices = checkNotNull(AlarmInterpreter.choices(text))
        val morning = checkNotNull(parse(choices.first))
        assertEquals("07:30", morning.clock)
        assertEquals(31, morning.days)
        assertEquals("el trabajo", morning.title)
        assertEquals(Task.MEMORY, morning.task)
        assertEquals(morning.copy(clock = "19:30"), parse(choices.second))
        val english = checkNotNull(AlarmInterpreter.choices("At quarter to nine for school"))
        assertEquals("08:45", parse(english.first)?.clock)
        assertEquals("20:45", parse(english.second)?.clock)
    }

    @Test
    fun theTwoStepChallengeHasItsOwnUnambiguousPhrases() {
        for (text in
            listOf(
                "Mañana a las 06:30 con código y cálculo",
                "Tomorrow at 06:30 with code + math",
                "Tomorrow at 06:30 with a combo challenge",
                "A las 06:30 con reto combinado",
            )) {
            val idea = parse(text)
            assertEquals(text, Task.COMBO, idea?.task)
            assertEquals(true, idea?.explicitTask)
        }
        assertEquals(Task.QR, parse("at 7 am with a QR code")?.task)
    }

    @Test
    fun aNewPurposeUpdatesSuggestionsButNeverOverridesAnExplicitChallenge() {
        fun change(request: String, draft: AlarmIdea) =
            checkNotNull(AlarmInterpreter.parse(request, now, true, draft))
        val work = checkNotNull(parse("Mañana a las 7 am para trabajar"))
        assertEquals(Task.MATH, work.task)
        assertFalse(work.explicitTask)
        val gym = change("para el gimnasio", work)
        assertEquals(Task.MEMORY, gym.task)
        assertEquals(Task.PHRASE, change("para dormir", gym).task)
        val code = change("Usar código", gym)
        assertTrue(code.explicitTask)
        assertEquals(Task.CODE, change("para estudiar", code).task)
        val start = checkNotNull(parse("Mañana a las 7 am"))
        assertEquals(Task.PHRASE, change("a las 10 pm", start).task)
    }

    @Test
    fun unclearChoicesOrWordsWithoutAnHourCannotInventATime() {
        for (text in
            listOf(
                "a las siete o a las ocho de la mañana",
                "tomorrow at seven am or at nine am",
                "at 9 am with math or code",
                "alarma a las 7 am con memoria y cálculo",
                "en 8 segundos",
                "in one minute or in two hours",
                "Despiértame con una alarma",
                "at seven twenty six in the morning",
                "a las siete y veintisiete de la mañana",
                "a las 7 am sin cámara",
                "without a camera at 6:00 pm",
            )) assertNull(text, parse(text))
        assertEquals("20:35", parse("en una hora y media")?.clock)
    }

    @Test
    fun quotesProtectTitlesFromHoursDatesChallengesAndAdvances() {
        val title = "Dinner at eight"
        val dinner = checkNotNull(parse("Tomorrow at 7 am called \"$title\""))
        assertEquals("07:00", dinner.clock)
        assertEquals(title, dinner.title)
        val spanish = "Mañana a las siete de la mañana «Encuentro a las ocho»"
        assertEquals("Encuentro a las ocho", parse(spanish)?.title)
        val before =
            "“Friday at 9 with math 10 minutes early” tomorrow at half past six with memory"
        val choices = checkNotNull(AlarmInterpreter.choices(before))
        val morning = checkNotNull(parse(choices.first))
        assertEquals("Friday at 9 with math 10 minutes early", morning.title)
        assertEquals("06:30", morning.clock)
        assertEquals(0, morning.leadSeconds)
        assertEquals(Task.MEMORY, morning.task)
        assertEquals(morning.copy(clock = "18:30"), parse(choices.second))
        assertNull(parse("tomorrow at seven am and at eight pm called \"Dinner\""))
    }

    @Test
    fun anUnfinishedTimeOrDurationNeverLosesItsLastNumber() {
        assertEquals("07:02", parse("Mañana a las siete y dos de la mañana")?.clock)
        assertEquals("19:09", parse("A las siete y nueve de la noche")?.clock)
        assertEquals("07:02", parse("Wake me at seven oh two in the morning")?.clock)
        for (phrase in
            listOf(
                "Mañana a las siete y dos y tres de la mañana",
                "At seven oh two thirty in the morning",
                "At seven and eleven am",
                "At 7:00 am with two hours and forty",
                "In two hours and twenty",
                "In one hour and fifty",
                "En dos horas y veinte",
                "En dos horas y treinta y dos",
            )) {
            assertNull(phrase, parse(phrase))
            assertNull(phrase, AlarmInterpreter.choices(phrase))
        }
        assertEquals("21:25", parse("In two hours and twenty minutes")?.clock)
        assertEquals("21:20", parse("En dos horas y cuarto")?.clock)
        assertEquals("07:15", parse("Mañana a las siete y cuarto de la mañana")?.clock)
    }
}
