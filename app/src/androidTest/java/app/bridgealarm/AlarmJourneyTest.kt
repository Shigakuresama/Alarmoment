package app.bridgealarm

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.job.JobScheduler
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextRange
import org.junit.Assert.*
import org.junit.Test

class AlarmJourneyTest : PhoneFlow() {
    private fun alarmManager() = ui.activity.getSystemService(AlarmManager::class.java)

    /** The optional voice-assistant check lives in Tutorials, not on the Calendars screen. */
    private fun openGeminiCheck() {
        tab("Calendars")
        ready("Categories")
        ui.onNodeWithText("Test a Gemini request").assertDoesNotExist()
        tab("Settings")
        ready("Alarm setup")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Tutorials"))
        choose("Tutorials")
        ready("Replay a guide, then try the feature.")
        ui.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Optional · Voice assistant check"))
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Test a Gemini request"))
        choose("Test a Gemini request")
    }

    @Test
    fun personalSetupAndCancellableTest() {
        assertFalse(ui.activity.has(Manifest.permission.READ_CALENDAR))
        val previous = alarmManager().nextAlarmClock?.triggerTime
        ready("Set up alarms")
        choose("Set up alarms")
        ready("Over your other apps")
        choose("Continue")
        ready("Your alarm setup")
        // Leaving the takeover off in setup is recorded, so Home does not ask again.
        assertFalse(engine.prefs.getBoolean(AlarmDisplay.PREFERENCE, true))
        ui.onNodeWithText("Allow calendar access").assertDoesNotExist()
        // Optional settings wait behind one button, after the test and the first alarm.
        ui.onNodeWithText("Full-screen alarms").assertDoesNotExist()
        ui.onNodeWithText("Test in 2 minutes").assertExists()
        shot("setup-summary")
        choose("Review settings")
        ready("Full-screen alarms")
        choose("Review settings")
        choose("Use my calendar")
        ready("Allow calendar access")
        shot("calendar-consent")
        choose("Go back")
        choose("Set a personal alarm")
        ready("Manual alarm")
        tap("Cancel")
        ready("No alarm scheduled")
        shot("first-launch")
        tab("Settings")
        ready("Alarm setup")
        shot("settings")
        choose("Alarm setup")
        ready("Full-screen alarms")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Test in 2 minutes"))
        choose("Test in 2 minutes")
        val row = { engine.data.value.alarms.singleOrNull { it.soundTest } }
        waitFor { row()?.state == State.ARMED }
        val timeout = row()!!.fire
        assertTrue(timeout - System.currentTimeMillis() in 90000..120000)
        assertEquals(timeout, alarmManager().nextAlarmClock?.triggerTime)
        ready("Lock your screen")
        tab("Alarms")
        ready("Scheduled on this phone")
        ui.onNodeWithText("In 3 min", substring = true).assertDoesNotExist()
        ui.onNodeWithText("In 2 min", substring = true).assertExists()
        shot("test-active")
        choose("Cancel test")
        waitFor { row() == null && alarmManager().nextAlarmClock?.triggerTime == previous }
        assertFalse(engine.prefs.contains("lastSoundTest"))
        assertFalse(ui.activity.has(Manifest.permission.READ_CALENDAR))
    }

    @Test
    fun silentPracticeKeepsTypoAtFirstDifference() {
        val rows = engine.data.value.alarms
        val expected = engine.phrase
        assertTrue(expected.length >= 4)
        // Dismiss is the default and has nothing to rehearse, so Home offers every challenge.
        assertEquals(Task.SIMPLE, engine.defaultTask)
        choose("Practice silently")
        ready("Silent practice")
        act("Practice Phrase")
        ready("Your answer")
        val input = ui.onNode(hasSetTextAction() and hasText("Your answer"))
        val typo = expected.replaceRange(2, 3, "#")
        input.performTextReplacement(typo)
        input.performImeAction()
        ready("Check the letter at the cursor, including accents and spaces.")
        val config = input.fetchSemanticsNode().config
        assertEquals(typo, config[SemanticsProperties.EditableText].text)
        assertEquals(TextRange(2), config[SemanticsProperties.TextSelectionRange])
        shot("typo")
        input.performTextReplacement(expected)
        ready("Silent practice")
        assertEquals(rows, engine.data.value.alarms)
        tab("Settings")
        ready("Challenge library")
        choose("Challenge library")
        ready("Silent practice")
        act("Practice Phrase")
        ready("Exit practice")
        choose("Exit practice")
        assertEquals(rows, engine.data.value.alarms)
    }

