package app.bridgealarm

import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class ProtectionTest {
    private val source = Source("dedicated", Mode.TIMED, 0, Task.PHRASE)
    private val first = Occurrence("Yoga", 250000, "Yoga", 250000, series = "A")
    private val scheduled =
        Rules.merge(source, first, null, 1, "Hello")!!.copy(state = State.ARMED, armed = 10)

    @Test
    fun temporaryAbsence() {
        val gap = Rules.merge(source, first.copy(missing = true), scheduled, 100, "Hello")!!
        assertEquals(State.ARMED, gap.state)
        assertEquals(scheduled, Rules.merge(source, first, gap, 9000, "Hello"))
    }

    @Test
    fun persistentAuthoritativeDeletion() {
        val deleted = first.copy(missing = true)
        val gap = Rules.merge(source, deleted, scheduled, 100, "Hello")
        assertEquals(State.ARMED, Rules.merge(source, deleted, gap, 4000, "Hello")!!.state)
        assertEquals(State.CANCELLED, Rules.merge(source, deleted, gap, 6200, "Hello")!!.state)
    }

    @Test
    fun calendarsAndSlotsHaveSeparateIdentities() {
        val second = Rules.merge(source, first.copy(slot = 90), null, 50, "Hello")!!
        val another = Rules.merge(source.copy(id = "other"), first, null, 50, "Hello")!!
        assertNotEquals(scheduled.id, second.id)
        assertNotEquals(scheduled.id, another.id)
    }

    @Test
    fun editedOccurrenceKeepsIdentityAndLead() {
        val custom = scheduled.copy(leadSeconds = 2 * 60, custom = true)
        val moved = Rules.merge(source, first.copy(start = 600000), custom, 30, "Hello")!!
        assertEquals(custom.id, moved.id)
        assertEquals(480000L, moved.fire)
    }

    @Test
    fun selectingOnlySpecificEventsSkipsEverythingElse() {
        val filtered = Rules.merge(source.copy(mode = Mode.SELECT), first, scheduled, 30, "Hello")!!
        assertEquals(State.SKIP, filtered.state)
        assertEquals(State.DETECTED, Rules.merge(source, first, filtered, 40, "Hello")!!.state)
    }

    @Test
    fun challengeCannotBeSilencedByRemoteEdit() {
        val ringing = scheduled.copy(state = State.RINGING)
        assertEquals(
            ringing,
            Rules.merge(source, first.copy(excluded = true), ringing, 500, "Hello"),
        )
    }

    @Test
    fun delayedDeliveryNotSilentlyRescheduled() {
        assertEquals(State.MISSED, Rules.merge(source, first, null, 300000, "Hello")!!.state)
    }

    @Test
    fun solvedNeverReplays() {
        val done = scheduled.copy(state = State.DONE)
        assertEquals(State.DONE, Rules.merge(source, first, done, 500, "Hello")!!.state)
    }

    @Test
    fun pendingPurchaseGrantsNothing() {
        val state = Receipt.resolve(Access.FREE, true, false, true)
        assertEquals(Access.PENDING, state)
        assertFalse(Policy.allows(state, Feature.PROFILE))
    }

    @Test
    fun restorationFailureRevocation() {
        val pro = Receipt.resolve(Access.FREE, true, true, false)
        assertEquals(Access.VERIFIED, pro)
        assertEquals(pro, Receipt.resolve(pro, true, true, false))
        assertEquals(pro, Receipt.resolve(pro, false, false, false))
        val revoked = Receipt.resolve(pro, true, false, false)
        assertEquals(Access.FREE, revoked)
        assertFalse(Policy.allows(revoked, Feature.PROFILE))
        assertFalse(Policy.allows(revoked, Feature.SMART_PHRASES))
        val saved = scheduled.copy(task = Task.COMBO, custom = true)
        assertEquals(saved, Rules.merge(source, first, saved, 12, "Hello"))
        assertEquals(listOf(Task.CODE, Task.MATH), saved.task.stages())
    }

    @Test
    fun invalidSignaturesRejected() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val key = Base64.getEncoder().encodeToString(pair.public.encoded)
        val payload = "offline synthetic receipt"
        val signature =
            Signature.getInstance("SHA1withRSA").run {
                initSign(pair.private)
                update(payload.toByteArray())
                Base64.getEncoder().encodeToString(sign())
            }
        assertTrue(Receipt.authentic(key, payload, signature))
        assertFalse(Receipt.authentic(key, payload + "!", signature))
        assertFalse(Receipt.authentic("", payload, signature))
    }
}
