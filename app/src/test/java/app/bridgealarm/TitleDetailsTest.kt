package app.bridgealarm

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TitleDetailsTest {
    private val model = SmartText { File("src/main/assets", it).inputStream() }

    private fun smart(title: String, es: Boolean = false, care: Boolean = false): String {
        val result = requireNotNull(model.generate(title, es, care)) { title }
        assertTrue(result, result.length in 5..56)
        assertFalse(result, result.contains("  "))
        assertFalse(result, result.any { it in "@:/0123456789" })
        assertTrue(Challenges.create(Task.PHRASE, result).matches(result))
        return result
    }

    @Test
    fun similarVisitsHaveDifferentAnswers() {
        val a = smart("Charlie Black Psychiatrist", care = true)
        val b = smart("Marta Vega Psychiatrist", care = true)
        assertNotEquals(a, b)
        assertTrue(a, "Charlie Black" in a && "psychiatrist" in a)
        assertTrue(b, "Marta Vega" in b && "psychiatrist" in b)
        val task = Challenges.create(Task.PHRASE, a)
        for (wrong in
            listOf(b, "I am ready for the airport", "I am ready for my appointment")) assertFalse(
            task.matches(wrong),
        )
    }

    @Test
    fun realSubjectInBothLanguages() {
        for ((title, en, es) in
            listOf(
                Triple("Dr. Jordan Rivera Psychiatry", "psychiatr", "psiquiatr"),
                Triple("Marta Vega Psychiatrist", "psychiatrist", "psiquiatra"),
                Triple("Alarma Reto: cita con psiquiatra", "psychiatrist", "psiquiatra"),
                Triple("Dra. Luna — psicóloga", "psycholog", "psicólog"),
                Triple("Clínica de cardiología", "cardiolog", "cardiolog"),
                Triple("Psychotherapy session", "psychotherapy", "psicoterapia"),
                Triple("Piano practice", "piano", "piano"),
                Triple("Guitar lesson", "guitar", "guitarra"),
                Triple("Clase de violín", "violin", "violín"),
                Triple("Math exam", "math", "matemáticas"),
                Triple("Morning yoga", "yoga", "yoga"),
                Triple("Vaccination", "vaccin", "vacun"),
                Triple("Blood test", "blood", "sangre"),
            )) {
            for (lang in listOf(false, true)) {
                val result = smart(title, lang)
                assertTrue("$title -> $result", result.contains(if (lang) es else en, true))
            }
        }
    }

    @Test
    fun eventDetailsSurviveTranslation() {
        for ((title, term) in
            listOf(
                "Flight to Rome" to "Rome",
                "Vuelo a Lima" to "Lima",
                "Meeting with Raquel" to "Raquel",
                "Reunión con Ana sobre proyecto Faro" to "Faro",
                "Call Marcus" to "Marcus",
                "Clase de guitarra con Paula" to "Paula",
                "Cita con mi psiquiatra Sofía López" to "Sofía López",
                "Dentist appointment with Dr. Green" to "Green",
                "Revisión de Proyecto Nube" to "Nube",
                "Orbit Azul" to "Orbit Azul",
            )) {
            for (es in listOf(false, true)) for (clinic in listOf(false, true)) {
                val p = smart(title, es, clinic)
                assertTrue("$title -> $p", p.contains(term, true))
            }
        }
    }

    @Test
    fun simpleSpecificChangeKeepsAlarmIdentity() {
        val source = Source("medical", Mode.TIMED, 30 * 60, Task.PHRASE, PhraseStyle.SMART)
        fun update(title: String, existing: Alarm? = null): List<Alarm> {
            val item = Occurrence("one", 0, title, 4_000_000)
            val read =
                ReadCalendar(
                    source,
                    CalendarChoice(source.id, 7, "Doctor", "test", true, false),
                    CalendarScan(listOf(item)),
                )
            return CalendarPlanner.changes(listOf(read), listOfNotNull(existing), 33, model = model)
                .map { it.next }
        }
        val start = update("Pat Kim Psychiatrist").single().copy(state = State.ARMED, armed = 99)
        val title = "Alex Doe Psychiatrist"
        val after = update(title, start).single()
        assertEquals(start.copy(title = title, phrase = after.phrase), after)
        assertNotEquals(start.phrase, after.phrase)
        assertTrue("Alex Doe" in after.phrase && "Kim" !in after.phrase)
        assertTrue(update(title, after).isEmpty())
    }

    @Test
    fun switchingToPrivateReplacesUpcomingTextOnly() {
        val privateSource = Source("A", Mode.TIMED, 15 * 60, Task.PHRASE, PhraseStyle.PRIVATE)
        val tagged =
            Alarm(
                "one",
                "Charlie Black Psychiatrist",
                9_900_000,
                Task.PHRASE,
                source = "A",
                leadSeconds = 15 * 60,
                state = State.ARMED,
                phrase = smart("Charlie Black Psychiatrist"),
            )
        val updated = StoredPrompt.applyRule(tagged, privateSource, "", false)
        assertEquals(tagged.copy(phrase = "I am ready for today"), updated)
        assertSame(updated, StoredPrompt.applyRule(updated, privateSource, "", false))
        assertSame(updated, StoredPrompt.repair(updated, privateSource, 100, false, model))
        for (other in
            listOf(
                tagged.copy(state = State.RINGING),
                tagged.copy(source = "B"),
                tagged.copy(source = ""),
                tagged.copy(state = State.DONE),
            )) assertSame(other, StoredPrompt.applyRule(other, privateSource, "", false))
        val snoozed = tagged.copy(snoozes = 1)
        assertEquals(
            updated.copy(snoozes = 1),
            StoredPrompt.applyRule(snoozed, privateSource, "", false),
        )
    }

    @Test
    fun personalPhrasesAreNeverInferred() {
        val source =
            Source("A", Mode.TIMED, 15 * 60, Task.PHRASE, PhraseStyle.CUSTOM, "I made this choice")
        val item = Occurrence("x", 0, "Orbit Blue", 5_000_000)
        val read =
            ReadCalendar(
                source,
                CalendarChoice("A", 7, "Doctor", "test", true, false),
                CalendarScan(listOf(item)),
            )
        val outcome =
            CalendarPlanner.changes(
                    listOf(read),
                    emptyList(),
                    1,
                    model = TitleGenerator { _, _, _ -> error("unwanted inference") },
                )
                .single()
                .next
        assertEquals(source.customPhrase, outcome.phrase)
        assertSame(outcome, StoredPrompt.repair(outcome, source, 1, true, model))
    }

    @Test
    fun filtersContactCredentialsAndStripsTechnicalPrefix() {
        val title =
            "Bridge Alarm: Meeting with Ana Díaz 5555555 user@sample.test https://sample.test/key PIN blue"
        for (es in listOf(true, false)) {
            val p = smart(title, es)
            assertTrue(p, "Ana Díaz" in p)
            assertFalse(
                p,
                Regex("user|key|sample|test|PIN|blue|Bridge", RegexOption.IGNORE_CASE)
                    .containsMatchIn(p),
            )
            assertEquals(p, smart("Meeting with Ana Díaz", es))
        }
    }

    @Test
    fun specificTitleBeatsGenericCalendarAndImpliedAction() {
        assertTrue("psicóloga Luna" in smart("Dra. Luna Psicóloga", true))
        assertTrue("Lee" in smart("Dr. Lee Psychiatrist"))
        assertTrue("guitarra" in smart("Clase de guitarra", true))
        assertTrue("barrio" in smart("Médico del barrio", true))
        assertTrue("renovar" in smart("Cita para renovar mi licencia", true))
        assertTrue("Llamar" in smart("Llamar al psiquiatra", true))
        assertTrue("Azul" in smart("Proyecto Azul", true, true))
        assertTrue("papel" in smart("Comprar papel", true))
        assertTrue("Lake" in smart("Flight to Salt Lake City"))
    }

    @Test
    fun decoderNeverSeesNamesOrPlaceholdersFromTheTitle() {
        val topics = File("src/main/assets/phrase-topics.tsv").inputStream().use(::TitleTopics)
        val seen = mutableListOf<String>()
        val a =
            topics.phrase(TitleWords.clean("Marta Vega Psychiatrist"), true, false) { cue, _ ->
                seen.add(cue)
                "I am ready for the airport"
            }
        assertEquals(listOf("psychiatrist +"), seen)
        assertEquals("I am seeing my psychiatrist Marta Vega", a)
        val b =
            topics.phrase(TitleWords.clean("Flight to Lisbon"), false, true) { cue, _ ->
                seen.add(cue)
                null
            }
        assertEquals("flight +", seen.last())
        assertTrue(b!!, "Lisbon" in b)
    }

    @Test
    fun formulaSurvivesMissingWeightsAndAlternatingLanguages() {
        val dictionaryOnly = SmartText { key ->
            require(key != "phrase-v1.bin")
            File("src/main/assets", key).inputStream()
        }
        val title = "Marta Vega Psychiatrist"
        for (es in listOf(true, false, true)) {
            val a = smart(title, es)
            assertEquals(a, dictionaryOnly.generate(title, es, true))
            assertTrue("Marta Vega" in a)
        }
    }

    @Test
    fun noDetailIsCopiedFromAnotherEvent() {
        val names = listOf("Emma Fox", "Kai Lewis", "Jorge Lara", "Isabel Díaz")
        repeat(10) {
            for (name in names) {
                for (es in listOf(false, true)) {
                    val p = smart("$name Psychiatrist", es, true)
                    assertEquals(listOf(name), names.filter { it in p })
                    val other = smart("Psychiatrist", es)
                    assertFalse(other, names.any { it in other })
                }
            }
        }
    }

    @Test
    fun answerIsShortAndEndsAtAWordBoundary() {
        val words = "Evergreen Alexandria Chrysanthemum Summer Willow Spring Taylor"
        for (title in
            listOf("Meeting with $words", "$words Psychiatrist", "Flight to $words", words)) {
            val result = smart(title)
            assertTrue(result, result.split(" ").last() in words.split(" "))
            assertEquals(result, smart(title))
        }
    }
}
