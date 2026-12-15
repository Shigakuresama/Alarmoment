package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class CalendarProviderTest {
    private val sample = "studio@example.invalid"

    @Test
    fun googleSourceKeepsItsExistingIdentityInBothBuilds() {
        val key = digest("google\u0000alex@example.invalid\u0000work")
        for (preview in listOf(true, false)) assertEquals(
            key,
            calendarIdentity("com.google", "alex@example.invalid", "work", preview),
        )
    }

    @Test
    fun previewRequiresTheReservedLocalAccountAndCalendar() {
        val key = calendarIdentity("LOCAL", sample, sample, true)
        assertNotNull(key)
        assertNotEquals(calendarIdentity("com.google", sample, sample, true), key)
        assertNull(calendarIdentity("LOCAL", "someone", sample, true))
        assertNull(calendarIdentity("LOCAL", sample, "other", true))
        assertNull(calendarIdentity("other", sample, sample, true))
        assertNull(calendarIdentity("LOCAL", sample, sample, false))
    }

    @Test
    fun thePreviewNeverAsksGoogleToSyncInventedEvents() {
        val example = CalendarChoice("a", 4, "Studio", sample, true, true, deviceOnly = true)
        val selected = example.copy(id = "b", account = "second", deviceOnly = false)
        val choices =
            listOf(
                example,
                selected,
                selected.copy(id = "c"),
                selected.copy(id = "d", account = "third", sync = false),
            )
        assertEquals(
            listOf("second"),
            calendarAccountsToRefresh(choices, setOf("a", "b", "c", "d")),
        )
        assertTrue(calendarAccountsToRefresh(choices, setOf("a")).isEmpty())
    }
}
