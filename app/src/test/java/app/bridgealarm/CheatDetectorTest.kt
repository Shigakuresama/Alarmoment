package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class CheatDetectorTest {
    private val lock =
        LockSnapshot(
            active = true,
            alarmId = "walk",
            checkId = "check",
            groupId = "group",
            startedWallMs = 1_800_000_000_000L,
            startedElapsedMs = 50_000L,
            bootCountAtStart = 7,
            hadOverlay = true,
            hadNotifications = true,
            hadExact = true,
            lastBatteryPct = 64,
        )

    private fun after(ms: Long) =
        DeviceSnapshot(
            wallMs = lock.startedWallMs + ms,
            elapsedMs = lock.startedElapsedMs + ms,
            bootCount = 7,
            overlay = true,
            notifications = true,
            exact = true,
        )

    @Test
    fun nothingHappenedIsNotACheat() {
        assertNull(CheatDetector.evaluate(lock, after(10 * 60_000L)))
        assertNull(CheatDetector.evaluate(lock.copy(active = false), after(1).copy(bootCount = 9)))
    }

    @Test
    fun aRestartDuringTheLockIsACheatUnlessTheBatteryDied() {
        val restarted = after(5_000L).copy(bootCount = 8, elapsedMs = 2_000L)
        assertEquals("reboot", CheatDetector.evaluate(lock, restarted))
        assertNull(CheatDetector.evaluate(lock.copy(lastBatteryPct = -1), restarted))
        assertEquals("reboot", CheatDetector.evaluate(lock.copy(lastBatteryPct = 3), restarted))
        for (pct in 0..2) assertNull(CheatDetector.evaluate(lock.copy(lastBatteryPct = pct), restarted))
    }

    @Test
    fun aForceStopIsACheat() {
        assertEquals("force_stop", CheatDetector.evaluate(lock, after(30_000L).copy(userStopped = true)))
    }

    @Test
    fun movingTheClockMoreThanTwoMinutesIsACheat() {
        val forward = after(60_000L).let { it.copy(wallMs = it.wallMs + 3 * 3_600_000L) }
        assertEquals("clock_tamper", CheatDetector.evaluate(lock, forward))
        val back = after(60_000L).let { it.copy(wallMs = it.wallMs - 121_000L) }
        assertEquals("clock_tamper", CheatDetector.evaluate(lock, back))
        // Network time corrections of a few seconds are fine.
        val nudge = after(60_000L).let { it.copy(wallMs = it.wallMs + 119_000L) }
        assertNull(CheatDetector.evaluate(lock, nudge))
    }

    @Test
    fun turningOffAccessTheLockReliedOnIsACheat() {
        assertEquals("permission_revoked", CheatDetector.evaluate(lock, after(1).copy(overlay = false)))
        assertEquals("permission_revoked", CheatDetector.evaluate(lock, after(1).copy(notifications = false)))
        assertEquals("permission_revoked", CheatDetector.evaluate(lock, after(1).copy(exact = false)))
        // Access that was already off when the lock began can't be revoked.
        val without = lock.copy(hadOverlay = false, hadNotifications = false, hadExact = false)
        assertNull(
            CheatDetector.evaluate(
                without,
                after(1).copy(overlay = false, notifications = false, exact = false),
            ),
        )
    }

    @Test
    fun everyDetectedReasonIsOneTheServiceAccepts() {
        assertEquals(
            listOf("reboot", "force_stop", "clock_tamper", "permission_revoked", "emergency_exit", "uninstall_reinstall"),
            cheatReasons,
        )
        assertEquals(7L * 86_400_000L, CHEAT_BANNER_MS)
    }

    @Test
    fun flatBatteryExemptionPreservesRebootGraceUntilAcknowledged() {
        val diedLow = lock.copy(lastBatteryPct = 1, lastBatteryBoot = 7)
        val afterLowReboot = after(5_000L).copy(bootCount = 8, elapsedMs = 2_000L)
        assertNull(CheatDetector.evaluate(diedLow, afterLowReboot))
        // Once the exempt reboot is acknowledged on boot 8 with normal battery, a later reboot counts.
        val acknowledged = diedLow.copy(bootCountAtStart = 8, lastBatteryPct = 55, lastBatteryBoot = 8)
        val laterReboot = after(10_000L).copy(bootCount = 9, elapsedMs = 1_000L)
        assertEquals("reboot", CheatDetector.evaluate(acknowledged, laterReboot))
    }
}
