package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class BackgroundAccessTest {
    private val optimized = BackgroundAccess(saver = false, restricted = false, exempt = false)
    private val flags = listOf(false, true)

    @Test
    fun standardPowerDoesNotCreateAnUrgentWarning() {
        assertEquals(PowerState.OPTIMIZED, optimized.state)
        assertFalse(optimized.warnOnHome(true))
        assertFalse(optimized.warnOnHome(false))
    }

    @Test
    fun saverOnlyWarnsForCalendarsIfAndroidCanOptimizeTheApp() {
        val saver = optimized.copy(saver = true)
        assertEquals(PowerState.SAVER, saver.state)
        assertTrue(saver.warnOnHome(true))
        assertFalse(saver.warnOnHome(false))
        val exempt = saver.copy(exempt = true)
        assertEquals(PowerState.UNRESTRICTED, exempt.state)
        assertFalse(exempt.warnOnHome(true))
        assertFalse(exempt.warnOnHome(false))
    }

    @Test
    fun explicitBackgroundRestrictionsTakePriorityForManualAndConnectedAlarms() {
        for (saver in flags) for (exempt in flags) {
            val background = BackgroundAccess(saver, true, exempt)
            assertEquals(PowerState.RESTRICTED, background.state)
            assertTrue(background.warnOnHome(false))
            assertTrue(background.warnOnHome(true))
        }
    }

    @Test
    fun clearingSaverRevertsWarningWithoutNeedingCalendarInput() {
        val saver = optimized.copy(saver = true)
        assertEquals(optimized, saver.copy(saver = false))
        assertFalse(saver.copy(saver = false).warnOnHome(true))
        assertEquals(PowerState.UNRESTRICTED, optimized.copy(exempt = true).state)
    }

    @Test
    fun diagnosticsDistinguishAllThreeSettingsWithoutIdentifiers() {
        val messages = mutableSetOf<String>()
        for (saver in flags) for (restricted in flags) for (exempt in flags) {
            val message = BackgroundAccess(saver, restricted, exempt).summary()
            assertEquals(3, message.lines().size)
            assertFalse(message.any { it.isDigit() || it == '@' })
            assertTrue(messages.add(message))
        }
        assertEquals(8, messages.size)
    }
}
