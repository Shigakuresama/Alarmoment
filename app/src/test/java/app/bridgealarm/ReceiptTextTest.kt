package app.bridgealarm

import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ReceiptTextTest {
    private val previous = Locale.getDefault()

    @Before fun english() = Locale.setDefault(Locale.US)

    @After fun restore() = Locale.setDefault(previous)

    private val zone = ZoneId.of("America/Los_Angeles")
    private val at = ZonedDateTime.parse("2026-12-25T07:00:00-08:00").toInstant().toEpochMilli()
    private val alarm =
        Alarm("walk", "Bring the water", at, Task.MATH, state = State.ARMED, clock = "07:00")
    private val time = { it: Long ->
        java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalTime().toString()
    }

    @Test
    fun theDateIsExplicitAndTheTitleStaysPrivate() {
        val text = receiptText(listOf(alarm), time, zone)
        assertTrue(text.line, text.line.startsWith("Fri, Dec 25 · 07:00"))
        assertNull(text.event)
        val all = text.title + text.line
        for (hidden in listOf("Bring the water", "Today", "Tomorrow")) assertFalse(all.contains(hidden))
    }

    @Test
    fun anEarlyAlarmShowsItsRingFirstAndTheEventSeparately() {
        val early = alarm.copy(source = "studio", leadSeconds = 900, fire = at - 900_000L)
        val text = receiptText(listOf(early, alarm), time, zone)
        assertTrue(text.line, text.line.startsWith("Fri, Dec 25 · 06:45  ·  +1"))
        assertEquals("Event starts Fri, Dec 25 · 07:00", text.event)
    }

    @Test
    fun spanishUsesItsOwnDateOrder() {
        Locale.setDefault(Locale.forLanguageTag("es"))
        val line = receiptText(listOf(alarm), time, zone).line
        assertTrue(line, line.startsWith("vie"))
        assertTrue(line, line.contains("25 dic"))
    }
}
