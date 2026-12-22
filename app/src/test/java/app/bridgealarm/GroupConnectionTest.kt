package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class GroupConnectionTest {
    @Test
    fun onlyAiOutagesKeepTheirNameAmongServerErrors() {
        assertEquals("ai_off", (serviceFailure("{\"error\":\"ai_off\"}") as? RemoteError)?.kind)
        assertFalse(serviceFailure("{\"error\":\"unavailable\"}") is RemoteError)
        assertFalse(serviceFailure("<html>Bad gateway</html>") is RemoteError)
    }

    @Test
    fun healthRequiresTheCurrentProtocolAndTerms() {
        val status =
            payload("ok" to true, "protocol" to 1, "terms" to GROUP_TERMS, "google" to false)
        assertFalse(ServiceHealth.read(status).google)
        assertTrue(ServiceHealth.read(status.put("google", true)).google)
        assertThrows(RemoteError::class.java) {
            ServiceHealth.read(status.put("terms", "previous"))
        }
        assertThrows(RemoteError::class.java) {
            ServiceHealth.read(status.put("terms", GROUP_TERMS).put("protocol", 0))
        }
    }

    @Test
    fun driftCannotBeReportedAsTwoMatchingAlarms() {
        val now = 1797315136095L
        assertTrue(clockAgrees(now, now + 4900L))
        assertFalse(clockAgrees(now, now - 121000L))
        assertFalse(clockAgrees(now, now + 121000L))
        assertFalse(clockAgrees(Long.MIN_VALUE, now))
    }

    @Test
    fun onlyARegisteredHttpsOriginCanReceiveARequest() {
        assertFalse(pinned(""))
        assertFalse(pinned("https://different.example.invalid"))
        assertEquals("https://groups.example.invalid", endpoint("https://groups.example.invalid/"))
        for (url in
            listOf(
                "https://localhost",
                "https://127.0.0.1",
                "https://test.local",
                "http://127.0.0.1:8787",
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
            )) assertNull(url, endpoint(url))
    }
}
