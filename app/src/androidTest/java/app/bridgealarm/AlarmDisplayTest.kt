package app.bridgealarm

import android.app.Notification
import android.view.accessibility.AccessibilityNodeInfo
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

    private fun pressChallenge() {
        shell("cmd statusbar expand-notifications")
        waitFor(8000, { "Open challenge missing from the alarm alert" }) {
            var action = liveNode { it.text?.toString() == "Open challenge" }
            while (action != null && !action.isClickable) action = action.parent
            action?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun ringWhileUnlocked(
        setting: Boolean?,
        inApp: Boolean = false,
        fullScreenAccess: Boolean = true,
    ) {
        val optedIn = setting == true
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
            }
            assertEquals(optedIn, AlarmDisplay.enabled(app))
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
            waitFor(17500) { row()?.state == State.RINGING && players() == 1 && alert() != null }
            if (!optedIn && !inApp) {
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
                captureScreen("alarm-banner")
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
            captureScreen(
                if (inApp) "alarm-in-app"
                else if (optedIn) "alarm-over-apps" else "alarm-from-alert",
            )
            if (!optedIn && !inApp) {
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
            if (optedIn) {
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
            if (!fullScreenAccess)
                shell("appops set ${app.packageName} USE_FULL_SCREEN_INTENT allow")
            engine.prefs.edit(commit = true) {
                if (original == null) remove(AlarmDisplay.PREFERENCE)
                else putBoolean(AlarmDisplay.PREFERENCE, original)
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

    @Test fun visibleAppAlwaysOpensTheChallenge() = ringWhileUnlocked(false, inApp = true)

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
