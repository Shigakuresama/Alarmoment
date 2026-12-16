package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AssistantClockTest {
    private val now = ZonedDateTime.of(2026, 12, 15, 19, 5, 0, 0, ZoneId.of("America/Los_Angeles"))

    private fun parse(text: String) = AlarmInterpreter.parse(text, now, true)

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
}
