package app.bridgealarm

import android.Manifest
import androidx.compose.ui.test.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** A different AI phrase every time an alarm rings. LiveChallengesTest rings them for real. */
class AiRingsTest : StandInAi() {
    private val off = "AI phrasing is off. Until you turn it on, this phone suggests the phrases."

    private fun asked() = sent.filter { it.getString("action") == "aiRings" }

    private fun topics(request: JSONObject) =
        request.getJSONArray("titles").let { rows ->
            List(rows.length()) { rows.getJSONObject(it).getString("title") }
        }

    /** What starting to ring does to the phrases, without the sound and the lock screen. */
    private fun ring(alarm: Alarm) {
        val key = PhraseNeeds.key(checkNotNull(alarm.smartTitle(rule(alarm))), spanish = false)
        ui.runOnUiThread { engine.ringPhrases.ring(alarm, key, System.currentTimeMillis()) }
    }

    private fun rule(alarm: Alarm) = engine.data.value.sources.firstOrNull { it.id == alarm.source }

    /** A new daily alarm that asks to type a phrase, not saved yet. */
    private fun newAlarm(name: String) {
        ui.onNodeWithContentDescription("Add alarm").performClick()
        ready("Personal alarm")
        fill("Label", name)
        pick("Daily")
        pick("Phrase")
    }

    @Test
    fun anAlarmHasItsNextPhraseReadyUntilAiPhrasingIsOff() {
        val original = engine.data.value.alarms.map { it.id }.toSet()
        newAlarm("Antibiotic")
        // Off, it still shows what each tone sounds like.
        ready(off)
        ui.onNodeWithText("Team meeting").performScrollTo()
        shot("ai-phrasing-off")
        // Someone still typing the name stays here afterwards. The page used to jump back to it.
        val name = hasSetTextAction() and hasText("Label")
        ui.onNode(name).performScrollTo().performClick().assertIsFocused()
        choose("Turn on AI phrasing")
        ready("Turn on AI phrasing?")
        shot("ai-phrasing-consent")
        tap("Not now")
        ready(off)
        ui.onNode(name).assertIsNotFocused()
        choose("AI phrasing")
        ready("Turn on AI phrasing?")
        tap("Turn on")
        ready("Write examples")
        ui.onNodeWithText(off).assertDoesNotExist()
        assertTrue("Nothing is sent before the person asks", sent.isEmpty())
        choose("Write examples")
        ready("Two minutes and it is done")
        val examples = asked().single()
        assertEquals(listOf("Antibiotic"), topics(examples))
        assertEquals("en", examples.getString("lang"))
        assertEquals("gentle", examples.getString("tone"))
        choose("Funny")
        waitFor { asked().size == 2 }
        assertEquals("funny", asked().last().getString("tone"))
        ready("Report suggestion")
        shot("ai-phrasing-alarm")
        try {
            tap("Save")
            waitFor { added(original).singleOrNull()?.state == State.ARMED }
            val alarm = added(original).single()
            assertEquals(ManualPhrase.SMART, alarm.phraseMode)
            val first = checkNotNull(engine.nextAiPhrase(alarm))
            assertNotEquals("The alarm keeps its own for when the AI has none", alarm.phrase, first)

            val row = hasText("Antibiotic", substring = true) and hasClickAction()
            reveal(row)
            ui.onNode(row).performClick()
            reveal(hasText("AI phrasing"))
            reveal(hasText(first))
            reveal(hasText("A new one every time it rings."))
            shot("ai-phrasing-next")
            ring(alarm)
            ready("Last time: “$first”")
            val second = checkNotNull(engine.nextAiPhrase(alarm))
            assertNotEquals(first, second)
            reveal(hasText(second))
            shot("ai-phrasing-last")

            ui.runOnUiThread { engine.aiRings = false }
            ready("AI phrasing · off")
            ui.onNodeWithText(second).assertDoesNotExist()
            ui.onNodeWithText(alarm.phrase).assertExists()
            assertEquals("The examples were enough", 2, asked().size)
        } finally {
            val left = added(original).map { it.id }
            engine.removeBatch(left)
            waitFor { added(original).isEmpty() }
        }
    }

