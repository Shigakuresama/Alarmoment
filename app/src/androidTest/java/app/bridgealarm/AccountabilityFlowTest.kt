package app.bridgealarm

import android.app.AlarmManager
import android.content.Context
import androidx.compose.ui.test.*
import java.time.LocalTime
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

/** Edit locks, the cheat banner and the guard's disclosure. Fictitious data, silent. */
class AccountabilityFlowTest : ToolFlow() {
    private fun rows() = engine.data.value.alarms

    private fun manager() = ui.activity.getSystemService(AlarmManager::class.java)

    private fun personal(id: String, title: String, inMinutes: Long, lock: Int): Alarm {
        val clock = LocalTime.now().plusMinutes(inMinutes).withSecond(0).withNano(0).toString()
        return Alarm(
            id,
            title,
            manualTiming(null, clock, 0, System.currentTimeMillis()).at,
            Task.MATH,
            clock = clock,
            lockEditsMinutes = lock,
        )
    }

    private fun lockPrefs() =
        ui.activity
            .createDeviceProtectedStorageContext()
            .getSharedPreferences("accountability_lock", Context.MODE_PRIVATE)

    @Test
    fun aLockedAlarmCannotBeEditedPausedOrDeleted() {
        skipGuide()
        val title = "Bring the water"
        val row = personal("test-lock-water", title, 180, LOCK_UNTIL_RINGS)
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        val before = manager().nextAlarmClock?.triggerTime
        try {
            db.records().put(row)
            engine.refresh()
            waitFor { rows().any { it.id == row.id && it.state == State.ARMED } }
            val note = "Locked until it rings · No edits, pauses or deletes"
            reveal(hasContentDescription(note))
            ui.onNodeWithContentDescription("Edit $title").assertDoesNotExist()
            // Options show why, with no way to change it.
            val listed = hasText(title, substring = true) and hasClickAction()
            reveal(listed)
            ui.onNode(listed).performClick()
            reveal(hasText(note))
            shot("edit-lock")
            ui.onNodeWithContentDescription("Delete alarm").assertDoesNotExist()
            ui.onNodeWithContentDescription("Pause alarm").assertDoesNotExist()
            ui.onNodeWithContentDescription("Edit alarm").assertDoesNotExist()
            // The engine refuses every change too, even from a stale screen.
            engine.modify(row.id, true)
            engine.enabled(row.id, false)
            engine.pauseUntil(row.id, row.fire.localDay() + 3)
            val request = UUID.randomUUID().toString()
            engine.manual(
                request,
                "Changed",
                "05:00",
                0,
                Task.CODE,
                row.id,
                "",
                ManualPhrase.FIXED,
                "I am awake",
            )
            // One serial writer: once the edit is answered, the earlier calls were handled too.
            waitFor {
                engine.manualSave.value?.let { it.request == request && !it.pending } == true
            }
            assertFalse(engine.manualSave.value!!.stored)
            val kept = rows().single { it.id == row.id }
            assertEquals(State.ARMED, kept.state)
            assertEquals(title, kept.title)
            assertEquals(row.fire, kept.fire)
            assertEquals(Task.MATH, kept.task)
        } finally {
            // Unlock the test row, then remove it the normal way.
            db.records().get(row.id)?.let { db.records().put(it.copy(lockEditsMinutes = 0)) }
            engine.refresh()
            waitFor { rows().none { it.id == row.id && it.lockEditsMinutes != 0 } }
            engine.modify(row.id, true)
            waitFor { rows().none { it.id == row.id } }
            db.close()
        }
        assertEquals(before, manager().nextAlarmClock?.triggerTime)
    }

    @Test
    fun theCheatBannerShowsTheExactMessageAndHasNoClose() {
        skipGuide()
        try {
            AccountabilityLock.recordCheat(ui.activity, "emergency_exit")
            val message =
                "You have cheated your way out of the alarm. Do you feel proud? Be accountable."
            readyHome()
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
            ui.waitUntil(7000) {
                ui.onAllNodesWithTag(CHEAT_BANNER_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            val banner = ui.onNodeWithTag(CHEAT_BANNER_TAG)
            banner.assertIsDisplayed()
            banner.assert(hasText(message, substring = true))
            banner.assert(hasText("7 days left", substring = true))
            shot("cheat-banner")
            // Nothing inside it can be tapped: it ends only when the 7 days pass.
            assertTrue(
                ui.onAllNodes(hasAnyAncestor(hasTestTag(CHEAT_BANNER_TAG)) and hasClickAction())
                    .fetchSemanticsNodes()
                    .isEmpty(),
            )
            banner.assert(hasClickAction().not())
            ui.onNode(hasAnyAncestor(hasTestTag(CHEAT_BANNER_TAG)) and hasContentDescription("Close"))
                .assertDoesNotExist()
        } finally {
            lockPrefs().edit().remove("localCheatedUntil").remove("lastCheatReason").commit()
        }
    }

    @Test
    fun theGuardExplainsItselfBeforeAndroidSettingsOpen() {
        skipGuide()
        AccountabilityGuardService.setOptIn(ui.activity, false)
        try {
            tab("Settings")
            ready("Alarm setup")
            reveal(hasTestTag(GUARD_SWITCH_TAG))
            ui.onNodeWithTag(GUARD_SWITCH_TAG).assertIsOff().performClick()
            ui.waitUntil(5000) {
                ui.onAllNodesWithText("Before you turn it on").fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText("leaves emergency and phone apps untouched", substring = true)
                .assertExists()
            ui.onNodeWithText("No data is collected", substring = true).assertExists()
            ui.onNodeWithText("only while a strict accountability alarm is ringing", substring = true)
                .assertExists()
            ui.onNodeWithText("10–15 second", substring = true).assertExists()
            shot("guard-disclosure")
            // Declining keeps it off and never leaves Alarmoment.
            ui.onNodeWithText("Not now").performClick()
            ui.waitForIdle()
            ui.onNodeWithText("Before you turn it on").assertDoesNotExist()
            ui.onNodeWithTag(GUARD_SWITCH_TAG).assertIsOff()
            assertFalse(AccountabilityGuardService.optedIn(ui.activity))
            ui.waitUntil(5000) { ui.activity.hasWindowFocus() }
        } finally {
            AccountabilityGuardService.setOptIn(ui.activity, false)
        }
    }
}
