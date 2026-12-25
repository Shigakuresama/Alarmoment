package app.bridgealarm

import android.app.KeyguardManager
import org.junit.Assert.*
import org.junit.Test

/** The name of a real alarm, on a phone that locks and unlocks while it rings. */
class RingNameTest : AlarmPhone() {
    private val title = "Morning walk"
    private val stop = "Hold · Stop"
    private val keyguard = app.getSystemService(KeyguardManager::class.java)

    private fun named() = liveNode { it.text?.toString() == title } != null

    /** Turns the screen off and on, so that the alarm is over the lock screen again. */
    private fun lock() {
        shell("input keyevent 223")
        waitFor { keyguard.isKeyguardLocked }
        shell("input keyevent 224")
        waitFor(12000) { challengeVisible() && button(stop) != null }
        assertTrue(keyguard.isKeyguardLocked)
    }

    @Test
    fun aLockedPhoneShowsTheNameOnlyWhileItsSwitchIsOn() {
        check(app.full() && manager.areNotificationsEnabled())
        val db = Store.open(app.createDeviceProtectedStorageContext())
        val dao = db.records()
        val saved = engine.options.read()
        assertTrue("On unless someone turns it off", saved.nameWhenLocked)
        // Emulators start without a lock screen, and then the phone never counts as locked.
        val open = shell("locksettings get-disabled").trim()
        try {
            shell("locksettings set-disabled false")
            engine.options.save(saved.copy(nameWhenLocked = false))
            sleepBeforeScheduling()
            val at = System.currentTimeMillis() + 7000L
            dao.put(Alarm(id, title, at, Task.SIMPLE, clock = "08:00"))
            engine.refresh()
            waitFor(5500) { row()?.state == State.ARMED }
            confirmSleepingAfterScheduling()
            waitForRingingWindow(19000)
            waitFor { button(stop) != null }
            assertTrue(keyguard.isKeyguardLocked)
            assertFalse("Hidden on the locked phone", named())
            captureScreen("name-hidden")

            shell("wm dismiss-keyguard")
            waitFor(details = { "No name on the unlocked phone" }) { named() }
            assertFalse(keyguard.isKeyguardLocked)
            captureScreen("name-unlocked")

            lock()
            assertFalse("Hidden again once the phone locks", named())

            engine.options.save(saved)
            shell("wm dismiss-keyguard")
            waitFor { !keyguard.isKeyguardLocked && named() }
            lock()
            assertTrue("Shown on the locked phone", named())
            captureScreen("name-locked")

            press(stop)
            waitFor(16000) { row()?.state == State.DONE && players() == 0 && !challengeVisible() }
        } catch (failure: Throwable) {
            runCatching { captureScreen("failed-name") }
            throw failure
        } finally {
            if (row()?.state == State.RINGING) engine.complete(id)
            if (row()?.active == true) engine.enabled(id, false)
            engine.options.save(saved)
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            shell("locksettings set-disabled $open")
            waitFor { row()?.state != State.RINGING && row()?.active != true && players() == 0 }
            dao.get(id)?.let(dao::remove)
            engine.load()
            db.close()
        }
    }
}
