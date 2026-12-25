package app.bridgealarm

import androidx.compose.ui.test.*
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** An answer the way the service sends it from version 2 on. */
internal fun standInAnswer(
    note: String,
    alarms: String = "[]",
    bubbles: String = "[]",
    list: String = "",
    day: String = "",
    open: String = "",
): JSONObject =
    JSONObject()
        .put("alarms", JSONArray(alarms))
        .put("bubbles", JSONArray(bubbles))
        .put("list", list)
        .put("day", day)
        .put("open", open)
        .put("note", note)

/** What the assistant does besides alarms: reminders, what this phone has saved, and answers. */
class AiAnswersTest : StandInAi() {
    private val store
        get() = ui.activity.bubbles

    private fun water(every: Int) =
        """[{"text":"Drink water","every":$every,"upTo":0,"from":"09:00","until":"21:00"}]"""

    private fun openAssistant() {
        ui.activity.aiOn = true
        openTool("Alarm assistant")
        skipGuide()
        ready("How can I help?")
    }

    /** Each request gets the next of these answers. */
    private fun answers(vararg replies: JSONObject) {
        val left = ArrayDeque(replies.toList())
        ui.activity.groups().suggest = { asked, done ->
            sent.add(asked)
            done(left.removeFirst(), "")
        }
    }

    private fun example(words: String) {
        reveal(hasText(words))
        tap(words)
    }

    private fun change(words: String) {
        fill("Change my draft", words)
        ui.onNodeWithContentDescription("Send request").performClick()
    }

    /** Reminders stay inside the app here, and the ones a test adds go away with it. */
    private fun withReminders(block: (Set<String>) -> Unit) {
        val before = store.reminders.value.map { it.id }.toSet()
        val outside = store.outside.value
        try {
            ui.runOnIdle { store.setOutside(false) }
            block(before)
        } finally {
            ui.runOnIdle {
                for (entry in store.reminders.value) if (entry.id !in before) store.delete(entry.id)
                if (outside) store.setOutside(true)
            }
        }
    }

    private fun addedTo(before: Set<String>) = store.reminders.value.filter { it.id !in before }

    private fun withAlarms(rows: List<Alarm>, block: () -> Unit) {
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        try {
            rows.forEach { db.records().put(it) }
            engine.refresh()
            waitFor { rows.all { row -> engine.data.value.alarms.any { it.id == row.id } } }
            block()
        } finally {
            rows.forEach { db.records().remove(it) }
            engine.refresh()
            waitFor { rows.none { row -> engine.data.value.alarms.any { it.id == row.id } } }
            db.close()
        }
    }

    private fun alarm(id: String, title: String, day: LocalDate, hour: Int): Alarm {
        val at = day.atTime(hour, 0)
        return Alarm(
            id,
            title,
            at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            Task.SIMPLE,
            clock = at.toLocalTime().toString(),
            scheduledDay = day.toEpochDay(),
        )
    }

    @Test
    fun aReminderIsADraftUntilItsOwnButtonSavesIt() = withReminders { before ->
        answers(
            standInAnswer("A sip of water every hour while you are up.", bubbles = water(60)),
            standInAnswer("Now every two hours.", bubbles = water(120)),
        )
        openAssistant()
        example("A bubble to drink water every hour")
        ready("Draft · not saved")
        assertEquals(2, sent.single().getInt("version"))
        assertFalse(sent.single().has("bubbles"))
        reveal(hasText("Every hour", substring = true))
        shot("ai-bubble-draft")
        choose("Test bubble")
        ready("Bubble preview")
        tap("Done")
        assertTrue("Testing saves nothing", addedTo(before).isEmpty())

        // Words change the draft, so it goes along with them.
        change("Make it every two hours")
        ready("Now every two hours.")
        val draft = sent.last().getJSONArray("bubbles").getJSONObject(0)
        assertEquals("Drink water", draft.getString("text"))
        assertEquals(60, draft.getInt("every"))
        reveal(hasText("Every 2 h", substring = true))
        ui.onNodeWithText("Every hour", substring = true).assertDoesNotExist()

        choose("Save and enable")
        ready("Saved · active")
        val entry = addedTo(before).single()
        assertEquals("Drink water", entry.rule.text)
        assertEquals(120, entry.rule.every)
        assertTrue(entry.rule.enabled)
        ui.onNodeWithText("Save and enable").assertDoesNotExist()
        shot("ai-bubble-saved")
        choose("Open Bubbles")
        ready("Bubble reminders")
        reveal(hasText("Every 2 h", substring = true))
    }

