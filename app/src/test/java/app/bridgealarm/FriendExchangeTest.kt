package app.bridgealarm

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** The service test also compares each example to an actual PostgreSQL-backed HTTP response. */
class FriendExchangeTest {
    private val examples =
        JSONObject(
            checkNotNull(javaClass.getResourceAsStream("/friend-check.json")).bufferedReader().use {
                it.readText()
            },
        )

    private fun view(stage: String) = SharedView.parse(examples.getJSONObject(stage))

    private fun plan(view: SharedView, saved: List<Alarm> = emptyList()) =
        SharedPlan.forPhone(view, saved, view.now, Task.MATH, "Practice")

    private fun SharedView.check() = groups.single().checks.single()

    @Test
    fun consentCreatesOneLocalAlarmAndTheHelperNeverRings() {
        val pending = view("pending")
        assertEquals(1, pending.pending())
        assertTrue(plan(pending).write.isEmpty())
        val confirmed = view("accepted")
        assertEquals(0, confirmed.pending())
        val alarm = plan(confirmed).write.single()
        assertTrue(alarm.friend)
        assertEquals(confirmed.check().id, alarm.event)
        assertEquals(confirmed.check().at, alarm.fire)
        assertEquals(State.DETECTED, alarm.state)
        val armed = alarm.copy(state = State.ARMED)
        assertTrue(plan(confirmed, listOf(armed)).write.isEmpty())
        assertTrue(plan(view("helper")).write.isEmpty())
        assertEquals(listOf(armed), plan(view("done"), listOf(armed)).withdraw)
        // A remote change never silences a running challenge.
        assertTrue(plan(view("done"), listOf(armed.copy(state = State.RINGING))).withdraw.isEmpty())
    }

    @Test
    fun theRequesterSeesTheSixDigitsOnlyAfterTheHelperSharesThem() {
        val waiting = view("waiting")
        val helper = view("helper")
        val received = view("received")
        val done = view("done")
        assertTrue(view("accepted").check().code.isEmpty())
        assertTrue(waiting.awaitingCode(waiting.now))
        assertTrue(waiting.check().asked)
        assertTrue(waiting.check().code.isEmpty())
        assertEquals("001234", helper.check().code)
        assertEquals(helper.check().code, received.check().code)
        assertTrue(received.check().sent)
        assertEquals(5, received.check().remaining)
        assertFalse(received.awaitingCode(received.now))
        assertEquals("confirmed", done.check().state)
        assertTrue(done.check().code.isEmpty())
        assertFalse(done.awaitingCode(done.now))
    }
}