    @Test
    fun examplesSayWhyThereAreNone() {
        ui.runOnUiThread { engine.aiRings = true }
        val service = ui.activity.groups().suggest
        var offline = true
        ui.activity.groups().suggest = { asked, done ->
            if (offline) done(null, "offline") else service(asked, done)
        }
        newAlarm("Door code ABCD")
        choose("Write examples")
        ready("This title stays on your phone, so the phone suggests the phrase.")
        fill("Label", "Antibiotic")
        choose("Write examples")
        ready("Couldn’t reach the AI service. Check your connection.")
        shot("ai-phrasing-offline")
        assertTrue(sent.isEmpty())
        offline = false
        choose("Try again")
        ready("Two minutes and it is done")
        ui.onNodeWithText("Try again").assertDoesNotExist()
        assertEquals(listOf("Antibiotic"), topics(asked().single()))
        tap("Cancel")
    }

    @Test
    fun repeatedCalendarEventsGetAnotherPhraseEachTime() {
        assertTrue(ui.activity.has(Manifest.permission.READ_CALENDAR))
        val account = "music@example.invalid"
        fun afternoon(days: Long) =
            LocalDate.now().plusDays(days).atTime(17, 0).atZone(ZoneId.systemDefault()).toInstant()
                .toEpochMilli()
        val calendar = TestCalendar(ui.activity.contentResolver, "Music", account)
        try {
            for (day in 1L..2L) calendar.add(
                "Alarmoment Piano lesson",
                afternoon(day),
                afternoon(day) + 3_600_000,
            )
            engine.refresh()
            waitFor { engine.data.value.choices.any { it.account == account } }
            val id = engine.data.value.choices.single { it.account == account }.id
            fun lessons() =
                engine.data.value.alarms.filter { it.source == id && it.active }.sortedBy { it.fire }
            tab("Calendars")
            ready("Categories")
            skipGuide()
            reveal(hasText("Music"))
            tap("Music")
            reveal(hasText("Prefix"))
            tap("Prefix")
            ready("2 matching alarms")
            pick("Phrase")
            pickAiPhrasing()
            reveal(hasText("Piano lesson"))
            reveal(hasText("Two minutes and it is done"))
            shot("ai-phrasing-calendar")
            reveal(hasText("Connect calendar"))
            tap("Connect calendar")
            ready("Confirm rule")
            tap("Confirm rule")
            waitFor { lessons().size == 2 && lessons().all { it.state == State.ARMED } }
            val (first, second) = lessons()
            waitFor { engine.nextAiPhrase(first) != null }
            // The prefix is only for the alarm rule, so the AI reads the event's name.
            assertEquals(listOf("Piano lesson"), topics(asked().single()))
            val phrase = engine.phraseFor(first)
            ring(first)
            assertNotEquals(phrase, engine.phraseFor(second))

            // The examples follow each new phrase while they are on screen.
            openTool("Challenge library")
            skipGuide()
            choose("My phrases")
            val shown = engine.phraseFor(first)
            reveal(hasText(shown))
            ring(first)
            assertNotEquals(shown, engine.phraseFor(first))
            ready(engine.phraseFor(first))
        } finally {
            engine.data.value.sources.firstOrNull { source ->
                engine.data.value.choices.any { it.account == account && it.id == source.id }
            }
                ?.let { source ->
                    engine.disconnect(source)
                    waitFor { engine.data.value.sources.none { it.id == source.id } }
                }
            calendar.remove()
        }
    }