    @Test
    fun groupsExplainConnectionBeforeRegistration() {
        assertEquals("", BuildConfig.SHARING_ORIGIN)
        tab("Groups")
        ready("How to connect")
        choose("How to connect")
        ui.onNodeWithText("Username").assertDoesNotExist()
        ui.onNodeWithText("Password").assertDoesNotExist()
        ui.onNodeWithText("six-digit code", substring = true).assertExists()
        shot("offline-groups")
    }

    // The first phrase from a label loads the model off the UI thread. It shows at once on an idle
    // phone, and only after many seconds on a busy one.
    private val firstPhrase = 30000L

    private fun saveAlarm() {
        val save = hasText("Save") and isEnabled()
        ui.waitUntil(firstPhrase) { ui.onAllNodes(save).fetchSemanticsNodes().size == 1 }
        ui.onNode(save).performClick()
    }

    @Test
    fun nextAlarmActionsKeepTheSkippedDayAcrossRenameAndPractice() {
        val title = "Morning walk"
        val renamed = "Morning swim"
        waitFor { engine.data.value.ready }
        check(engine.data.value.alarms.none { it.manual && it.active })
        fun current() = engine.data.value.alarms.singleOrNull { it.manual && it.active }
        try {
            ui.onNodeWithContentDescription("Add alarm").performClick()
            pick("Daily")
            fill("Label", title)
            saveAlarm()
            ready("Skip next")
            val original = checkNotNull(current())
            assertEquals(State.ARMED, original.state)
            ui.onAllNodesWithText(title, substring = true).assertCountEquals(1)
            ui.onNodeWithText("Coming up").assertDoesNotExist()
            shot("next-personal")
            choose("Practice")
            ready("Exit practice")
            choose("Exit practice")
            assertEquals(original.fire, current()?.fire)
            choose("Skip next")
            ready("Undo skip")
            val skipped = checkNotNull(current())
            assertTrue(skipped.fire > original.fire)
            assertEquals(original.id, skipped.id)
            shot("skipped")
            choose("Edit")
            ready("Manual alarm")
            fill("Label", renamed)
            saveAlarm()
            try {
                waitFor { current()?.title == renamed && current()?.state == State.ARMED }
            } catch (failure: Throwable) {
                shot("rename-failed")
                val result = engine.manualSave.value
                val save = ui.onAllNodes(hasText("Save") and isEnabled()).fetchSemanticsNodes().size
                throw AssertionError(
                    "row=${current()?.state}, renamed=${current()?.title == renamed}, " +
                        "saving=${result?.pending}, stored=${result?.stored}, enabled=$save",
                    failure,
                )
            }
            ready("Undo skip")
            assertEquals(skipped.fire, current()?.fire)
            assertEquals(skipped.skippedDay, current()?.skippedDay)
            choose("Undo skip")
            ready("Skip next")
            assertEquals(original.fire, current()?.fire)
            // The expanded controls still expose pause and resume.
            ui.onNodeWithContentDescription("Alarm options").performClick()
            ui.waitUntil(10000) {
                countWhileResumed { ui.onAllNodesWithContentDescription("Pause alarm") } == 1
            }
            // The panel has no pencil of its own, so editing is one of its actions.
            ui.onNodeWithContentDescription("Edit alarm").assertExists()
            act("Pause alarm")
            waitFor {
                engine.data.value.alarms.any { it.id == original.id && it.state == State.PAUSED }
            }
            readyToAct("Options")
            act("Options")
            act("Resume alarm")
            ready("Skip next")
            assertEquals(original.id, current()?.id)
        } finally {
            val row =
                engine.data.value.alarms.firstOrNull {
                    it.manual && it.title in listOf(title, renamed)
                }
            if (row != null) {
                engine.modify(row.id, true)
                waitFor { engine.data.value.alarms.none { it.id == row.id } }
            }
        }
    }

