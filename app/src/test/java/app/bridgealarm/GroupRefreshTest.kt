package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class GroupRefreshTest {
    @Test
    fun aQuietScreenSlowsDownButANewRevisionOrLiveCodeResumesFastChecks() {
        assertEquals(4500L, refreshDelay(true, 0, false, false))
        assertEquals(20000L, refreshDelay(true, 13, false, false))
        assertEquals(60000L, refreshDelay(true, 25, false, false))
        assertEquals(60000L, refreshDelay(false, 0, false, false))
        assertEquals(4500L, refreshDelay(false, 85, false, true))
        assertEquals(60000L, refreshDelay(true, 50, true, true))
    }

    @Test
    fun pendingCompletedAndExpiredRequestsNeverKeepTheFastInterval() {
        val at = 2000000L
        val check = SharedCheck("trial", "alex", "Morning", at, "accepted", 1)
        fun view(c: SharedCheck) =
            SharedView(
                "id",
                "alex",
                listOf(
                    AlarmGroup("g", "Study", "alex", "sam", 1, 0, true, checks = listOf(c)),
                ),
                at,
            )
        assertFalse(view(check).awaitingCode(at - 60001))
        assertTrue(view(check).awaitingCode(at - 60000))
        assertTrue(view(check).awaitingCode(at))
        assertFalse(view(check.copy(sent = true)).awaitingCode(at))
        assertFalse(view(check.copy(state = "pending")).awaitingCode(at))
        assertFalse(view(check).awaitingCode(at + 1800001))
    }
}
