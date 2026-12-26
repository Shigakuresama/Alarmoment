package app.bridgealarm

import android.app.job.JobInfo
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** A visit to the service can break off at any moment. Nothing gets lost, and nothing is undone. */
class BrokenVisitTest : StandInGroups() {
    private val swim = "Saturday club · Trail swim"

    /** The service lets nobody leave a protected check-in any more. */
    @Volatile private var locked = false

    /** The service has a swim in place of the run. */
    private fun swimInstead() {
        val group = groups.single().toString().replace("run", "swim")
        groups = listOf(JSONObject(group).put("rev", 3))
    }

    override fun answer(body: JSONObject): JSONObject {
        if (body.getString("action") == "leave" && locked) throw RemoteError("locked")
        return super.answer(body)
    }

    @Test
    fun aVisitThatFailedIsRepeatedOnceThereIsAConnection() {
        signInWithAnAlarm()
        assertNull("Nothing to repeat", jobs.getPendingJob(retryJob))
        offline = true
        val alarm = checkNotNull(groupAlarm())
        assertEquals("One try", 1, sentAfter { stop(alarm) }.size)
        assertTrue(service.state.value.offline)
        assertQuiet("No connection, so no point in asking again") {
            run(routineJob)
            Thread.sleep(2000)
        }
        val waiting = checkNotNull(jobs.getPendingJob(retryJob))
        @Suppress("DEPRECATION")
        assertEquals(JobInfo.NETWORK_TYPE_ANY, waiting.networkType)

        // Still no connection. Android has to come back once more, but later.
        val before = sent.size
        run(retryJob)
        waitFor { sent.size == before + 1 }
        settle()
        assertNotNull(jobs.getPendingJob(retryJob))

        offline = false
        run(retryJob)
        waitFor { sent.reports() == listOf("armed", "stopped") }
        settle()
        assertFalse(service.state.value.offline)
        waitFor { jobs.getPendingJob(retryJob) == null }
        assertQuiet("All told") {}
    }

    @Test
    fun aRetryThatAndroidCutsShortIsRepeatedToo() {
        signInWithAnAlarm()
        offline = true
        stop(checkNotNull(groupAlarm()))
        settle()
        offline = false
        hold = CountDownLatch(1)
        val before = sent.size
        run(retryJob)
        waitFor { sent.size == before + 1 }
        shell("cmd jobscheduler timeout ${ui.activity.packageName} $retryJob")
        Thread.sleep(2000)
        assertNotNull("The service still knows nothing", jobs.getPendingJob(retryJob))
        // This time the answer arrived after all.
        hold.countDown()
        waitFor { sent.reports() == listOf("armed", "stopped") }
        waitFor { jobs.getPendingJob(retryJob) == null }
    }

    @Test
    fun whatArrivedBeforeTheConnectionBrokeStays() {
        signInWithAnAlarm()
        swimInstead()
        notices = listOf(news("remove", 1))
        // The phone still hears of it, and can't confirm it any more.
        answers = 1
        sync()
        assertTrue(service.state.value.offline)
        assertEquals(swim, groupAlarm()?.title)
        assertNotNull("The run is gone already", notification(GroupNotices.LOST))
        manager.cancel(GroupNotices.LOST)
        assertQuiet("The next visit has its own job") {
            run(routineJob)
            Thread.sleep(2000)
        }
        assertEquals("The old alarm is back", swim, groupAlarm()?.title)
        val restarted = restarted()
        finish { restarted.tell(scheduleChanged = false, it) }
        assertEquals("After a restart", swim, groupAlarm()?.title)
        answers = Int.MAX_VALUE
        sync(restarted)
        assertEquals("armed", sent.reports().last())
        assertNull("Said once", notification(GroupNotices.LOST))
        assertNull("The service only says the same", notification(GroupNotices.GROUP))
        notices = listOf(news("remove", 2))
        sync(restarted)
        assertNotNull("This is something new", notification(GroupNotices.GROUP))
    }