    @Test
    fun writeFailureKeepsDraftAndRetryCreatesOneAlarm() {
        val context = ui.activity.createDeviceProtectedStorageContext()
        val db = Store.open(context)
        val connection = db.openHelper.writableDatabase
        val name = "Studio write test"
        val trigger = "reject_synthetic_insert"
        check(db.records().alarms().none { it.title == name })
        try {
            connection.execSQL(
                "CREATE TRIGGER $trigger BEFORE INSERT ON Alarm WHEN NEW.title = '$name' BEGIN SELECT RAISE(ABORT, 'Synthetic storage failure'); END",
            )
            ui.onNodeWithContentDescription("Add alarm").performClick()
            fill("Label", name)
            pick("Phrase")
            // Resolving a new label replaces the progress bar and changes the dialog layout.
            ready("Practice phrase", firstPhrase)
            pick("Fixed phrase")
            fill("Your exact phrase", "Café first")
            saveAlarm()
            ready("Couldn’t save. Your edits are here. Try again.")
            ui.onNode(hasSetTextAction() and hasText("Label")).assertTextContains(name)
            ui.onNode(hasSetTextAction() and hasText("Your exact phrase"))
                .assertTextContains("Café first")
            shot("draft-retry")
            assertTrue(db.records().alarms().none { it.title == name })
            connection.execSQL("DROP TRIGGER $trigger")
            saveAlarm()
            waitFor {
                engine.data.value.alarms.singleOrNull { it.title == name }?.state == State.ARMED
            }
            ready("Scheduled on this phone")
            assertEquals(1, db.records().alarms().count { it.title == name })
        } finally {
            connection.execSQL("DROP TRIGGER IF EXISTS $trigger")
            db.records()
                .alarms()
                .singleOrNull { it.title == name }
                ?.let { row ->
                    engine.enabled(row.id, false)
                    waitFor { db.records().get(row.id)?.state == State.PAUSED }
                    db.records().remove(row)
                    engine.load()
                }
            db.close()
        }
    }

