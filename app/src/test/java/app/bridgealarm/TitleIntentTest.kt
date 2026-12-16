package app.bridgealarm

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TitleIntentTest {
    private val model = SmartText { File("src/main/assets", it).inputStream() }

    private fun phrase(title: String, es: Boolean, medical: Boolean = true): String {
        val text = requireNotNull(model.generate(title, es, medical))
        assertTrue(text, text.length in 5..56)
        assertTrue(Challenges.create(Task.PHRASE, text).matches(text))
        return text
    }

    @Test
    fun actionsDoNotBecomeNamesOrAPersonalAppointment() {
        for (title in
            listOf(
                "Pedir cita con mi psiquiatra",
                "Ver al psiquiatra",
                "Ir a la cita con el psiquiatra",
                "Reservar cita con la dentista",
                "Acompañar a mamá al psiquiatra",
                "Llevar a papá al cardiólogo",
                "Book a psychiatrist appointment",
                "Schedule a therapy session",
                "Take Dad to psychiatrist",
                "Drive Kim to the pediatrician",
                "Go to the cardiologist",
                "See my therapist",
            )) {
            for (lang in listOf(true, false)) for (care in listOf(true, false)) {
                val output = phrase(title, lang, care)
                assertTrue("$title -> $output", output.contains(title, ignoreCase = true))
                assertFalse(
                    output,
                    output.startsWith("I am seeing") || output.startsWith("Tengo cita con"),
                )
            }
        }
    }

    @Test
    fun anotherPersonsVisitRetainsTheRelationship() {
        for (title in
            listOf(
                "Dentista de Tomás",
                "Dentista de mamá",
                "Vacuna de Max",
                "Cita de psiquiatría para Elena",
                "Psiquiatra para Oliver",
                "Psychiatrist appointment for my dad",
                "Mom's eye exam",
                "Consulta de pediatría de Valeria",
                "Dentist for Taylor",
            )) {
            for (lang in listOf(false, true)) {
                val text = phrase(title, lang)
                val name = if (title.startsWith("Mom")) "Mom" else title.substringAfterLast(' ')
                assertTrue("$title -> $text", text.contains(name, ignoreCase = true))
                assertFalse(
                    text,
                    text.startsWith("I am seeing my") || text.startsWith("Tengo cita con mi"),
                )
            }
        }
    }

    @Test
    fun procedureFollowedByAnExplicitProfessionalKeepsTheName() {
        for (title in
            listOf(
                "Therapy follow up with Dr Vega",
                "Psychiatrist follow up with Dr Vega",
                "Dentist appointment with Dr Vega",
                "Psiquiatría con Dra Vega",
                "Terapia presencial con Dra Vega",
                "Vega Psychiatrist",
            )) {
            for (lang in listOf(true, false)) {
                val answer = phrase(title, lang)
                assertTrue("$title -> $answer", "Vega" in answer)
            }
        }
    }

    @Test
    fun aCallWithASpanishArticleDoesNotAddAnotherPreposition() {
        for (title in
            listOf("Llamar al taller", "Llamar al psiquiatra", "Llamar al colegio de Ana")) {
            val text = phrase(title, true)
            assertTrue(text, text.contains(title, true))
            assertFalse(text, "a al " in text || "con al " in text)
        }
    }

    @Test
    fun agendaHeadingsDoNotTurnIntoBookingInstructions() {
        val heading = phrase("Book club with Mia", false)
        assertTrue(heading, "Book club with Mia" in heading)
        assertFalse(heading, heading.startsWith("I need to book"))
        assertTrue(
            phrase("Reschedule dentist visit", false).contains("reschedule dentist visit", true),
        )
        assertEquals(
            "Tengo cita con mi psiquiatra Ana de la Fuente",
            phrase("Psiquiatra Ana de la Fuente", true),
        )
        assertEquals(
            "I am seeing my psychiatrist Ana de la Fuente",
            phrase("Ana de la Fuente Psychiatrist", false),
        )
    }

    @Test
    fun preferTheWholeTitleWhenAnIntroWouldRemoveTheDistinction() {
        val title = "Pedir cita con mi psiquiatra Marta Vega"
        for (language in listOf(true, false)) {
            val saved = phrase(title, language)
            assertTrue(saved, saved.endsWith("Marta Vega"))
            assertNotEquals(saved, phrase(title.replace("Vega", "Luna"), language))
        }
    }

    @Test
    fun aBookedVisitAndABookingTaskCannotShareAnAnswer() {
        val a = phrase("Marta Vega Psychiatrist", true)
        val b = phrase("Pedir cita con mi psiquiatra Marta Vega", true)
        assertEquals("Tengo cita con mi psiquiatra Marta Vega", a)
        assertTrue(b, b.contains("pedir cita", ignoreCase = true) && "Marta Vega" in b)
        assertFalse(Challenges.create(Task.PHRASE, a).matches(b))
        assertFalse(Challenges.create(Task.PHRASE, b).matches(a))
    }

    @Test
    fun preparationPreservesPrivacyAndIgnoresTechnicalTags() {
        val task = "Acompañar a mamá al psiquiatra"
        val noisy = "Alarma Reto $task test@example.test https://example.test PIN 9821"
        assertEquals(phrase(task, true), phrase(noisy, true))
        assertTrue(phrase(noisy, true).contains("mamá"))
        val alarm =
            Alarm(
                "one",
                task,
                99_000,
                Task.PHRASE,
                source = "A",
                state = State.ARMED,
                phrase = "Tengo cita con mi psiquiatra",
            )
        val source = Source("A", Mode.TIMED, 30 * 60, Task.PHRASE, PhraseStyle.SMART)
        val fixed = StoredPrompt.repair(alarm, source, 100, true, model)
        assertEquals(alarm.copy(phrase = phrase(task, true)), fixed)
        assertNotEquals(alarm.phrase, fixed.phrase)
        assertSame(fixed, StoredPrompt.repair(fixed, source, 100, true, model))
        val privateSource = source.copy(phraseStyle = PhraseStyle.PRIVATE)
        assertEquals(
            "Estoy listo para hoy",
            StoredPrompt.makePrivate(fixed, privateSource, 100, true).phrase,
        )
    }
}
