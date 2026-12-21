package app.bridgealarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceOwnerLockTest {
    @Test
    fun setupAndReliabilityCommandsTargetGivenPackage() {
        val pkg = "com.alarmoment.myapp.preview"
        assertEquals(
            "adb shell dpm set-device-owner $pkg/app.bridgealarm.AccountabilityAdminReceiver",
            DeviceOwnerLock.setupCommand(pkg),
        )
        val commands = DeviceOwnerLock.reliabilityCommands("com.alarmoment.myapp")
        assertEquals(5, commands.size)
        assertTrue(commands.all { it.startsWith("adb shell ") && "com.alarmoment.myapp" in it })
        assertTrue(commands.any { "deviceidle whitelist" in it })
        assertTrue(commands.any { "SYSTEM_ALERT_WINDOW allow" in it })
        assertTrue(commands.any { "USE_FULL_SCREEN_INTENT allow" in it })
        assertTrue(commands.any { "SCHEDULE_EXACT_ALARM allow" in it })
        assertTrue(commands.any { "RUN_ANY_IN_BACKGROUND allow" in it })
    }
}
