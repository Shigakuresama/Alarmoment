package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class SharedPlanTest {
    private val now = 1736000000000L
    private val item =
        SharedTime("alarm/once", 2, now + 10 * 60000, title = "Team", alarm = "alarm")
    private val group = AlarmGroup("g", "Walks", "alex", "sam", 2, 3, true, events = listOf(item))
    private val user = SharedView("id", "alex", listOf(group), now)

    private fun plan(g: AlarmGroup = group, rows: List<Alarm> = emptyList(), time: Long = now) =
        SharedPlan.forPhone(user.copy(groups = listOf(g)), rows, time, Task.PHRASE, "Wake up")

    private val armed = plan().write.single().copy(state = State.ARMED)

    @Test
    fun groupAlarmsFollowThisPhonesDefaultChallenge() {
        for (usual in listOf(Task.SIMPLE, Task.MATH)) {
            val row = SharedPlan.forPhone(user, emptyList(), now, usual, "x").write.single()
            assertEquals(usual, row.task)
        }
    }

    @Test
    fun joiningOnceSchedulesSubsequentAlarmsWithNoExtraConfirmation() {
        assertTrue(plan(group.copy(joined = false)).write.isEmpty())
        val next =
            group.copy(events = listOf(item, item.copy(id = "alarm2", at = item.at + 120000)))
        val update = plan(next, listOf(armed))
        assertEquals(1, update.write.size)
        assertEquals(2, update.slots.size)
        assertTrue(update.withdraw.isEmpty())
    }

    @Test
    fun onlyTheNextDateOfEachSharedSeriesIsSummarized() {
        val today = armed.copy(event = "walk/2026-12-15")
        val tomorrow =
            today.copy(id = "next", event = "walk/2026-12-16", fire = today.fire + 86400000L)
        val sameClock = tomorrow.copy(id = "call", event = "call/2026-12-16")
        val calendar = tomorrow.copy(id = "event", event = "calendar/all-day-hash")
        val otherGroup = tomorrow.copy(id = "second", source = "group:other")
        val all = listOf(today, tomorrow, sameClock, calendar, otherGroup)
        assertEquals(listOf(today, sameClock, calendar, otherGroup), all.nextPerSeries())
        assertEquals(5, all.size)
        assertEquals(2, listOf(today.copy(snoozes = 1), tomorrow).nextPerSeries().size)
    }

    @Test
    fun manualPermissionsMatchServer() {
        val own = SharedAlarm("id", "sam", "Wake", item.at, "UTC", 0, 0)
        assertTrue(group.can("sam", Rights.ADD))
        assertFalse(group.can("sam", Rights.DELETE, own))
        assertFalse(group.can("alex", Rights.EDIT, own))
        assertTrue(group.copy(grants = 8).can("sam", Rights.DELETE, own))
        assertFalse(group.copy(grants = 8).can("sam", Rights.ADD))
        assertFalse(group.can("outsider", Rights.ADD))
    }

    @Test
    fun aReceiptMustBeCurrentSameInstantAndActual() {
        val a = PhoneReceipt("alex", item.id, 2, item.at, "armed", now)
        val b = a.copy(name = "sam")
        fun both(r: PhoneReceipt) = group.copy(receipts = listOf(a, r)).allScheduled(item, now)
        assertTrue(both(b))
        assertFalse(both(b.copy(revision = 1)))
        assertFalse(both(b.copy(at = b.at + 1)))
        assertFalse(both(b.copy(state = "snoozed")))
        assertFalse(both(b.copy(seen = now - 1800001)))
        assertFalse(both(a))
    }

    @Test
    fun snoozeAndDoneSurviveRefreshAndRemoteChangesNeverSilenceARingingPhone() {
        val deferred = armed.copy(snoozes = 1, fire = item.at + 300000)
        assertTrue(plan(rows = listOf(deferred)).write.isEmpty())
        val changed = group.copy(events = listOf(item.copy(revision = 3, title = "Updated")))
        assertEquals(deferred.fire, plan(changed, listOf(deferred)).write.single().fire)
        val done = armed.copy(state = State.DONE)
        assertEquals(State.DONE, plan(changed, listOf(done)).write.single().state)
        val ringing = armed.copy(state = State.RINGING)
        assertTrue(plan(group.copy(events = emptyList()), listOf(ringing)).withdraw.isEmpty())
        assertEquals(listOf(armed), plan(group.copy(events = emptyList()), listOf(armed)).withdraw)
    }

    @Test
    fun anEditCannotUndoMyStopOrReplaceMySnooze() {
        val next = group.copy(events = listOf(item.copy(at = item.at + 120000, revision = 3)))
        for (row in
            listOf(
                armed.copy(state = State.DONE),
                armed.copy(snoozes = 1, fire = item.at + 300000),
            )) {
            val update = plan(next, listOf(row))
            val saved = update.write.single()
            assertEquals(row.fire, saved.fire)
            assertEquals(row.state, saved.state)
            assertEquals(
                if (row.state == State.DONE) "stopped" else "snoozed",
                update.receipts(listOf(saved), now).getJSONObject(0).getString("state"),
            )
        }
    }

    @Test
    fun myPriorStopSurvivesAnOlderPhoneSnapshotWithoutSilencingAnyoneElse() {
        val stopped = PhoneReceipt("alex", item.id, item.revision, item.at, "stopped", now)
        val done = group.copy(receipts = listOf(stopped))
        val restored = armed.copy(snoozes = 1, fire = now + 4000)
        assertEquals(State.DONE, plan(done, listOf(restored)).write.single().state)
        assertTrue(plan(done).write.isEmpty())
        val moved = done.copy(events = listOf(item.copy(revision = 3, at = item.at + 120000)))
        assertTrue(plan(moved).write.isEmpty())
        val existing = armed.copy(state = State.RINGING)
        assertTrue(plan(done, listOf(existing)).write.isEmpty())
        assertTrue(plan(done, listOf(existing)).withdraw.isEmpty())
        assertEquals(1, plan(group.copy(receipts = listOf(stopped.copy(name = "sam")))).write.size)
        assertEquals(1, plan(done.copy(events = listOf(item.copy(id = "next-day")))).write.size)
    }

    @Test
    fun aQueuedOrUnpermittedScheduleIsNeverGreen() {
        val update = plan(rows = listOf(armed))
        assertEquals(
            "permission",
            update.receipts(listOf(armed), now, false).getJSONObject(0).getString("state"),
        )
        assertEquals(
            "queued",
            update
                .receipts(listOf(armed.copy(state = State.QUEUED)), now)
                .getJSONObject(0)
                .getString("state"),
        )
    }

    @Test
    fun leavingOnThisPhoneFiltersStaleWorkAndRetainsOtherGroups() {
        val pending =
            user.copy(
                groups = listOf(group, group.copy(id = "other")),
                notices = listOf(Incoming(8, "add", "g", now)),
            )
        val without = pending.excluding(setOf("g"))
        assertEquals(listOf("other"), without.groups.map { it.id })
        assertTrue(without.notices.isEmpty())
        val plan = SharedPlan.forPhone(without, listOf(armed), now, Task.PHRASE, "Wake up")
        assertEquals(listOf(armed), plan.withdraw)
        assertEquals(listOf("other"), plan.slots.map { it.group })
    }

    @Test
    fun moveReplacesPendingTimeAndLeavesUnrelatedManualAlarmsAlone() {
        val manual = Alarm("personal", "My alarm", item.at, Task.PHRASE)
        val edit = group.copy(events = listOf(item.copy(at = item.at + 120000, revision = 3)))
        val result = plan(edit, listOf(manual, armed))
        assertTrue(result.withdraw.isEmpty())
        assertEquals(armed.id, result.write.single().id)
        assertEquals(item.at + 120000, result.write.single().fire)
        assertEquals(State.DETECTED, result.write.single().state)
        val expired = plan(time = item.at + 100).write.single()
        assertEquals(State.MISSED, expired.state)
    }

    @Test
    fun lateCalendarFallsBackToStartButNeverAfterStart() {
        val e = item.copy(lead = 10, at = now + 300000)
        val next = plan(group.copy(events = listOf(e))).write.single()
        assertEquals(e.at, next.fire)
        assertTrue(next.atStartInsteadOfLead)
        val r = plan(group.copy(events = listOf(e)), time = e.at + 1).write.single()
        assertEquals(State.MISSED, r.state)
        val a = PhoneReceipt("alex", e.id, 2, e.requested, "armed", now - 600000)
        val b = a.copy(name = "sam", at = e.at, seen = now)
        assertFalse(group.copy(receipts = listOf(a, b)).allScheduled(e, now))
    }

    @Test
    fun friendNeedsConsentAndOnlyTheRequesterRings() {
        val check = SharedCheck("one", "alex", "Ready", item.at, "accepted", 2)
        val friend = group.copy(events = emptyList(), checks = listOf(check))
        // A partner check always asks for a phrase, even when alarms here stop with a hold.
        assertEquals(
            Task.PHRASE,
            SharedPlan.forPhone(user.copy(groups = listOf(friend)), emptyList(), now, Task.SIMPLE, "x")
                .write
                .single()
                .task,
        )
        assertTrue(plan(friend).write.single().friend)
        assertTrue(
            plan(friend.copy(checks = listOf(check.copy(state = "pending")))).write.isEmpty(),
        )
        assertTrue(plan(friend.copy(checks = listOf(check.copy(by = "sam")))).write.isEmpty())
    }

    @Test
    fun matchedPersonalSourceAndIdentityOwnExactlyOneAlarm() {
        val personal =
            Alarm(
                "local",
                "Private",
                item.at,
                Task.CODE,
                source = "source",
                event = "one",
                state = State.ARMED,
            )
        val feed = SharedFeed("cal", "alex", sharedSource("g", personal.source), "rule", 0, 1, now)
        val event =
            item.copy(id = "cal/" + sharedEvent("g", personal.eventKey()), feed = "cal", title = "")
        val synced = group.copy(feeds = listOf(feed), events = listOf(event))
        val result = plan(synced, listOf(personal))
        assertTrue(result.write.isEmpty())
        assertEquals(personal.id, result.slots.single().rowId)
        assertEquals(
            "armed",
            result.receipts(listOf(personal), now).getJSONObject(0).getString("state"),
        )
        assertEquals(1, plan(synced, listOf(personal.copy(event = "different"))).write.size)
        assertEquals(1, plan(synced, listOf(personal.copy(source = "different"))).write.size)
    }
}
