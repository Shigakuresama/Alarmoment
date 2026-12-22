package app.bridgealarm

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SharedScheduleTest {
    private val fixture =
        JSONObject(
            checkNotNull(javaClass.getResourceAsStream("/alert-order.json")).bufferedReader().use {
                it.readText()
            },
        )
    private val view = SharedView.parse(fixture.getJSONObject("response"))
    private val group = view.groups.single()

    @Test
    fun premiumIsOnlyOnWhenTheServiceSaysSo() {
        assertFalse(view.premium)
        val response = JSONObject(fixture.getJSONObject("response").toString()).put("premium", true)
        assertTrue(SharedView.parse(response).premium)
    }

    @Test
    fun oldSnapshotsRemainUnrestrictedAndANewRestrictionIsRead() {
        assertFalse(view.restricted)
        val response =
            JSONObject(fixture.getJSONObject("response").toString())
                .put("groups", org.json.JSONArray())
                .put("restricted", true)
        val restricted = SharedView.parse(response)
        assertTrue(restricted.restricted)
        assertTrue(restricted.groups.isEmpty())
        assertEquals(0, restricted.pending())
    }

    @Test
    fun bothPhonesShowTheEarliestAlertOnFirstSync() {
        for (test in fixture.items("firstSync") { it }) {
            val now = test.getLong("now")
            for (member in listOf(group.guest, group.owner)) {
                val ordered = group.upcoming(member, now)
                assertEquals(
                    test.getJSONArray("ids").run { List(length(), ::getString) },
                    ordered.map { it.event.id },
                )
                assertEquals(
                    test.getJSONArray("alerts").run { List(length(), ::getLong) },
                    ordered.map { it.fire },
                )
                assertTrue(ordered.all { it.fire > now })
            }
        }
    }

    @Test
    fun aDeliveredOrSnoozedReminderBelongsToJustOnePhone() {
        val e = group.events.single { it.lead == 60 }
        val stopped = PhoneReceipt(view.me, e.id, e.revision, e.requested, "stopped", view.now)
        val updated = group.copy(receipts = listOf(stopped))
        assertEquals(1, updated.upcoming(view.me, view.now).size)
        assertEquals(2, updated.upcoming(group.guest, view.now).size)
        val snooze = stopped.copy(state = "snoozed", at = e.at + 1)
        assertEquals(
            snooze.at,
            group.copy(receipts = listOf(snooze)).upcoming(view.me, e.at).single().fire,
        )
        val old = stopped.copy(state = "armed")
        assertEquals(1, group.copy(receipts = listOf(old)).upcoming(view.me, e.requested + 1).size)
        assertEquals(
            2,
            group
                .copy(receipts = listOf(old.copy(revision = 1)))
                .upcoming(view.me, e.requested + 1)
                .size,
        )
    }
}
