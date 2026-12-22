package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class CalendarTitleChallengeTest {
    private val source = Source("one", Mode.TIMED, 30, Task.PHRASE, PhraseStyle.EVENT_TITLE)
    private val calendar = CalendarChoice(source.id, 7, "Doctor", "local", true, false)
    private val item = Occurrence("annual", 13, "Pick up glasses", 600_000, rowId = 9)

    private fun read(event: Occurrence = item, rule: Source = source) =
        ReadCalendar(rule, calendar.copy(id = rule.id), CalendarScan(listOf(event)))

    private fun changes(event: Occurrence, old: Alarm? = null, rule: Source = source) =
        CalendarPlanner.changes(listOf(read(event, rule)), listOfNotNull(old), 100)

    private val saved = changes(item).single().next.copy(state = State.ARMED, armed = 105)

    @Test
    fun theVisibleTitleIsBothThePromptAndTheAnswer() {
        assertTrue(Policy.canConfigure(Access.FREE, source, null))
        assertTrue(
            Policy.canConfigure(
                Access.FREE,
                source.copy(phraseStyle = PhraseStyle.CALENDAR_NAME),
                null,
            ),
        )
        val puzzle = Challenges.create(saved.challenge(), saved.phrase)
        assertEquals(item.title, puzzle.question)
        assertTrue(puzzle.matches(item.title))
        assertFalse(puzzle.matches("Time for my appointment"))
        assertFalse(puzzle.matches(calendar.name))
        assertTrue(changes(item, saved).isEmpty())
        assertTrue(CalendarPlanner.changes(emptyList(), listOf(saved), 100).isEmpty())
    }

    @Test
    fun differentEventsAndEditsDoNotReuseTheFirstAnswerOrReschedule() {
        val renamed = item.copy(title = "Recoger lentes · 3 PM")
        val updated = changes(renamed, saved).single().next
        assertEquals(saved.copy(title = renamed.title, phrase = renamed.title), updated)
        assertTrue(changes(renamed, updated).isEmpty())
        val moved = changes(renamed.copy(start = 950_000), saved).single().next
        assertEquals(saved.id, moved.id)
        assertEquals(920_000L, moved.fire)
        assertEquals(renamed.title, moved.phrase)
        val second = item.copy(event = "other", slot = 14, title = "Walk", start = 1_000_000)
        val scan = read().copy(scan = CalendarScan(listOf(item, second)))
        val planned = CalendarPlanner.changes(listOf(scan), emptyList(), 100)
        assertEquals(listOf(item.title, second.title), planned.map { it.next.phrase })
    }

    @Test
    fun snoozedTitlesStayInSyncButAnActivePuzzleNeverChanges() {
        val renamed = item.copy(title = "Collect blue folder")
        val snoozed = saved.copy(snoozes = 1, fire = 700_000)
        assertEquals(
            snoozed.copy(title = renamed.title, phrase = renamed.title),
            changes(renamed, snoozed).single().next,
        )
        val live = saved.copy(state = State.RINGING)
        assertTrue(changes(renamed, live).isEmpty())
        assertSame(live, StoredPrompt.applyRule(live, source, calendar.name, false))
    }

    @Test
    fun titleModeUsesTheVisiblePrefixAndWorksOnPickedAndRandomAlarms() {
        val tagged = item.copy(title = "Alarmoment: Café con mamá")
        val rule = source.copy(mode = Mode.PREFIX, task = Task.RANDOM)
        val result = changes(tagged, rule = rule).single().next
        assertEquals(tagged.title, result.phrase)
        assertTrue(changes(item, rule = rule).isEmpty())
        val selected = read(rule = source.copy(mode = Mode.SELECT))
        val key = EventSelection(source.id, item.eventKey())
        val picked = CalendarPlanner.changes(listOf(selected), emptyList(), 100, key).single().next
        assertEquals(item.title, picked.phrase)
        assertTrue(picked.custom)
    }

    @Test
    fun savedRulesKeepTheirMeaningAndDoNotCallTheModelForLiteralText() {
        val noModel = TitleGenerator { _, _, _ -> throw AssertionError("Unexpected inference") }
        assertEquals(item.title, read().phraseFor(item, null, false, noModel))
        val old = Source(source.id, Mode.TIMED, 30, Task.PHRASE)
        assertEquals("Time for my appointment", CalendarPhrases.text(old, "Doctor", false))
        val name = old.copy(phraseStyle = PhraseStyle.CALENDAR_NAME)
        assertEquals("Doctor", read(rule = name).phraseFor(item, null, false, noModel))
        val fixed = source.copy(phraseStyle = PhraseStyle.CUSTOM, customPhrase = "Ready to go")
        assertEquals("Ready to go", changes(item, saved, fixed).single().next.phrase)
        val privateRule = source.copy(phraseStyle = PhraseStyle.PRIVATE)
        val medical = read(rule = privateRule)
        assertEquals(medical.phrase, medical.phraseFor(item, null, false, noModel))
        assertNotEquals(item.title, medical.phrase)
    }

    @Test
    fun literalTextNormalizesCopiedAccentsAndProtectsCommonSensitiveValues() {
        fun text(value: String) = CalendarPhrases.text(source, "Doctor", false, value)
        assertEquals("Té con mamá", text("  Te\u0301\u00a0con mam\u200bá "))
        // Only a code's own name hides a title someone chose to type.
        for (value in
            listOf(
                "Clase 109",
                "Building code inspection",
                "Cita con Sr.Pérez",
                "Code 30 minutes",
                "Code review with Dana",
                "Dress code: formal",
                "Security code review",
                "Zip code 94110",
            )) {
            assertEquals(value, text(value))
        }
        for (value in
            listOf(
                "",
                "  ",
                "Access code 5421",
                "Access code review-blue",
                "Door code: falcon",
                "Gate code 4471",
                "Wi-Fi code falcon",
                "https://example.invalid",
                "alex@example.invalid",
                "PIN 3012",
                "contraseña 937",
                "5551234567",
                "\u202eabc",
                "a".repeat(161),
            )) {
            assertEquals(value, "I am ready for today", text(value))
        }
        assertEquals(
            "Estoy listo para hoy",
            CalendarPhrases.text(
                source.copy(phraseStyle = PhraseStyle.CALENDAR_NAME),
                "alex@example.invalid",
                true,
            ),
        )
    }

    @Test
    fun smartTextReplacesSnoozedTitlesAndRetriesWhenTheFirstSuggestionIsUnavailable() {
        val smart = source.copy(phraseStyle = PhraseStyle.SMART)
        val snoozed = saved.copy(snoozes = 1, fire = 700_000L)
        val model = TitleGenerator { title, spanish, medical ->
            if (title == item.title && medical) {
                if (spanish) "Es hora de ir" else "Time to go"
            } else null
        }
        val updated = StoredPrompt.applyRule(snoozed, smart, calendar.name, true, model)
        assertEquals(snoozed.copy(phrase = "Es hora de ir"), updated)
        val waiting = StoredPrompt.applyRule(snoozed, smart, calendar.name, true, null)
        assertNotEquals(item.title, waiting.phrase)
        val reads = listOf(read(rule = smart))
        val retry = CalendarPlanner.changes(reads, listOf(waiting), 100, model = model)
        val suggestion = if (BridgeLanguage.spanish) "Es hora de ir" else "Time to go"
        assertEquals(snoozed.copy(phrase = suggestion), retry.single().next)
        assertTrue(CalendarPlanner.changes(reads, listOf(updated), 100, model = model).isEmpty())
    }

    @Test
    fun anOverlongTitleStaysIneligibleWhenTheCalendarGoesOffline() {
        val title = TitleWords.displayTitle("a".repeat(159) + "🌄 hike")
        assertTrue(title.endsWith("🌄…"))
        val old = saved.copy(title = title)
        val updated = StoredPrompt.applyRule(old, source, calendar.name, false)
        assertEquals("I am ready for today", updated.phrase)
        assertNull(TitleWords.literal(TitleWords.displayTitle("a" + " ".repeat(170) + "meeting")))
        assertEquals("a".repeat(160), TitleWords.literal("a".repeat(160)))
    }

    @Test
    fun reEnablingAnExcludedEventOfflineNeverRestoresTheOldLiteralAnswer() {
        val privateRule = source.copy(phraseStyle = PhraseStyle.PRIVATE)
        for (literal in listOf(item.title, calendar.name)) {
            val excluded = saved.copy(state = State.SKIP, custom = true, phrase = literal)
            val safe = StoredPrompt.applyRule(excluded, privateRule, calendar.name, false)
            assertEquals(excluded.copy(phrase = "I am ready for today"), safe)
            assertSame(safe, StoredPrompt.applyRule(safe, privateRule, calendar.name, false))
            val enabled = safe.copy(state = State.DETECTED)
            assertFalse(Challenges.create(enabled.challenge(), enabled.phrase).matches(literal))
        }
    }

    @Test
    fun changingTheRuleWithoutACalendarReadProtectsFutureAndSnoozedAlarms() {
        val topic = saved.copy(phrase = "Time for my appointment")
        assertEquals(saved, StoredPrompt.applyRule(topic, source, "Doctor", false))
        val privacy = source.copy(phraseStyle = PhraseStyle.PRIVATE)
        val snoozed = saved.copy(snoozes = 1)
        assertEquals(
            snoozed.copy(phrase = "Estoy listo para hoy"),
            StoredPrompt.applyRule(snoozed, privacy, "Doctor", true),
        )
        for (row in
            listOf(
                saved.copy(source = ""),
                saved.copy(source = "other"),
                saved.copy(state = State.DONE),
                saved.copy(state = State.RINGING),
            )) {
            assertSame(row, StoredPrompt.applyRule(row, privacy, "Doctor", true))
        }
    }
}
