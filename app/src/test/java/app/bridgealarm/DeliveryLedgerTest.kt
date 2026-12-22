package app.bridgealarm

import java.util.Locale
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class DeliveryLedgerTest {
    private val previous = Locale.getDefault()

    @Before fun english() = Locale.setDefault(Locale.US)

    @After fun restore() = Locale.setDefault(previous)

    private val now = 1_800_000_000_000L
    private val fire = now + 3_600_000L
    private val late = fire + MISSED_AFTER_MS + 60_000L
    private val armed = DeliveryClock(now, 500_000L, 7)
    private val row = Alarm("walk", "Bring the water", fire, Task.MATH, state = State.ARMED)
    private val waiting = LedgerState().confirm("walk", fire, armed)

    /** Time passed normally, with or without a restart in between. */
    private fun at(wall: Long, boot: Int = 7) =
        DeliveryClock(wall, if (boot == 7) 500_000L + wall - now else 20_000L, boot)

    @Test
    fun hourlyQuietTicksDoNotGenerateIncidents() {
        val time = java.time.Instant.ofEpochMilli(fire).atZone(java.time.ZoneId.systemDefault())
        val minute = time.hour * 60 + time.minute
        val quiet = LocalMinuteWindow(minute, (minute + 120) % 1440)
        fun incidents(alarm: Alarm) = waiting.captureOverdue(listOf(alarm), at(late), quiet = quiet).incidents
        assertTrue(incidents(row.copy(hours = 1)).isEmpty())
        assertEquals(1, incidents(row).size)
        assertEquals(1, incidents(row.copy(hours = 1, bypassQuiet = true)).size)
    }

    @Test
    fun anOverdueAlarmIsReportedAfterARestart() {
        val after = waiting.captureOverdue(listOf(row), at(late, boot = 8))
        assertTrue(after.active.isEmpty())
        val found = after.incidents.single()
        assertEquals(DeliveryProblem.NOT_CONFIRMED, found.problem)
        assertEquals("walk" to fire, found.alarmId to found.fire)
        // Reading it again never reports it twice.
        assertEquals(after, after.captureOverdue(listOf(row), at(late + 1000, boot = 8)))
    }

    @Test
    fun aRecentRingIsNotOverdueYet() {
        assertEquals(waiting, waiting.captureOverdue(listOf(row), at(fire + 60_000L)))
    }

    @Test
    fun skippedStoppedMovedAndRemovedAlarmsAreNotProblems() {
        for (rows in
            listOf(
                emptyList(),
                listOf(row.copy(state = State.SKIP)),
                listOf(row.copy(state = State.PAUSED)),
                listOf(row.copy(state = State.DONE)),
                listOf(row.copy(state = State.QUEUED)),
                listOf(row.copy(state = State.ERROR)),
                listOf(row.copy(fire = fire + 86_400_000L)),
            )) assertTrue(waiting.captureOverdue(rows, at(late, boot = 8)).incidents.isEmpty())
        val withdrawn = waiting.withdraw("walk")
        assertTrue(withdrawn.captureOverdue(listOf(row), at(late, boot = 8)).incidents.isEmpty())
    }

    @Test
    fun movingTheClockIsNotAMissedAlarm() {
        // Two hours ahead on the wall, one minute in real time.
        val jumped = DeliveryClock(late, armed.elapsed + 60_000L, 7)
        assertTrue(waiting.captureOverdue(listOf(row), jumped).incidents.isEmpty())
        // A small NTP correction also broadcasts TIME_SET and must not hide a genuinely missed alarm.
        val tinyCorrection = DeliveryClock(late, armed.elapsed + (late - now) - 1_000L, 7)
        assertEquals(
            1,
            waiting.captureOverdue(listOf(row), tinyCorrection, clockMoved = true).incidents.size,
        )
        assertEquals(1, waiting.captureOverdue(listOf(row), at(late)).incidents.size)
    }

    @Test
    fun aCleanRingLeavesNothingBehind() {
        val done = waiting.fired("walk", fire, fire).resolve("walk", fire + 5000)
        assertTrue(done.active.isEmpty())
        assertTrue(done.incidents.isEmpty())
    }

    @Test
    fun failedAudioAndABlockedScreenAreKeptWithTheirOccurrence() {
        val rung =
            waiting.fired("walk", fire, fire).note("walk", fire) {
                it.copy(audioFailed = true, displayOutcome = AlarmDisplay.Outcome.BLOCKED.name)
            }
        val found = rung.resolve("walk", fire + 5000).incidents.single()
        assertEquals(DeliveryProblem.AUDIO, found.problem)
        val facts = found.facts("7:00 AM")
        assertEquals(
            listOf(
                "Alarm audio couldn’t start for your 7:00 AM alarm",
                "Your 7:00 AM alarm didn’t open full screen",
            ),
            facts,
        )
        // A backup alert is only claimed when one was posted.
        assertTrue(
            found.copy(backupAlertPosted = true).facts("7:00 AM").contains("A backup alert was posted."),
        )
        // Nothing can be added to an occurrence that is not ringing.
        assertEquals(waiting, waiting.note("walk", fire) { it.copy(audioFailed = true) })
    }

    @Test
    fun incidentsAreDismissedLimitedAndExpire() {
        var state = LedgerState()
        repeat(25) { i ->
            val at = fire + i * 60_000L
            state = state.fired("a$i", at, at).note("a$i", at) { it.copy(audioFailed = true) }
            state = state.resolve("a$i", at)
        }
        assertEquals(LedgerState.MAX_INCIDENTS, state.incidents.size)
        assertEquals("a24", state.incidents.first().alarmId)
        assertTrue(state.dismissAll().incidents.all { it.dismissed })
        val week = fire + LedgerState.INCIDENT_TTL_MS + 86_400_000L
        assertTrue(state.expire(week).incidents.isEmpty())
    }

    @Test
    fun theActiveListIsBounded() {
        var state = LedgerState()
        repeat(MAX_PHONE_ALARMS + 10) { state = state.confirm("a$it", fire + it, armed) }
        assertEquals(MAX_PHONE_ALARMS, state.active.size)
    }

    @Test
    fun theFileHoldsOnlyOpaqueFields() {
        val state =
            waiting
                .fired("walk", fire, fire)
                .note("walk", fire) { it.copy(audioFailed = true, backupAlertPosted = true) }
                .resolve("walk", fire)
                .confirm("walk", fire + 86_400_000L, armed)
        val text = DeliveryCodec.encode(state)
        assertEquals(state, DeliveryCodec.decode(text))
        assertFalse(text.contains(row.title))
        val keys = org.json.JSONObject(text).getJSONArray("incidents").getJSONObject(0).keys().asSequence().toSet()
        assertEquals(
            setOf(
                "alarmId",
                "fire",
                "armedAt",
                "armedElapsed",
                "bootCount",
                "firedAt",
                "audioFailed",
                "backupAlertPosted",
                "displayOutcome",
                "dismissed",
            ),
            keys,
        )
    }

    @Test
    fun testsAndWakeUpChecksAreNotTracked() {
        assertTrue(row.tracked)
        assertFalse(row.copy(id = TEST_ALARM_ID).tracked)
        assertFalse(row.copy(id = awakeIdFor("walk")).tracked)
    }

    @Test
    fun dispositionFollowsTheAlarmNow() {
        val stamp = { _: Long -> "Fri 7:00 AM" }
        assertEquals("Next ring: Fri 7:00 AM", deliveryDisposition(row, stamp))
        assertEquals("Now in Recent", deliveryDisposition(row.copy(state = State.MISSED), stamp))
        assertEquals("Paused", deliveryDisposition(row.copy(state = State.PAUSED), stamp))
        assertEquals("No longer on this phone", deliveryDisposition(null, stamp))
        assertEquals(
            "We couldn’t confirm that your 7:00 AM alarm started",
            waiting.active.single().facts("7:00 AM").single(),
        )
    }
}
