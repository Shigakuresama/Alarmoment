package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class GroupConnectionTest {
    @Test
    fun driftCannotBeReportedAsTwoMatchingAlarms() {
        val now = 1797315136095L
        assertTrue(clockAgrees(now, now + 4900L))
        assertFalse(clockAgrees(now, now - 121000L))
        assertFalse(clockAgrees(now, now + 121000L))
        assertFalse(clockAgrees(Long.MIN_VALUE, now))
    }

    @Test
    fun cleartextOnlyForTheDevelopmentLoopbackTunnel() {
        assertEquals(LOCAL_BRIDGE, endpoint(LOCAL_BRIDGE + "/", true))
        assertNull(endpoint(LOCAL_BRIDGE, false))
        assertEquals(
            "https://groups.example.invalid",
            endpoint("https://groups.example.invalid/", false),
        )
        for (url in
            listOf(
                "http://example.invalid",
                "http://127.0.0.1.example.invalid",
                "http://10.0.2.2",
                "file:///etc/passwd",
                "https://user:pass@example.invalid",
                "https://host/?secret",
                "https://host/#frag",
                "https://host:100000",
                "https://host/path",
                "https://host\\@confusing",
                "http://127.0.0.1@other",
            )) assertNull(url, endpoint(url, true))
    }
}