    @Test
    fun alarmsAndRemindersFromOneRequestAreSavedApart() = withReminders { before ->
        val original = engine.data.value.alarms
        answers(
            standInAnswer(
                "An alarm for the gym, and water while you train.",
                """[{"title":"Gym bag","time":"18:00","days":[1,3,5],"date":"","task":"","phrase":""}]""",
                water(30),
            ),
        )
        openAssistant()
        request("Gym on Monday, Wednesday and Friday at 6 pm, and water every half hour")
        ready("Draft · not saved")
        reveal(hasText("Save this reminder before the alarms.", substring = true))
        reveal(hasText("Draft · not scheduled"))
        shot("ai-mixed-drafts")

        choose("Edit reminder")
        fill("Reminder phrase", "Drink a full glass")
        ui.onNode(hasText("Save and enable") and hasAnyAncestor(isDialog())).performClick()
        ready("Saved · active")
        val entry = addedTo(before).single()
        assertEquals("Drink a full glass", entry.rule.text)
        assertEquals(30, entry.rule.every)
        // The alarm is still a draft of its own.
        ui.onNodeWithText("Save this reminder before the alarms.", substring = true)
            .assertDoesNotExist()
        reveal(hasText("Gym bag"))
        reveal(hasText("Review alarm"))
        assertEquals(original, engine.data.value.alarms)
    }

    @Test
    fun savedAlarmsAndRemindersAreListedAndNeverSent() {
        val tomorrow = LocalDate.now().plusDays(1)
        val run = alarm("test-listed-run", "Morning run", tomorrow, 7)
        val dentist = alarm("test-listed-dentist", "Dentist", tomorrow.plusDays(2), 10)
        val gym = alarm("test-listed-gym", "Old gym", tomorrow, 8).copy(state = State.PAUSED)
        val names = listOf(run, dentist, gym).map { it.title }
        withAlarms(listOf(dentist, gym, run)) {
            answers(
                standInAnswer("This rings tomorrow.", list = "alarms", day = "$tomorrow"),
                standInAnswer("Here is everything you saved.", list = "alarms"),
                standInAnswer("Your reminders are here.", list = "bubbles"),
            )
            openAssistant()
            example("What alarms do I have tomorrow?")
            ready("This rings tomorrow.")
            reveal(hasText(run.title, substring = true))
            for (other in listOf(dentist, gym))
                ui.onNodeWithText(other.title, substring = true).assertDoesNotExist()
            shot("ai-list-tomorrow")

            // A listed alarm opens like the same one in Alarms, and the answer is still there after.
            act("Edit ${run.title}")
            ready("Personal alarm")
            tap("Cancel")
            ready("This rings tomorrow.")

            request("Show me all of them")
            ready("Here is everything you saved.")
            for (title in names) reveal(hasText(title, substring = true))
            shot("ai-list-all")

            request("Which reminders do I have?")
            ready("Your reminders are here.")
            if (store.reminders.value.isEmpty()) reveal(hasText("You have no bubble reminders yet."))
            else reveal(hasText("Show reminders"))
            for (title in names) ui.onNodeWithText(title, substring = true).assertDoesNotExist()

            assertEquals(3, sent.size)
            for (title in names)
                assertFalse("“$title” left the phone", sent.any { title in it.toString() })
        }
    }

    @Test
    fun anAnswerOpensItsPageAndIsThereAfterBack() {
        val note = "Let Alarmoment show alarms full screen. Alarm setup says what is missing."
        answers(standInAnswer(note, open = "SETUP"))
        openAssistant()
        request("Why does my alarm only show a notification?")
        ready(note)
        shot("ai-answer")
        choose("Open Alarm setup")
        waitFor { ui.onAllNodesWithText(note).fetchSemanticsNodes().isEmpty() }
        skipGuide()
        androidx.test.espresso.Espresso.pressBack()
        ready(note)
        reveal(hasText("Open Alarm setup"))
        ui.activityRule.scenario.recreate()
        ready(note)

        // Opening the assistant again starts a new conversation.
        tab("Alarms")
        readyHome()
        openTool("Alarm assistant")
        ready("How can I help?")
        ui.onNodeWithText(note).assertDoesNotExist()
        ui.onNodeWithText("Open Alarm setup").assertDoesNotExist()
    }

    @Test
    fun aQuestionWithoutConnectionComesBackToTheField() {
        val question = "How do I skip an alarm just once?"
        openAssistant()
        ui.activity.groups().suggest = { asked, done ->
            sent.add(asked)
            done(null, "offline")
        }
        example(question)
        ready("Couldn’t reach the AI service. Check your connection.")
        reveal(hasSetTextAction() and hasText(question))
        // This phone only reads requests for alarms, so a question is no reason to ask for a time.
        ui.onNodeWithText("I need one clear time.").assertDoesNotExist()
        shot("ai-question-offline")
    }
}