    @Test
    fun leadOnlyReviewAndGeminiReceipt() {
        waitFor { engine.data.value.sources.any { it.prefix == "Focus" } }
        val source = engine.data.value.sources.single { it.prefix == "Focus" }
        val before = engine.data.value.alarms.filter { it.source == source.id && it.active }
        assertEquals(2, before.size)
        tab("Calendars")
        ready("Edit rules")
        choose("Edit rules")
        customAdvance()
        ready("Apply")
        ui.onNodeWithContentDescription("Seconds").performTextReplacement("45")
        tap("Apply")
        ready("45 s early")
        choose("Save rules")
        ready("Change · 2")
        val precise = ui.activity.time(before.minOf { it.start } - 45_000L)
        ui.onNodeWithText("→ $precise", substring = true).assertExists()
        shot("advance-calendar")
        tap("Cancel")
        assertEquals(0, engine.data.value.sources.single { it.id == source.id }.leadSeconds)
        choose("15 min")
        choose("Save rules")
        ready("Change · 2")
        val event = before.minBy { it.start }
        val time = event.start - 900000L
        val at = ui.activity.time(time)
        ui.onNodeWithText("→ $at", substring = true).assertExists()
        shot("lead-review")
        tap("Cancel")
        assertEquals(0, engine.data.value.sources.single { it.id == source.id }.leadSeconds)
        assertEquals(
            before.map { it.fire },
            engine.data.value.alarms.filter { it.source == source.id && it.active }.map { it.fire },
        )
        choose("Save rules")
        tap("Confirm rule")
        waitFor {
            engine.data.value.alarms.any {
                it.id == event.id && it.state == State.ARMED && it.fire == time
            }
        }
        openGeminiCheck()
        ready("Choose the test event")
        choose("Choose the test event")
        ready("Focusing today")
        choose("Focusing today")
        ready("Title needs “Focus”")
        ui.onNodeWithText("Set just this alarm", substring = true).assertExists()
        shot("gemini-mismatch")
        choose("Check another event")
        choose(event.title)
        ready("Title starts with “Focus”")
        ui.onNodeWithText("Scheduled on this phone · ", substring = true)
            .performScrollTo()
            .assertTextContains(at, substring = true)
        shot("gemini-verified")
        tab("Alarms")
        ready("Scheduled on this phone")
        ready("Events")
        ui.onNodeWithText("Event found in Studio").assertDoesNotExist()
        shot("calendar-home")
        choose("Why this time?")
        ready("Event found in Studio")
        ui.onNodeWithText("Phrase alarm set for $at").performScrollTo().assertIsDisplayed()
        shot("why-calendar")
        choose("Hide details")
        choose("Events")
        // Home and the event sheet both show the calendar name. Check the sheet itself.
        val close = hasContentDescription("Close")
        val sheet = hasAnyAncestor(hasAnyDescendant(close))
        ui.onNode(hasText("Studio") and sheet).assertIsDisplayed()
        ui.onNode(close).assertIsDisplayed().performClick()
        ready("Scheduled on this phone")
        val manager = ui.activity.getSystemService(NotificationManager::class.java)
        val receipt = manager.activeNotifications.first { it.notification.channelId == "schedule" }
        receipt.notification.contentIntent.send()
        // Android may briefly detach every Compose root while delivering the notification.
        // Allow an empty frame here only. The real dialog and event must still appear.
        val title = "Current alarm status"
        ui.waitUntil("Schedule notification opens the current alarm status", 10000) {
            ui.onAllNodesWithText(title)
                .fetchSemanticsNodes(atLeastOneRootRequired = false)
                .isNotEmpty()
        }
        ui.onNodeWithText(title).assertIsDisplayed()
        ui.onNode(hasText(event.title) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        shot("current-status")
        tap("Done")
    }

    @Test
    fun withNoSourceAndNoAccessNothingKeepsWatching() {
        assertFalse(ui.activity.canReadFeeds())
        val jobs = ui.activity.getSystemService(JobScheduler::class.java)
        fun watching() = jobs.allPendingJobs.any { it.service.className == FeedJob::class.java.name }
        waitFor { engine.data.value.ready }
        assertTrue(engine.data.value.sources.isEmpty())
        // What a source disconnected after access was turned off would leave behind.
        FeedJob.watch(ui.activity.applicationContext, true)
        assertTrue(watching())
        engine.refresh()
        waitFor { !watching() }
    }

    @Test
    fun aSectionRetainsScrollAndReselectingItReturnsToTheTop() {
        waitFor { engine.data.value.sources.isNotEmpty() }
        fun position(): Float {
            val lists = ui.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes()
            // Seen once on CI with no list after reselecting a tab: say what was on screen.
            check(lists.size == 1) {
                "${lists.size} lists. " + ui.onAllNodes(isRoot())[0].printToString(maxDepth = 8)
            }
            return lists[0].config[SemanticsProperties.VerticalScrollAxisRange].value()
        }
        for (section in listOf("Calendars", "Alarms")) {
            tab(section)
            ui.waitForIdle()
            val top = position()
            assertEquals(section, 0f, top, .01f)
            ui.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp() }
            ui.waitForIdle()
            val scrolled = position()
            assertTrue(section, scrolled > top)
            tab("Settings")
            ready("Challenge library")
            tab(section)
            ui.waitForIdle()
            assertEquals(section, scrolled, position(), .01f)
            tab(section)
            ui.waitForIdle()
            assertEquals(section, top, position(), .01f)
        }
    }

    @Test
    fun accessDeniedNeverShowsAnArmedTime() {
        assertFalse(ui.activity.exact())
        waitFor {
            engine.data.value.ready &&
                engine.data.value.alarms.count { it.state == State.ERROR } >= 2
        }
        ready("Not scheduled")
        ready("No alarm scheduled")
        ui.onNodeWithText("Scheduled on this phone").assertDoesNotExist()
        shot("needs-access")
        ui.onNodeWithText("Coming up").assertDoesNotExist()
        ui.onNodeWithText("View pending", substring = true).performScrollTo().performClick()
        ready("Pending alarms")
        ui.onNode(hasText("Focus Design review", substring = true) and hasClickAction())
            .assertIsDisplayed()
        shot("pending-alarms")
        ui.onNodeWithContentDescription("Close").performClick()
        openGeminiCheck()
        choose("Choose the test event")
        choose("Focus Design review")
        ready("Exact alarm access is off")
        ui.onNodeWithText("Scheduled on this phone", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Allow exact alarms").performScrollTo().assertIsDisplayed()
    }
}