    /** Chooses it for the open calendar and agrees to what it sends. */
    private fun pickAiPhrasing() {
        reveal(hasText("AI phrasing"))
        tap("AI phrasing")
        ready("Turn on AI phrasing?")
        tap("Turn on")
        waitFor { engine.aiRings }
    }

    private fun ferns(phrase: String, after: Long, days: Int = 127, day: Long = 0) =
        AlarmIdea(
            "Fern care",
            LocalTime.now().plusHours(after).withSecond(0).withNano(0).toString(),
            days,
            Task.PHRASE,
            explicitTask = false,
            scheduledDay = day,
            phrase = phrase,
        )

    private val saved
        get() = engine.ringPhrases.pool(PhraseNeeds.key("Fern care", spanish = false))

    /** How many alarms [ideas] became. The open screen may take the result before a test sees it. */
    private fun create(vararg ideas: AlarmIdea): Int {
        val before = engine.data.value.alarms.size
        engine.manualBatch(ideas.toList())
        waitFor { engine.batchSave.value?.pending != true }
        engine.clearBatchResult()
        return engine.data.value.alarms.size - before
    }

    /** Runs [body], then removes the alarms and the phrases it left. */
    private fun withoutTraces(body: (Set<String>) -> Unit) {
        val original = engine.data.value.alarms.map { it.id }.toSet()
        try {
            ui.runOnUiThread { engine.aiRings = true }
            body(original)
        } finally {
            engine.removeBatch(added(original).map { it.id })
            waitFor { added(original).isEmpty() }
            ui.runOnUiThread { engine.ringPhrases.clear() }
        }
    }

    @Test
    fun aDraftsOwnPhraseCountsOnceItsAlarmIsSaved() = withoutTraces { original ->
        val own = "Water the ferns first"
        ui.activity.groups().suggest = { asked, done ->
            sent.add(asked)
            done(
                if (asked.getString("action") == "aiRings") standInRings(asked)
                else
                    JSONObject(
                        """{"note":"","alarms":[{"title":"Fern care","time":"07:00",
                        "days":[1,2,3,4,5,6,7],"date":"","task":"PHRASE","phrase":"$own"}]}""",
                    ),
                "",
            )
        }
        ui.activity.aiOn = true
        openTool("Alarm assistant")
        skipGuide()
        request("Fern care every day at 7 am")
        val review = hasText("Review alarm") and hasClickAction()
        waitFor { ui.onAllNodes(review).fetchSemanticsNodes().isNotEmpty() }
        reveal(review)
        ui.onNode(review).performClick()
        ready("Personal alarm")
        reveal(hasText(own))
        assertEquals("Only opened", PhrasePool(), saved)
        fill("Label", "Read a book")
        waitFor { ui.onAllNodesWithText(own).fetchSemanticsNodes().isEmpty() }
        fill("Label", "Fern care")
        reveal(hasText(own))
        tap("Cancel")
        waitFor { ui.onAllNodesWithText("Personal alarm").fetchSemanticsNodes().isEmpty() }
        assertEquals("Cancelled", PhrasePool(), saved)
        reveal(review)
        ui.onNode(review).performClick()
        ready("Personal alarm")
        tap("Save")
        waitFor { added(original).singleOrNull()?.state == State.ARMED }
        assertEquals(own, engine.nextAiPhrase(added(original).single()))
    }

    @Test
    fun onlyCreatedDraftsBringTheirPhrases() = withoutTraces { original ->
        val yesterday = LocalDate.now().minusDays(1).toEpochDay()
        assertEquals(
            0,
            create(ferns("Water the ferns first", 1), ferns("Too late now", 1, 0, yesterday)),
        )
        assertEquals(PhrasePool(), saved)
        assertEquals(2, create(ferns("Later one", 2), ferns("Sooner one", 1)))
        val (sooner, later) = added(original).sortedBy { it.fire }
        assertEquals("Sooner one", engine.nextAiPhrase(sooner))
        ring(sooner)
        assertEquals("Later one", engine.nextAiPhrase(later))
    }

