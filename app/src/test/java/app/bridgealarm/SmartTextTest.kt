package app.bridgealarm

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SmartTextTest {
    private val model = SmartText { File("src/main/assets", it).inputStream() }
    private val source = Source("secondary", Mode.TIMED, 30 * 60, Task.PHRASE, PhraseStyle.SMART)
    private val cal = CalendarChoice(source.id, 3, "Appointments", "test", true, false)
    private val event = Occurrence("a", 0, "Team standup", 1_200_000)
    private val read = ReadCalendar(source, cal, CalendarScan(listOf(event)))

    @Test
    fun realWeightsGenerateFromBothLanguages() {
        topic("Team standup", false, "team|meeting")
        topic("Bridge Alarm: Flight to Rome", false, "flight|airport")
        topic("Alarma reto Yoga", true, "yoga")
        topic("Médico del barrio", false, "barrio")
        topic("Dentist appointment", true, "dentista|dental")
        topic("Piano practice", false, "piano")
        topic("Vuelo a Lima", true, "vuelo|aeropuerto")
        assertEquals(model.generate("Pilates class", true), model.generate("Pilates class", true))
    }

    private fun topic(title: String, spanish: Boolean, terms: String) {
        val phrase = checkNotNull(model.generate(title, spanish))
        assertTrue(
            "$title -> $phrase",
            Regex(terms, RegexOption.IGNORE_CASE).containsMatchIn(phrase),
        )
        assertTrue(phrase.length in 5..56)
        assertTrue(Challenges.create(Task.PHRASE, phrase).matches(phrase))
    }

    @Test
    fun eyeExamDiffersFromSchoolExam() {
        topic("Eye exam", false, "eye")
        topic("School exam", false, "exam|midterm")
        topic("Examen de la vista", true, "vista")
        topic("Examen de matemáticas", true, "examen")
    }

    @Test
    fun heldOutBilingualAppointmentsRetainTheirMeaning() {
        // Synthetic combinations outside the training set, including mixed languages.
        for (title in
            listOf(
                "Alex annual vision exam",
                "Revisión de ojos marzo",
                "Eye exam downtown",
                "Examen visual lunes",
            )) {
            topic(title, true, "vista")
            topic(title, false, "eye")
        }
        for (title in
            listOf("Examen final de inglés", "Friday school exam", "Math midterm Tuesday")) {
            topic(title, true, "examen")
            topic(title, false, "exam|midterm")
        }
        for (title in
            listOf(
                "Dr. Rivera follow-up",
                "Blood test Wednesday",
                "Consulta médica central",
                "Annual blood work",
            )) {
            topic(title, true, "cita|consulta|sangre")
            topic(title, false, "appointment|visit|blood")
        }
        for (title in
            listOf("Pediatric dental exam", "Dentist cleaning Thursday", "Examen dental anual")) {
            topic(title, true, "dentista|dental")
            topic(title, false, "dentist|dental")
        }
    }

    @Test
    fun aTitleIsNamedWithoutClaimingACalendarSaidIt() {
        // Personal alarms use the same words, and they come from no calendar.
        for (title in listOf("Orbit Azul", "Espresso", "Garden", "Reservar Orbit"))
            for (spanish in listOf(false, true)) {
                val phrase = checkNotNull(model.generate(title, spanish))
                assertTrue(phrase, title.split(' ').last() in phrase)
                assertFalse(phrase, "calendar" in phrase || "agenda" in phrase)
            }
        assertEquals("Next up is Orbit Azul", model.generate("Orbit Azul", false))
        assertEquals("Ahora toca Orbit Azul", model.generate("Orbit Azul", true))
    }

    @Test
    fun unknownUsesShortTitleWithoutUrlsEmailsOrNumbers() {
        val text =
            model.generate("Orbit Azul 445566 name@site.net https://example.com/private", false)!!
        assertTrue(text.contains("Orbit Azul"))
        assertFalse(Regex("[@0-9./]").containsMatchIn(text))
        assertNull(model.generate("999 555 1212 @user https://example.com", false))
        assertNull(model.generate("Evento sin título", true))
        assertNull(model.generate("Untitled event", false))
        assertNull(model.generate("🔐 🔇", true))
    }

    @Test
    fun policyNeverGrantsSmartToANewFreeOrPendingConnection() {
        assertTrue(Policy.canUsePhrase(Access.VERIFIED, PhraseStyle.SMART, null))
        for (a in listOf(Access.FREE, Access.PENDING)) {
            assertFalse(Policy.canUsePhrase(a, PhraseStyle.SMART, null))
            assertFalse(
                Policy.canUsePhrase(
                    a,
                    PhraseStyle.SMART,
                    source.copy(phraseStyle = PhraseStyle.CALENDAR),
                ),
            )
            assertTrue(Policy.canUsePhrase(a, PhraseStyle.SMART, source))
        }
    }

    @Test
    fun persistedAnswerSurvivesModelFailure() {
        val broken = SmartText { byteArrayOf(3).inputStream() }
        val first =
            CalendarPlanner.changes(listOf(read), emptyList(), 1, model = model).single().next
        assertTrue(first.atStartInsteadOfLead)
        val armed = first.copy(state = State.ARMED, armed = 3)
        assertEquals(State.DETECTED, first.state)
        assertNotEquals(read.phrase, armed.phrase)
        assertTrue(
            CalendarPlanner.changes(listOf(read), listOf(armed), 5, model = broken).isEmpty(),
        )
        assertEquals(
            read.phrase,
            CalendarPlanner.changes(listOf(read), emptyList(), 1, model = broken)
                .single()
                .next
                .phrase,
        )
        assertTrue(Challenges.create(armed.task, armed.phrase).matches(armed.phrase))
    }

    @Test
    fun editedTitleRewritesPhraseWithoutMovingOrDuplicatingAlarm() {
        val first =
            CalendarPlanner.changes(listOf(read), emptyList(), 1, model = model)
                .single()
                .next
                .copy(state = State.ARMED, armed = 1)
        val updated = read.copy(scan = CalendarScan(listOf(event.copy(title = "Gym workout"))))
        val revised =
            CalendarPlanner.changes(listOf(updated), listOf(first), 2, model = model).single().next
        assertNotEquals(first.phrase, revised.phrase)
        assertEquals(first.id, revised.id)
        assertEquals(first.fire, revised.fire)
        assertEquals(State.ARMED, revised.state)
        assertTrue(
            CalendarPlanner.changes(listOf(updated), listOf(revised), 3, model = model).isEmpty(),
        )
    }

    @Test
    fun ignoreNonOptInFilteredOrRingingEvents() {
        var count = 0
        val spy = TitleGenerator { _, _, _ ->
            count++
            "generated"
        }
        fun run(s: Source) =
            CalendarPlanner.changes(listOf(read.copy(source = s)), emptyList(), 1, model = spy)
        run(source.copy(phraseStyle = PhraseStyle.PRIVATE))
        run(source.copy(mode = Mode.PREFIX))
        run(source.copy(mode = Mode.SELECT))
        run(source.copy(task = Task.MATH))
        run(source.copy(phraseStyle = PhraseStyle.CALENDAR))
        assertEquals(0, count)
        val ringing = run(source).single().next.copy(state = State.RINGING)
        CalendarPlanner.changes(listOf(read), listOf(ringing), 2, model = spy)
        assertEquals(1, count)
    }
}
