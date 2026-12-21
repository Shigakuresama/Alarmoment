package app.bridgealarm

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class DuplicateAlarmTest {
    // The copy suffix follows the app language; pin English so the titles below are stable.
    private val previous = Locale.getDefault()

    @Before fun english() = Locale.setDefault(Locale.US)

    @After fun restore() = Locale.setDefault(previous)

    private val zone = ZoneId.of("America/Los_Angeles")
    private val now = ZonedDateTime.parse("2026-12-16T21:30:00-08:00").toInstant().toEpochMilli()
    private val weekdays =
        Alarm(
            "walk",
            "Morning walk",
            now + 36_000_000L,
            Task.MEMORY,
            leadSeconds = 45,
            state = State.ARMED,
            daily = true,
            days = Pattern.WEEKDAYS.days,
            clock = "07:15",
            armed = now - 1000,
            phrase = "Bring the water",
            snoozes = 1,
            sound = "content://media/fictitious/chime",
            skippedDay = 20_000,
            phraseMode = ManualPhrase.SMART,
            categoryId = "health",
            completedAt = now - 5000,
        )

    @Test
    fun aCopyGetsANewIdAndKeepsEverySetting() {
        val copy = checkNotNull(weekdays.duplicate("copy-1", now, zone))
        assertEquals("copy-1", copy.id)
        assertEquals("Morning walk (copy)", copy.title)
        assertEquals(weekdays.task, copy.task)
        assertEquals(weekdays.clock, copy.clock)
        assertEquals(weekdays.days, copy.days)
        assertTrue(copy.daily)
        assertEquals(45, copy.leadSeconds)
        assertEquals(weekdays.sound, copy.sound)
        assertEquals(weekdays.phrase, copy.phrase)
        assertEquals(ManualPhrase.SMART, copy.phraseMode)
        assertEquals("health", copy.categoryId)
        assertTrue(copy.manual)
        // Saved like a new alarm: enabled and waiting for Android, without the original's history.
        assertEquals(State.DETECTED, copy.state)
        assertEquals(0L, copy.armed)
        assertEquals(0, copy.snoozes)
        assertEquals(0L, copy.skippedDay)
        assertEquals(0L, copy.completedAt)
        val next = manualTiming(null, "07:15", weekdays.days, now, zone, 0L, 45).at
        assertEquals(next, copy.fire)
        assertEquals(next + 45_000L, copy.start)
        assertTrue(copy.fire > now)
    }

    @Test
    fun aPausedAlarmIsCopiedEnabled() {
        val copy = weekdays.copy(state = State.PAUSED).duplicate("copy-2", now, zone)
        assertEquals(State.DETECTED, copy?.state)
    }

    @Test
    fun aFutureDateIsKeptAndAPastDateMovesToTheNextTime() {
        val friday = LocalDate.of(2026, 12, 18).toEpochDay()
        val once = weekdays.copy(daily = false, days = 0, scheduledDay = friday, leadSeconds = 0)
        val dated = checkNotNull(once.duplicate("copy-3", now, zone))
        assertEquals(friday, dated.scheduledDay)
        assertEquals(friday, dated.fire.localDay(zone))
        val past = once.copy(scheduledDay = LocalDate.of(2026, 12, 10).toEpochDay())
        val moved = checkNotNull(past.duplicate("copy-4", now, zone))
        assertEquals(0L, moved.scheduledDay)
        assertTrue(moved.fire > now)
    }

    @Test
    fun calendarGroupFriendAndTestAlarmsAreNeverCopied() {
        assertNull(weekdays.copy(source = "studio-calendar").duplicate("x", now, zone))
        assertNull(weekdays.copy(source = "group:team").duplicate("x", now, zone))
        assertNull(weekdays.copy(source = "check:friend").duplicate("x", now, zone))
        assertNull(weekdays.copy(id = TEST_ALARM_ID).duplicate("x", now, zone))
        assertNull(weekdays.duplicate(weekdays.id, now, zone))
        assertFalse(weekdays.copy(source = "studio-calendar").duplicable)
        assertTrue(weekdays.duplicable)
    }

    @Test
    fun aLongTitleKeepsTheSuffixWithinTheEditorLimit() {
        val long = weekdays.copy(title = "A".repeat(70))
        val copy = checkNotNull(long.duplicate("copy-5", now, zone))
        assertEquals(70, copy.title.length)
        assertTrue(copy.title.endsWith(" (copy)"))
        assertEquals("Alarmoment (copy)", weekdays.copy(title = " ").duplicate("c", now, zone)?.title)
    }

    @Test
    fun aDraftKeepsTheWakeUpCheckAndDropsAccountability() {
        val strict =
            weekdays.copy(awakeCheck = true, lockEditsMinutes = 30, strictAccountability = true)
        val draft = checkNotNull(strict.duplicateDraft("copy-6", now, zone))
        assertTrue(draft.awakeCheck)
        assertTrue(draft.accountabilityOff)
        assertFalse(draft.originalPaused)
        val row = draft.template()
        assertEquals("copy-6", row.id)
        assertEquals("Morning walk (copy)", row.title)
        assertTrue(row.awakeCheck)
        assertEquals(0, row.lockEditsMinutes)
        assertFalse(row.strictAccountability)
        assertEquals(weekdays.sound, row.sound)
        assertEquals(weekdays.phrase, row.phrase)
        assertEquals(Pattern.WEEKDAYS, row.pattern())
        assertFalse(checkNotNull(weekdays.duplicateDraft("c", now, zone)).accountabilityOff)
        assertNull(weekdays.copy(source = "studio-calendar").duplicateDraft("c", now, zone))
    }

    @Test
    fun aDraftSaysWhenTheOriginalIsPaused() {
        val paused = weekdays.copy(state = State.PAUSED).duplicateDraft("c", now, zone)
        assertEquals(true, paused?.originalPaused)
        val until = weekdays.copy(snoozes = 0, pausedUntil = now.localDay(zone) + 5)
        assertEquals(true, until.duplicateDraft("c", now, zone)?.originalPaused)
    }

    @Test
    fun aDraftSurvivesASavedInstance() {
        val draft = weekdays.duplicateDraft("copy-7", now, zone)
        val bytes = java.io.ByteArrayOutputStream()
        java.io.ObjectOutputStream(bytes).use { it.writeObject(draft) }
        val read = java.io.ObjectInputStream(bytes.toByteArray().inputStream()).use { it.readObject() }
        assertEquals(draft, read)
    }
}