    @Test
    fun theLastPhraseCanBeReportedWhenNoneIsWaiting() = withoutTraces { original ->
        val only = "Two minutes and it is done"
        ui.activity.groups().suggest = { asked, done ->
            sent.add(asked)
            done(JSONObject("""{"rings":[["$only"]]}"""), "")
        }
        assertEquals(1, create(ferns("", 2)))
        val alarm = added(original).single()
        waitFor { engine.nextAiPhrase(alarm) == only }
        val row = hasText("Fern care", substring = true) and hasClickAction()
        reveal(row)
        ui.onNode(row).performClick()
        reveal(hasText(only))
        ring(alarm)
        waitFor { engine.nextAiPhrase(alarm) == null }
        reveal(hasText("Last time: “$only”"))
        reveal(hasText("Report suggestion"))
        shot("ai-phrasing-report")
    }

    /** What an alarm shows is what it will ask for, whichever tone was chosen since. */
    @Test
    fun anotherToneRingsOnceItsPhrasesArrive() = withoutTraces { original ->
        assertEquals(1, create(ferns("", 2)))
        val alarm = added(original).single()
        waitFor { engine.nextAiPhrase(alarm) != null }
        val gentle = engine.phraseFor(alarm)
        val service = ui.activity.groups().suggest
        ui.activity.groups().suggest = { _, done -> done(null, "offline") }
        val row = hasText("Fern care", substring = true) and hasClickAction()
        reveal(row)
        ui.onNode(row).performClick()
        reveal(hasText(gentle))
        ui.runOnUiThread { engine.aiTone = AiTone.STRICT }
        reveal(hasText(alarm.phrase))
        ready("Couldn’t reach the AI service. Check your connection.")
        ui.onNodeWithText(gentle).assertDoesNotExist()
        assertEquals(alarm.phrase, engine.phraseFor(alarm))
        ring(alarm)
        assertNull("It rings with the one on screen", engine.ringPhrases.current(alarm))

        // The ones in the earlier tone weren't lost.
        ui.runOnUiThread { engine.aiTone = AiTone.GENTLE }
        reveal(hasText(gentle))
        ui.activity.groups().suggest = service
        ui.runOnUiThread { engine.aiTone = AiTone.STRICT }
        waitFor { engine.nextAiPhrase(alarm) != null }
        assertEquals("strict", asked().last().getString("tone"))
    }

    @Test
    fun anAnswerFromBeforeTurningItOffIsNotKept() = withoutTraces { original ->
        var early: ((JSONObject?, String) -> Unit)? = null
        ui.activity.groups().suggest = { asked, done ->
            sent.add(asked)
            if (early == null) early = done else done(standInRings(asked), "")
        }
        assertEquals(1, create(ferns("", 2)))
        val alarm = added(original).single()
        waitFor { early != null }
        ui.runOnUiThread {
            engine.aiRings = false
            engine.aiRings = true
            checkNotNull(early)(JSONObject("""{"rings":[["Asked before turning it off"]]}"""), "")
        }
        waitFor { engine.nextAiPhrase(alarm) != null }
        assertFalse("Asked before turning it off" in saved.waiting)
        assertEquals(2, asked().size)
    }

    @Test
    fun aRingsPhraseIsForgottenWhenItsAlarmIsDone() = withoutTraces { original ->
        assertEquals(1, create(ferns("Water the ferns first", 2)))
        val alarm = added(original).single()
        for (on in listOf(true, false)) {
            ui.runOnUiThread { engine.aiRings = true }
            waitFor { engine.nextAiPhrase(alarm) != null }
            ring(alarm)
            ui.runOnUiThread { engine.aiRings = on }
            assertNotNull(engine.ringPhrases.current(alarm))
            // It isn't ringing, so the next change on this phone clears it.
            engine.refresh()
            waitFor { engine.ringPhrases.current(alarm) == null }
        }
    }
}