    @Test
    fun aLookThatEndsHalfwayIsRepeated() {
        signInWithAnAlarm()
        // An invitation arrives with the routine look.
        val other =
            JSONObject(groups.single().toString())
                .put("id", "00000000-0000-4000-8000-000000000004")
                .put("joined", false)
                .put("alarms", JSONArray())
                .put("events", JSONArray())
        groups = groups + other
        notices = listOf(news("invitation", 1))
        service.clock = { System.currentTimeMillis() + 3 * hour + 60_000 }
        val first = CountDownLatch(1)
        val second = CountDownLatch(1)
        val before = sent.size
        hold = first
        service.tell(scheduleChanged = false)
        waitFor { sent.size == before + 1 }
        hold = second
        first.countDown()
        try {
            // Android ends the app while it confirms its own alarm.
            waitFor { sent.size == before + 2 }
            hold = CountDownLatch(0)
            val next = restarted()
            finish { next.tell(scheduleChanged = false, it) }
            assertNotNull("Nobody hears of it before tomorrow", notification(GroupNotices.GROUP))
        } finally {
            second.countDown()
        }
        settle()
    }

    @Test
    fun aSignInThatBreaksOffIsFinishedLater() {
        // The service signed this phone in, and then the phone can't confirm its alarm.
        answers = 1
        val start = System.currentTimeMillis()
        finish { done ->
            service.signIn(ORIGIN, "sam", "Synthetic example only", register = false) { done() }
        }
        assertEquals("Trail run", groupAlarm()?.title?.substringAfter(" · "))
        val state = service.state.value
        assertTrue(state.offline)
        assertEquals("The page would ask to sign in again", "sam", state.view?.me)
        assertTrue("Last check: ${state.lastUpdate}", state.lastUpdate >= start)
        answers = Int.MAX_VALUE
        assertNotNull(jobs.getPendingJob(retryJob))
        run(retryJob)
        waitFor { !service.state.value.offline }
        assertEquals("armed", sent.reports().last())
    }

    private fun checkIn() = engine.data.value.alarms.singleOrNull { it.friend && it.active }

    private fun protectedCheck(state: String) =
        check("sam", state, System.currentTimeMillis() + 2 * hour)
            .put("strict", true)
            .put("lockEditsBeforeMs", hour)

    /** Someone leaves without a connection, and the service hears of it when it is too late. */
    private fun leaveTooLate() {
        signInWithAnAlarm()
        checked(protectedCheck("accepted"))
        sync()
        waitFor { checkIn() != null }
        val group = checkNotNull(service.state.value.view).groups.single()
        val leave = group.action("leave", "scope" to "membership")
        offline = true
        finish { done -> service.confirm(ReviewChange("Leave", "", leave)) { done() } }
        assertNull("They may still leave", checkIn())
        // It hears of it with their next change. The phone also has something new to confirm, but
        // then the connection breaks again.
        offline = false
        locked = true
        swimInstead()
        answers = 2
        finish { done -> service.mutate(groupAction("invitations", "muted" to true)) { done() } }
        assertNotNull("The service refused", checkIn())
        assertEquals("Nothing is wrong with the change", "offline", service.state.value.issue)
    }

    @Test
    fun aProtectedCheckInStaysWhenTheConnectionBreaks() {
        leaveTooLate()
        run(routineJob)
        Thread.sleep(2000)
        settle()
        assertNotNull("It left all the same", checkIn())
        answers = Int.MAX_VALUE
        sync()
        assertFalse(service.state.value.offline)
        assertEquals("Nobody says why it is back", "locked", service.state.value.issue)
        // The friend takes the check-in back while the reason is on screen.
        checked(protectedCheck("cancelled"))
        sync()
        assertEquals("They can leave now", "", service.state.value.issue)
    }

    @Test
    fun whyACheckInIsBackWaitsForAReader() {
        leaveTooLate()
        answers = Int.MAX_VALUE
        // The phone finds out while nobody looks, and the connection breaks once more.
        sync()
        offline = true
        sync()
        assertEquals("offline", service.state.value.issue)
        offline = false
        sync()
        assertEquals("Nobody has read it", "locked", service.state.value.issue)
        // Android ends the app. The next one says it without asking the service.
        fun GroupService.opened() = apply { finish { tell(scheduleChanged = false, it) } }
        val restarted = restarted().opened()
        assertEquals("Nobody has read it", "locked", restarted.state.value.issue)
        restarted.dismiss()
        sync(restarted)
        assertEquals("Someone has read it", "", restarted.state.value.issue)
        assertEquals("Someone has read it", "", restarted().opened().state.value.issue)
    }

