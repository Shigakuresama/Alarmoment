package app.bridgealarm

import android.app.Notification
import android.media.AudioManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.core.content.edit
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.*
import org.junit.Test

/**
 * Only the disposable lab grants display access. The challenge opens over another app only after
 * the person turns it on. Android access alone, or turning it off, leaves only the alert.
 */
class AlarmDisplayTest : AlarmPhone() {
    private fun alert() =
        manager.activeNotifications.singleOrNull { it.id == Notices.RINGING_ID }?.notification

    /**
     * Opens Android's notification panel and taps the alert's button. A slow phone that is still
     * coming back from the alarm can put the first request aside until the next alert, so this asks
     * again, like someone who swipes down a second time. Android 17 can show the alert as one line,
     * and its button only once it is unfolded.
     */
    private fun pressChallenge() {
        var asked = 0L
        waitFor(20000, { "Open challenge missing from the alarm alert: ${describeWindows()}" }) {
            val now = SystemClock.elapsedRealtime()
            if (now - asked >= 3000) {
                asked = now
                shell("cmd statusbar expand-notifications")
            }
            // Android 9 writes it in capitals.
            var action = liveNode { it.text?.toString().equals("Open challenge", ignoreCase = true) }
            while (action != null && !action.isClickable) action = action.parent
            if (action == null) {
                var folded = liveNode { it.text?.startsWith("Alarm ringing") == true }
                while (folded != null && AccessibilityAction.ACTION_EXPAND !in folded.actionList)
                    folded = folded.parent
                folded?.performAction(AccessibilityNodeInfo.ACTION_EXPAND)
            }
            action?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun ringWhileUnlocked(
        setting: Boolean?,
        inApp: Boolean = false,
        fullScreenAccess: Boolean = true,
        call: Boolean = false,
        overCalls: Boolean = false,
        manualDuringRetry: Boolean = false,
    ) {
        val optedIn = setting == true
        // A call keeps the alert in front unless the person chose to open over calls too.
        val opens = optedIn && !manualDuringRetry && (!call || overCalls)
        // Screenshots document the ordinary journeys only.
        val shots = !call && !manualDuringRetry
        val audio = app.getSystemService(AudioManager::class.java)
        val mode = audio.mode
        val title = "Morning walk"
        val original =
            engine.prefs.takeIf { it.contains(AlarmDisplay.PREFERENCE) }
                ?.getBoolean(AlarmDisplay.PREFERENCE, true)
        val db = Store.open(app.createDeviceProtectedStorageContext())
        val dao = db.records()
        // Play installs on Android 14+ often lack full-screen notification access. Display over
        // other apps alone must still bring the challenge forward on an unlocked phone.
        if (!fullScreenAccess) shell("appops set ${app.packageName} USE_FULL_SCREEN_INTENT deny")
        try {
            check(dao.alarms().isEmpty() && manager.areNotificationsEnabled())
            check(app.full() == fullScreenAccess)
            check(AlarmDisplay.granted(app))
            engine.prefs.edit(commit = true) {
                if (setting == null) remove(AlarmDisplay.PREFERENCE)
                else putBoolean(AlarmDisplay.PREFERENCE, setting)
                // Already settled, so an install updated in place can't turn undecided into on.
                putBoolean(AlarmDisplay.SETTLED, true)
                putBoolean(AlarmDisplay.DURING_CALLS, overCalls)
                remove(AlarmDisplay.LAST)
            }
            assertEquals(optedIn, AlarmDisplay.enabled(app))
            assertEquals(overCalls, AlarmDisplay.duringCalls(app))
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            if (inApp) {
                shell("am start -W -n app.bridgealarm.dev/app.bridgealarm.MainActivity")
                // An earlier return to a ringing alarm can already have finished onboarding.
                // Verify the foreground activity and its window on either starting page.
                waitFor {
                    var resumed = false
                    instrumentation.runOnMainSync { resumed = engine.delivery.mainResumed }
                    resumed &&
                        instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() ==
                            app.packageName
                }
            } else {
                shell("am start -W -a android.settings.DISPLAY_SETTINGS")
                waitFor {
                    instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() ==
                        "com.android.settings"
                }
            }
            val at = System.currentTimeMillis() + 8000
            dao.put(Alarm(id, title, at, Task.PHRASE, phrase = title, clock = "08:00"))
            engine.refresh()
            waitFor(6500) { row()?.state == State.ARMED }
            if (call) {
                // The test runs in the app process, so its own communication mode is what the
                // alarm sees, like a video or voice chat in another app. Setting it needs the
                // shell's audio settings permission; the app itself never asks for it. Android
                // resets a communication mode with no audio after a few seconds, so set it just
                // before the alarm, whose own playback then keeps it.
                SystemClock.sleep((at - 1500 - System.currentTimeMillis()).coerceAtLeast(0))
                instrumentation.uiAutomation.adoptShellPermissionIdentity(
                    android.Manifest.permission.MODIFY_AUDIO_SETTINGS,
                )
                audio.mode = AudioManager.MODE_IN_COMMUNICATION
                assertEquals(AudioManager.MODE_IN_COMMUNICATION, audio.mode)
            }
            waitFor(17500) { row()?.state == State.RINGING && players() == 1 && alert() != null }
            val rang = SystemClock.elapsedRealtime()
            if (call) {
                assertEquals(AudioManager.MODE_IN_COMMUNICATION, audio.mode)
                if (!overCalls)
                    waitFor { AlarmDisplay.last(app)?.second == AlarmDisplay.Outcome.CALL }
            }
            if (manualDuringRetry) {
                // Both automatic starts are skipped. Open it from the alert while the assisted
                // retry is still waiting: the outcome must stay BLOCKED, never ASSISTED.
                val open = checkNotNull(alert()).contentIntent
                SystemClock.sleep((rang + 2000 - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                assertFalse(challengeVisible())
                assertNull(AlarmDisplay.last(app))
                open.send()
                waitForRingingWindow()
                waitFor(8000) { AlarmDisplay.last(app) != null }
                val (stored, outcome) = checkNotNull(AlarmDisplay.last(app))
                // The manual open resumed the challenge before the retry stored its outcome.
                val storedAt = stored - (System.currentTimeMillis() - SystemClock.elapsedRealtime())
                assertTrue(RingActivity.resumedAt in rang..storedAt)
                assertEquals(AlarmDisplay.Outcome.BLOCKED, outcome)
            } else if (!opens && !inApp) {
                val note = checkNotNull(alert())
                assertEquals(Notification.CATEGORY_ALARM, note.category)
                assertNotNull(note.fullScreenIntent)
                assertEquals(note.contentIntent, note.actions.single().actionIntent)
                assertNotEquals(note.fullScreenIntent, note.contentIntent)
                assertFalse(
                    note.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains(title),
                )
                waitFor {
                    shell("dumpsys window displays").lineSequence().any {
                        "mCurrentFocus=" in it && "com.android.settings" in it
                    }
                }
                assertFalse(challengeVisible())
                // The OS posts the notification before animating the banner into view.
                Thread.sleep(1450)
                assertFalse(challengeVisible())
                if (shots) captureScreen("alarm-banner")
                pressChallenge()
            }
            waitForRingingWindow()
            waitFor {
                liveNode { it.text?.toString() == title } != null &&
                    liveNode { it.isEditable } != null
            }
            // A heads-up banner can cover the prompt even after tapping Open challenge.
            // Retire its full-screen request while keeping a way back from the notification.
            waitFor(5000, { "Alarm banner still covers the active challenge" }) {
                alert()?.let {
                    it.fullScreenIntent == null &&
                        it.actions.single().actionIntent == it.contentIntent
                } == true
            }
            assertEquals(1, engine.data.value.ringing.size)
            assertEquals(1, players())
            Thread.sleep(850)
            assertTrue(challengeVisible())
            if (call && !overCalls)
                assertEquals(AlarmDisplay.Outcome.CALL, AlarmDisplay.last(app)?.second)
            if (shots)
                captureScreen(
                    if (inApp) "alarm-in-app"
                    else if (optedIn) "alarm-over-apps" else "alarm-from-alert",
                )
            if (!opens && !inApp && !manualDuringRetry) {
                // Reopening from the launcher must preserve the typed answer and quiet alert.
                enterAnswer("Morning")
                try {
                    waitFor { liveNode { it.isEditable && it.text?.toString() == "Morning" } != null }
                } catch (e: IllegalStateException) {
                    throw AssertionError("Typed answer missing: ${describeWindows()}", e)
                }
                shell("input keyevent 3")
                waitFor { !challengeVisible() }
                shell("am start -W -n app.bridgealarm.dev/app.bridgealarm.MainActivity")
                waitFor { challengeVisible() }
                try {
                    waitFor {
                        liveNode { it.isEditable && it.text?.toString() == "Morning" } != null
                    }
                } catch (e: IllegalStateException) {
                    throw AssertionError("Reopened answer missing: ${describeWindows()}", e)
                }
                waitFor { alert()?.let { it.fullScreenIntent == null } == true }
                assertEquals(1, engine.data.value.ringing.size)
                waitFor { players() == if (engine.audio.pausedFor(id)) 0 else 1 }
            }
            if (opens) {
                shell("input keyevent 3")
                waitFor { !challengeVisible() }
                instrumentation.waitForIdleSync()
                assertNotNull(alert())
                assertEquals(1, players())
                pressChallenge()
                waitForRingingWindow()
            }
            enterAnswer(title)
            waitFor {
                row()?.state == State.DONE &&
                    players() == 0 &&
                    alert() == null &&
                    !challengeVisible()
            }
        } finally {
            // A panel left open would cover the next test.
            shell("cmd statusbar collapse")
            if (call) {
                runCatching { audio.mode = mode }
                instrumentation.uiAutomation.dropShellPermissionIdentity()
            }
            if (!fullScreenAccess)
                shell("appops set ${app.packageName} USE_FULL_SCREEN_INTENT allow")
            engine.prefs.edit(commit = true) {
                if (original == null) remove(AlarmDisplay.PREFERENCE)
                else putBoolean(AlarmDisplay.PREFERENCE, original)
                remove(AlarmDisplay.DURING_CALLS)
            }
            if (row()?.state == State.RINGING) engine.complete(id)
            if (row()?.active == true) engine.enabled(id, false)
            waitFor { row()?.state != State.RINGING && row()?.active != true && players() == 0 }
            dao.get(id)?.let(dao::remove)
            engine.load()
            db.close()
        }
    }

    @Test fun turnedOffLeavesTheAlertInFront() = ringWhileUnlocked(false)

    @Test fun undecidedLeavesTheAlertInFrontEvenWithAccess() = ringWhileUnlocked(null)

    @Test fun turnedOnOpensTheChallengeOnce() = ringWhileUnlocked(true)

    @Test
    fun refusedDirectStartOpensWithTheAssist() {
        // Some phones refuse the direct start. Skip it to prove the assisted retry opens the
        // challenge, removes its helper window and reports the outcome in Settings.
        engine.prefs.edit(commit = true) { putBoolean("debugSkipDirectOpen", true) }
        try {
            ringWhileUnlocked(true)
            waitFor(6000) { AlarmDisplay.last(app)?.second == AlarmDisplay.Outcome.ASSISTED }
        } finally {
            engine.prefs.edit(commit = true) { remove("debugSkipDirectOpen") }
        }
    }

    @Test fun callKeepsTheAlertInFront() = ringWhileUnlocked(true, call = true)

    @Test
    fun openEvenDuringCallsOpensTheChallenge() =
        ringWhileUnlocked(true, call = true, overCalls = true)

    @Test
    fun manualOpenDuringTheRetryIsNotAssisted() {
        engine.prefs.edit(commit = true) {
            putBoolean("debugSkipDirectOpen", true)
            putBoolean("debugSkipAssistOpen", true)
        }
        try {
            ringWhileUnlocked(true, manualDuringRetry = true)
        } finally {
            engine.prefs.edit(commit = true) {
                remove("debugSkipDirectOpen")
                remove("debugSkipAssistOpen")
            }
        }
    }

    @Test fun visibleAppAlwaysOpensTheChallenge() = ringWhileUnlocked(false, inApp = true)

    /**
     * Applies the update rule as the first run after updating from 0.5.9 or earlier would, with
     * setup finished and Android access allowed, then checks what the app now does.
     */
    private fun settleAfterUpdate(bubblesOutside: Boolean, verify: () -> Unit) {
        val prefs = engine.prefs
        val bubbles = app.getSharedPreferences("gentle_reminders", android.content.Context.MODE_PRIVATE)
        val keys = listOf(AlarmDisplay.PREFERENCE, AlarmDisplay.SETTLED, SETUP_DONE)
        val saved = keys.associateWith { if (prefs.contains(it)) prefs.getBoolean(it, false) else null }
        val seen = if (prefs.contains(AlarmDisplay.SEEN_VERSION)) prefs.getInt(AlarmDisplay.SEEN_VERSION, 0) else null
        val outside = if (bubbles.contains("outside")) bubbles.getBoolean("outside", false) else null
        try {
            check(AlarmDisplay.granted(app))
            // Nothing stored yet, as on every install older than 0.5.10.
            prefs.edit(commit = true) {
                remove(AlarmDisplay.PREFERENCE)
                remove(AlarmDisplay.SETTLED)
                remove(AlarmDisplay.SEEN_VERSION)
                putBoolean(SETUP_DONE, true)
            }
            bubbles.edit(commit = true) { putBoolean("outside", bubblesOutside) }
            AlarmDisplay.settleOnce(app, updated = true)
            assertTrue(prefs.getBoolean(AlarmDisplay.SETTLED, false))
            assertEquals(BuildConfig.VERSION_CODE, prefs.getInt(AlarmDisplay.SEEN_VERSION, 0))
            verify()
            // Settling happens once: later runs of this version never apply the rule again.
            prefs.edit(commit = true) { remove(AlarmDisplay.PREFERENCE) }
            assertNull(AlarmDisplay.choice(app))
        } finally {
            prefs.edit(commit = true) {
                saved.forEach { (key, value) -> if (value == null) remove(key) else putBoolean(key, value) }
                if (seen == null) remove(AlarmDisplay.SEEN_VERSION) else putInt(AlarmDisplay.SEEN_VERSION, seen)
            }
            bubbles.edit(commit = true) {
                if (outside == null) remove("outside") else putBoolean("outside", outside)
            }
        }
    }

    /** 0.5.6 and earlier: access allowed and no bubbles on screen, so it stays on. */
    @Test
    fun anUpdateWithAccessKeepsOpeningOverApps() =
        settleAfterUpdate(bubblesOutside = false) {
            assertEquals(true, AlarmDisplay.choice(app))
            assertTrue(AlarmDisplay.enabled(app))
            assertFalse(AlarmDisplay.undecided(app))
            assertFalse(AlarmDisplay.wanted(app))
        }

    /** 0.5.8 and 0.5.9: access allowed only for bubbles never turns on alarms over apps. */
    @Test
    fun anUpdateWithBubblesOnScreenStaysUndecided() =
        settleAfterUpdate(bubblesOutside = true) {
            assertNull(AlarmDisplay.choice(app))
            assertFalse(AlarmDisplay.enabled(app))
            assertTrue(AlarmDisplay.undecided(app))
            assertFalse(engine.prefs.contains(AlarmDisplay.PREFERENCE))
        }

    private fun ringActivity(): RingActivity? {
        var ring: RingActivity? = null
        instrumentation.runOnMainSync {
            ring =
                ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<RingActivity>()
                    .firstOrNull { !it.isFinishing }
        }
        return ring
    }

    /**
     * Android can close a hidden challenge that is left out of recents. CI logs caught it as
     * "recent-task-trimmed" right after Home, before the app reopened. A new challenge window
     * must still bring back the answer the person had typed.
     */
    @Test
    fun reopeningAfterAndroidClosedTheChallengeKeepsTheAnswer() {
        val title = "Morning walk"
        val db = Store.open(app.createDeviceProtectedStorageContext())
        val dao = db.records()
        try {
            check(dao.alarms().isEmpty() && manager.areNotificationsEnabled())
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            shell("am start -W -n app.bridgealarm.dev/app.bridgealarm.MainActivity")
            waitFor {
                var resumed = false
                instrumentation.runOnMainSync { resumed = engine.delivery.mainResumed }
                resumed
            }
            val at = System.currentTimeMillis() + 8000
            dao.put(Alarm(id, title, at, Task.PHRASE, phrase = title, clock = "08:00"))
            engine.refresh()
            waitFor(6500) { row()?.state == State.ARMED }
            waitFor(17500) { row()?.state == State.RINGING && players() == 1 }
            waitForRingingWindow()
            waitFor { liveNode { it.isEditable } != null }
            enterAnswer("Morning")
            waitFor { liveNode { it.isEditable && it.text?.toString() == "Morning" } != null }
            val first = checkNotNull(ringActivity())
            // Do what Android's recent-task trim did: finish the hidden challenge, then Home.
            instrumentation.runOnMainSync { first.finish() }
            waitFor { first.isDestroyed }
            shell("input keyevent 3")
            waitFor { !challengeVisible() }
            shell("am start -W -n app.bridgealarm.dev/app.bridgealarm.MainActivity")
            waitFor { challengeVisible() && ringActivity().let { it != null && it !== first } }
            try {
                waitFor { liveNode { it.isEditable && it.text?.toString() == "Morning" } != null }
            } catch (e: IllegalStateException) {
                throw AssertionError("Reopened answer missing: ${describeWindows()}", e)
            }
            assertEquals(1, engine.data.value.ringing.size)
            enterAnswer(title)
            waitFor {
                row()?.state == State.DONE && players() == 0 && alert() == null &&
                    !challengeVisible()
            }
        } finally {
            if (row()?.state == State.RINGING) engine.complete(id)
            if (row()?.active == true) engine.enabled(id, false)
            waitFor { row()?.state != State.RINGING && row()?.active != true && players() == 0 }
            dao.get(id)?.let(dao::remove)
            engine.load()
            db.close()
        }
    }

    @Test
    fun overAppsAccessAloneOpensTheChallenge() {
        // Full-screen notification access can only be refused on Android 14 and later.
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 34)
        ringWhileUnlocked(true, fullScreenAccess = false)
    }
}
