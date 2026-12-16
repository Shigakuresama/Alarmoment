package app.bridgealarm

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TitleTopicsTest {
    private val model = SmartText { File("src/main/assets", it).inputStream() }

    @Test
    fun allAlarmPrefixesAreRemovedBeforeGeneratingAChallenge() {
        for (prefix in PrefixRule.defaults) assertEquals(
            listOf("Park", "Walk"),
            TitleWords.clean("$prefix: Park Walk"),
        )
        assertEquals(listOf("Alarmoments"), TitleWords.clean("Alarmoments"))
    }

    @Test
    fun namesCannotSetTheDestinationOfAnAppointment() {
        // Entirely synthetic. The first title previously produced an airport challenge.
        for (title in
            listOf(
                "Charlie Black Psychiatrist",
                "Marta Vega Psychiatrist",
                "Dr. Jordan Rivera Psychiatry",
                "Alarma Reto: cita con psiquiatra",
                "PSIQUIATRÍA",
                "Psychologist",
                "Dra. Luna — psicóloga",
                "Family therapist",
                "Mental health follow up",
                "PSYCHIATRIST @ downtown",
                "Revisión de psiquiatría",
                "Psychotherapy session",
            )) {
            val english = requireNotNull(model.generate(title, false))
            val spanish = requireNotNull(model.generate(title, true))
            assertTrue(
                "$title -> $english",
                Regex("psychiatr|psycholog|therap|mental health").containsMatchIn(english),
            )
            assertTrue(
                "$title -> $spanish",
                Regex("psiquiatr|psic[oó]log|terap|salud mental").containsMatchIn(spanish),
            )
            assertFalse("airport" in english || "aeropuerto" in spanish)
        }
    }

    @Test
    fun syntheticNamesAcrossBothLanguagesAndCalendarTypes() {
        val given =
            """
            Alex Sam Lee Jamie Sophie Drew Terry Morgan Sawyer Ray Taylor Jude Charlie Ellis Devon
            Mateo Camila Ryan Andrea Nora Nancy Howard Quinn Eli Casey Fred Sandy Meredith Lila
            Jack Ada Mario Adam Alice Ida Liam Luke Jane Blake Andy Shane Carly Avery Amie Toby
            Leo Laurie Shea Lulu
        """
                .trim()
                .split(Regex("\\s+"))
        val family =
            """
            Foster Shaw Schmidt Park Price Young Winter Reed Clarke Finch Baker Carpenter
            Holmes Martin Bell Carter Herrera Lewis Soto Luza Lane Ryan Brown Green Brooks
            Black Wong Santos Vega Rivas Parker Pierce Hill Garcia Wilson White Gray Robin
            Smith Cole Porter Lopez Henry Moore Stone Riley Grant Hayes King Woods Hunt
            Bishop Cruz Morgan Mendez Lee Powers Jordan
        """
                .trim()
                .split(Regex("\\s+"))
        assertEquals(2842, given.toSet().size * family.toSet().size)
        for (first in given) for (last in family) {
            val title = "$first $last Psychiatrist"
            for (clinical in listOf(true, false)) {
                assertEquals(
                    title,
                    "I am seeing my psychiatrist $first $last",
                    model.generate(title, false, clinical),
                )
                assertEquals(
                    title,
                    "Tengo cita con mi psiquiatra $first $last",
                    model.generate(title, true, clinical),
                )
            }
        }
    }

    @Test
    fun everyReviewedCueStaysInsideItsOwnBilingualTopic() {
        var total = 0
        File("src/main/assets/phrase-topics.tsv").forEachLine { line ->
            if (!line.startsWith("#") && line.isNotBlank()) {
                val (names, en, es) = line.split('\t')
                for (title in names.split('|')) {
                    if (title == "@") continue
                    val english = model.generate(title, false)
                    val spanish = model.generate(title, true)
                    assertTrue(
                        "$title -> $english",
                        english in en.split('|').map { it.replace("@", title) },
                    )
                    assertTrue(
                        "$title -> $spanish",
                        spanish in es.split('|').map { it.replace("@", title) },
                    )
                    total++
                }
            }
        }
        assertTrue(total >= 1194)
    }

    @Test
    fun aBadDecoderCannotIntroduceAnUnrelatedDestination() {
        val topics = File("src/main/assets/phrase-topics.tsv").inputStream().use(::TitleTopics)
        fun spoof(title: String) =
            topics.phrase(TitleWords.clean(title), false, false) { _, _ ->
                "I am ready for the airport"
            }
        assertEquals("I am seeing my psychiatrist Alex River", spoof("Alex River Psychiatrist"))
        assertEquals("I have a dental checkup", spoof("Dental checkup"))
        assertFalse(spoof("Guitar lesson")!!.contains("airport"))
        assertTrue(spoof("Flight tomorrow")!!.contains("flight"))
        assertTrue(spoof("Flight and workout")!!.contains("Flight and workout"))
    }

    @Test
    fun maskedInformationAndSpellingSimilarityAreNotEvidenceOfTravel() {
        for (title in
            listOf(
                "Airpoter",
                "Airplanez",
                "Charlie Black",
                "Avianna Stone",
                "Flight123 https://airport.example",
                "Flixton",
                "Cita doctor flight@example.net",
                "Aeropuertito",
                "Flightless birds",
            )) {
            val plain = model.generate(title, false).orEmpty()
            assertFalse(
                title,
                Regex("\\b(airport|flight|plane|travel|trip)\\b", RegexOption.IGNORE_CASE)
                    .containsMatchIn(plain),
            )
        }
    }

    @Test
    fun calendarFallbackIsScopedAndDoesNotReplaceAnUnambiguousTitle() {
        val title = "Orbit Azul"
        assertTrue(model.generate(title, false, false)!!.contains(title))
        assertTrue(model.generate(title, false, true)!!.contains(title))
        assertTrue(model.generate(title, true, true)!!.contains(title))
        assertTrue(model.generate(title, false, false)!!.contains(title))
        assertTrue(model.generate("Guitar lesson", false, true)!!.contains("guitar"))
        assertTrue(model.generate("Flight to Rome", false, true)!!.contains("flight"))
        assertTrue(model.generate("Dental checkup", false, true)!!.contains("dental checkup"))
        assertTrue(CalendarPhrases.forAppointments("Doctor"))
        assertTrue(CalendarPhrases.forAppointments("Citas médicas"))
        assertTrue(CalendarPhrases.forAppointments("Psiquiatría"))
        assertFalse(CalendarPhrases.forAppointments("doctor@example.net"))
        assertFalse(CalendarPhrases.forAppointments("Doctorado en música"))
    }

    private val medical = Source("linked", Mode.TIMED, 30 * 60, Task.PHRASE, PhraseStyle.SMART)
    private val old =
        Alarm(
            id = "retained",
            title = "Charlie Black Psychiatrist",
            start = 5_000_000,
            task = Task.PHRASE,
            source = medical.id,
            event = "stable",
            leadSeconds = 30 * 60,
            state = State.ARMED,
            detected = 7,
            armed = 12,
            phrase = "I am ready for the airport",
            rowId = 48,
        )

    private fun read(a: Alarm = old, src: Source = medical) =
        ReadCalendar(
            src,
            CalendarChoice(src.id, 7, "Doctor", "test", true, false),
            CalendarScan(listOf(Occurrence(a.event, a.slot, a.title, a.start, rowId = a.rowId))),
        )

    @Test
    fun upgradeCanCorrectTheStoredPhraseWithoutProviderAccessOrRetiming() {
        for (task in listOf(Task.PHRASE, Task.RANDOM)) {
            for (state in listOf(State.ERROR, State.DETECTED, State.ARMED, State.QUEUED)) {
                val alarm =
                    old.copy(
                        state = state,
                        task = task,
                        custom = true,
                        leadSeconds = 10 * 60,
                        sound = "bell",
                    )
                val new = StoredPrompt.repair(alarm, medical, 123, false, model)
                assertEquals(alarm.copy(phrase = "I am seeing my psychiatrist Charlie Black"), new)
                assertSame(new, StoredPrompt.repair(new, medical, 123, false, model))
                assertEquals(
                    new.copy(phrase = "Tengo cita con mi psiquiatra Charlie Black"),
                    StoredPrompt.repair(new, medical, 123, true, model),
                )
            }
        }
    }

    @Test
    fun repairedRowsRemainStableOnTheNextSyncAndTheSameAlarmCanStillChangeTopic() {
        val expected = old.copy(phrase = model.generate(old.title, BridgeLanguage.spanish)!!)
        val repaired =
            CalendarPlanner.changes(listOf(read()), listOf(old), 100, model = model).single().next
        assertEquals(expected, repaired)
        assertTrue(
            CalendarPlanner.changes(listOf(read()), listOf(repaired), 111, model = model).isEmpty(),
        )
        val changed = read(repaired.copy(title = "Guitar lesson"))
        val edited =
            CalendarPlanner.changes(listOf(changed), listOf(repaired), 120, model = model)
                .single()
                .next
        assertEquals(
            repaired.copy(
                title = "Guitar lesson",
                phrase = model.generate("Guitar lesson", BridgeLanguage.spanish, true)!!,
            ),
            edited,
        )
        assertNotEquals(edited.phrase, expected.phrase)
    }

    @Test
    fun badAssetsDoNotRestoreAnAirportPromptForARecognizedVisit() {
        val broken = SmartText { throw java.io.IOException("test only") }
        val corrected =
            CalendarPlanner.changes(listOf(read()), listOf(old), 100, model = broken).single().next
        assertEquals(old.copy(phrase = Appointments.text(BridgeLanguage.spanish)), corrected)
    }

    @Test
    fun repairRespectsUserPhrasesOtherSourcesAndAlarmsAlreadyInProgress() {
        for (a in
            listOf(
                old.copy(snoozes = 1),
                old.copy(state = State.RINGING),
                old.copy(state = State.DONE),
                old.copy(state = State.MISSED),
                old.copy(state = State.CANCELLED),
                old.copy(state = State.SKIP),
                old.copy(fire = 12),
                old.copy(source = ""),
                old.copy(task = Task.CODE),
                old.copy(task = Task.MATH),
                old.copy(task = Task.COMBO),
                old.copy(state = State.PAUSED),
            )) assertSame(a, StoredPrompt.repair(a, medical, 12, false, model))
        for (s in
            listOf(
                null,
                medical.copy(id = "other"),
                medical.copy(phraseStyle = PhraseStyle.PRIVATE),
                medical.copy(phraseStyle = PhraseStyle.CALENDAR),
                medical.copy(phraseStyle = PhraseStyle.CUSTOM, customPhrase = "My chosen phrase"),
            )) {
            assertSame(old, StoredPrompt.repair(old, s, 100, false, model))
        }
        for (a in
            listOf(
                old.copy(snoozes = 1),
                old.copy(state = State.RINGING),
                old.copy(state = State.DONE),
            )) {
            val changes = CalendarPlanner.changes(listOf(read(a)), listOf(a), 100, model = model)
            // A solved row normally clears its registration timestamp on
            // reconciliation. Its challenge and solved state must be untouched.
            val expected = if (a.state == State.DONE) a.copy(armed = 0) else a
            assertEquals(expected, changes.singleOrNull()?.next ?: a)
            assertTrue(changes.size <= 1)
        }
    }
}