    @Test
    fun whoIsNoLongerKeptReadsNoReason() {
        leaveTooLate()
        // Before the phone comes back, the friend takes the check-in back.
        checked(protectedCheck("cancelled"))
        answers = Int.MAX_VALUE
        sync()
        assertNull(checkIn())
        assertEquals("They can leave", "", service.state.value.issue)
        // The next one has nothing to do with it.
        checked(protectedCheck("accepted"))
        sync()
        assertEquals("Nobody tried to leave", "", service.state.value.issue)
    }

    @Test
    fun aRingingCheckInDoesNotRepeatWhyNobodyCouldLeave() {
        signInWithAnAlarm()
        checked(check("sam", "accepted", System.currentTimeMillis() + 2 * hour))
        sync()
        waitFor { checkIn() != null }
        val alarm = checkNotNull(checkIn())
        ring(alarm)
        finish { engine.refresh(done = it) }
        fun say(issue: String) = service.state.update { it.copy(issue = issue) }
        say("unavailable")
        ui.runOnUiThread { ui.activity.startActivity(RingActivity.intent(ui.activity, false)) }
        ready("This item is no longer available. Check the latest group details.")
        say("locked")
        waitFor { ui.onAllNodesWithText("no longer available", true).fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("Friend code").assertExists()
        ui.onNodeWithText("This check-in is locked", substring = true).assertDoesNotExist()
        engine.complete(alarm.id)
        waitFor { engine.data.value.ringing.isEmpty() }
    }

    @Test
    fun aChangeWhoseAnswerGotLostIsLookedUpAgain() {
        signInWithAnAlarm()
        val group = checkNotNull(service.state.value.view).groups.single()
        offline = true
        // The service made this change. It only wakes the other phones.
        swimInstead()
        finish { done -> service.mutate(group.action("edit")) { done() } }
        assertQuiet("No connection, so no point in asking again") {
            run(routineJob)
            Thread.sleep(2000)
        }
        assertNotNull("Nobody would look it up", jobs.getPendingJob(retryJob))
        offline = false
        run(retryJob)
        waitFor { groupAlarm()?.title == swim }
    }

    @Test
    fun whatChangesNothingInAGroupIsNotLookedUp() {
        signInWithAnAlarm()
        val me = checkNotNull(service.state.value.view).uid
        offline = true
        finish { done -> service.backupRequest(me, payload("action" to "backupStatus")) { done() } }
        assertNull("A backup says itself that it failed", jobs.getPendingJob(retryJob))
        offline = false
        assertQuiet("Nothing is missing") {
            run(routineJob)
            Thread.sleep(2000)
        }
    }

    @Test
    fun aMissingVisitOutlivesAForcedStop() {
        signInWithAnAlarm()
        offline = true
        stop(checkNotNull(groupAlarm()))
        settle()
        // Android does this when someone stops the app in its settings.
        for (job in listOf(routineJob, retryJob)) jobs.cancel(job)
        val restarted = restarted()
        assertQuiet("Still no connection") {
            finish { restarted.tell(scheduleChanged = false, it) }
        }
        assertNotNull(jobs.getPendingJob(routineJob))
        assertNotNull("The others never hear that it stopped", jobs.getPendingJob(retryJob))
    }

    @Test
    fun aLookRightAfterAnotherOneIsPlannedToo() {
        signInWithAnAlarm()
        // Two answers are missing, for alarms half a minute apart.
        val lead = 10 * 60_000L
        val at = System.currentTimeMillis() + lead + 120_000
        val other = check("sam", "pending", at + 30_000)
        checked(
            check("sam", "pending", at),
            other.put("id", "00000000-0000-4000-8000-000000000010"),
        )
        sync()
        assertEquals(1, plannedLooks())
        offline = true
        val tries = sentAfter {
            // The first look comes, and Android has nothing more to wake this phone for.
            LookReceiver.disarm(ui.activity)
            service.clock = { at - lead }
            look()
        }
        assertEquals("No connection", 1, tries.size)
        assertEquals("Nobody would ask for the second answer", 1, plannedLooks())
    }
}
