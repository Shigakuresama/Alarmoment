package app.bridgealarm

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Recorded response shapes checked against an isolated PostgreSQL HTTP handler on every server test
 * run.
 */
class TeamGroupTest {
    private val examples =
        JSONObject(
            checkNotNull(javaClass.getResourceAsStream("/team.json")).bufferedReader().use {
                it.readText()
            },
        )

    private fun view(stage: String) = SharedView.parse(examples.getJSONObject(stage))

    private fun group(stage: String) = view(stage).groups.single()

    private fun plan(stage: String, saved: List<Alarm> = emptyList()) =
        view(stage).let {
            SharedPlan.forPhone(it, saved, it.now, Task.MATH, "Practice")
        }

    @Test
    fun membershipChangesNeverDuplicateOrMoveTheOrganizersClock() {
        val first = plan("partial").write.single()
        val scheduled = listOf(first.copy(state = State.ARMED))
        for (stage in listOf("full", "remaining")) {
            val next = plan(stage, scheduled)
            assertEquals(first.id, next.slots.single().rowId)
            assertTrue(next.write.isEmpty())
            assertTrue(next.withdraw.isEmpty())
            assertEquals(1, next.receipts(scheduled, view(stage).now).length())
        }
        assertTrue(plan("invited").write.isEmpty())
        assertEquals(1, view("invited").pending())
        assertEquals(first.fire, plan("guest").write.single().fire)
        assertNotEquals(first.id, plan("guest").write.single().id)
    }

    @Test
    fun enrollmentAndDeviceReadinessAreSeparate() {
        val full = group("full")
        val now = view("full").now
        val e = full.events.single()
        assertEquals(setOf("robin", "river", "alex"), full.activePhones.toSet())
        assertEquals(3, full.zones.size)
        assertEquals(2, group("partial").activePhones.size)
        assertTrue(full.allScheduled(e, now))
        for (missing in full.activePhones) {
            assertFalse(
                full
                    .copy(receipts = full.receipts.filter { it.name != missing })
                    .allScheduled(e, now),
            )
            for (state in listOf("queued", "permission", "stopped", "ringing", "snoozed")) {
                val reports =
                    full.receipts.map { if (it.name == missing) it.copy(state = state) else it }
                assertFalse(full.copy(receipts = reports).allScheduled(e, now))
            }
        }
        assertFalse(full.allScheduled(e, now + 31 * 60000))
        val guest = group("guest")
        assertTrue(guest.members.isEmpty())
        assertEquals(setOf("alex", "river"), guest.zones.keys)
        assertEquals(listOf("alex", "river"), guest.activePhones)
        assertFalse(guest.can("river", Rights.ADD))
        assertFalse(full.can("alex", Rights.CONNECT))
        assertTrue(full.can("alex", Rights.EDIT, full.alarms.single()))
    }

    @Test
    fun reviewsFreezeTheAudienceAndItsSchedule() {
        val g = group("partial")
        val change =
            ReviewChange("Review", "one more", g.action("removeMember", "member" to "river"))
        assertTrue(change.body.getBoolean("team"))
        assertFalse(change.isStale(view("partial")))
        assertTrue(change.isStale(view("full")))
        val invitation =
            inviteReview("alex", "Trail", listOf("robin", "river"), Rights.DEFAULT, null)
        assertEquals("inviteMany", invitation.body.getString("action"))
        assertEquals(2, invitation.body.getJSONArray("guests").length())
        assertFalse(invitation.body.has("grants"))
        assertEquals(
            "invite",
            inviteReview("alex", "Trail", listOf("robin"), 3, null).body.getString("action"),
        )
        assertTrue(g.canExpand)
        assertFalse(g.copy(alarms = g.alarms.map { it.copy(by = "robin") }).canExpand)
    }
}
