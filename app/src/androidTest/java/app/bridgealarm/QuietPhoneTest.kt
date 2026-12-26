package app.bridgealarm

import android.app.job.JobInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Every phone that asks the service something keeps its database awake. So these tests count. */
class QuietPhoneTest : StandInGroups() {
    private val hour = 3_600_000L

    private fun stop(alarm: Alarm) {
        ring(alarm)
        engine.complete(alarm.id)
        waitFor { engine.data.value.alarms.find { it.id == alarm.id }?.state == State.DONE }
    }

    @Test
    fun aPhoneWithoutNewsAsksNothing() {
        signInWithAnAlarm()
        assertQuiet("Its own alarm") { stop(walk()) }
        assertQuiet("The routine look at itself") {
            run(routineJob)
            Thread.sleep(2000)
        }
        val restarted = restarted()
        assertQuiet("A restart") { finish { restarted.tell(scheduleChanged = true, it) } }
        assertFalse(restarted.state.value.offline)
    }

    @Test
    fun aStoppedGroupAlarmIsToldOnce() {
        signInWithAnAlarm()
        val told = sentAfter { stop(checkNotNull(groupAlarm())) }
        assertEquals(listOf("stopped"), told.reports())
        assertQuiet("Already told") { finish { service.tell(done = it) } }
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
    fun aSlowServiceDoesNotKeepAndroidWaiting() {
        signInWithAnAlarm()
        hold = CountDownLatch(1)
        service.clock = { System.currentTimeMillis() + 3 * hour + 60_000 }
        val before = sent.size
        val over = CountDownLatch(1)
        ui.activity.sendOrderedBroadcast(
            Intent(ui.activity, LookReceiver::class.java),
            null,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = over.countDown()
            },
            null,
            0,
            null,
            null,
        )
        waitFor { sent.size == before + 1 }
        // After a minute Android would end the app, even in the middle of an alarm.
        assertTrue(over.await(30, TimeUnit.SECONDS))
        hold.countDown()
        settle()
        assertFalse(service.state.value.offline)
    }

    private val swim = "Saturday club · Trail swim"

    /** The service has a swim in place of the run. */
    private fun swimInstead() {
        val group = groups.single().toString().replace("run", "swim")
        groups = listOf(JSONObject(group).put("rev", 3))
    }

    @Test
    fun whatArrivedBeforeTheConnectionBrokeStays() {
        signInWithAnAlarm()
        swimInstead()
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

    @Test
    fun aProtectedCheckInStaysWhenTheConnectionBreaks() {
        signInWithAnAlarm()
        fun checkIn() = engine.data.value.alarms.singleOrNull { it.friend && it.active }
        val at = System.currentTimeMillis() + 2 * hour
        checked(check("sam", "accepted", at).put("strict", true).put("lockEditsBeforeMs", hour))
        sync()
        waitFor { checkIn() != null }
        val group = checkNotNull(service.state.value.view).groups.single()
        val leave = group.action("leave", "scope" to "membership")
        offline = true
        finish { done -> service.confirm(ReviewChange("Leave", "", leave)) { done() } }
        assertNull("They may still leave", checkIn())
        // The service only hears of it when the alarm is protected already. It also has something
        // new to confirm, but then the connection breaks again.
        offline = false
        locked = true
        swimInstead()
        answers = 2
        sync()
        assertNotNull("The service refused", checkIn())
        run(routineJob)
        Thread.sleep(2000)
        settle()
        assertNotNull("It left all the same", checkIn())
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
    fun theDailyLookComesOnTimeAndOnlyOnce() {
        signInWithAnAlarm()
        assertEquals("Android wakes this phone for the next look", 1, plannedLooks())
        assertQuiet("Not yet") { look() }
        val looks = sentAfter {
            // The service of the tests never says when, so the next look is three hours away.
            service.clock = { System.currentTimeMillis() + 3 * hour + 60_000 }
            look()
        }
        assertEquals(1, looks.size)
        assertQuiet("Until the next one") { look() }
        assertEquals(1, plannedLooks())
        signOut()
        assertEquals("Nobody is signed in", 0, plannedLooks())
    }

    // Android also lists the alarms that it removed, further down.
    private fun plannedLooks() =
        shell("dumpsys alarm")
            .substringAfter("pending alarms")
            .substringBefore("Removal history")
            .lines()
            .count { "tag=" in it && "LookReceiver" in it }

    /** The service lets nobody leave a protected check-in any more. */
    @Volatile private var locked = false

    /** The service keeps the times of a shared calendar and gives them to the group. */
    override fun answer(body: JSONObject): JSONObject {
        val action = body.getString("action")
        if (action == "leave" && locked) throw RemoteError("locked")
        if (action == "connect" || action == "publish") {
            val group = JSONObject(groups.single().toString())
            val now = System.currentTimeMillis()
            val feed =
                if (action == "publish") group.getJSONArray("feeds").getJSONObject(0)
                else
                    payload(
                        "id" to body.getString("feed"),
                        "by" to "sam",
                        "source" to body.getString("source"),
                        "rule" to body.getString("rule"),
                        "lead" to body.getInt("lead"),
                        "generation" to 1L,
                    )
            val id = feed.put("checked", now).getString("id")
            val events = group.items("events") { it }.filter { it.optString("feed") != id }
            val times =
                body.items("entries") {
                    payload(
                        "id" to id + "/" + it.getString("key"),
                        "revision" to 1L,
                        "at" to it.getLong("at"),
                        "lead" to 0,
                        "feed" to id,
                    )
                }
            groups =
                listOf(
                    group
                        .put("rev", group.getLong("rev") + 1)
                        .put("feeds", JSONArray(listOf(feed)))
                        .put("events", JSONArray(events + times)),
                )
        }
        return super.answer(body)
    }

    @Test
    fun aSharedCalendarIsSentAgainOnlyWhenItsTimesChange() {
        val account = "rehearsals@example.invalid"
        val calendar = TestCalendar(ui.activity.contentResolver, "Rehearsals", account)
        var source: Source? = null
        try {
            val first = System.currentTimeMillis() / 60_000 * 60_000 + 5 * hour
            calendar.add("Band practice", first, first + hour)
            finish { engine.refresh(done = it) }
            waitFor { engine.data.value.choices.any { it.account == account } }
            val id = engine.data.value.choices.single { it.account == account }.id
            source = Source(id, Mode.TIMED, 0, Task.MATH)
            engine.connect(source)
            waitFor { engine.data.value.alarms.any { it.source == id && it.state == State.ARMED } }
            signInWithAnAlarm()

            val group = checkNotNull(service.state.value.view).groups.single()
            val data = engine.data.value
            val grant = CalendarGrant.create(group.id, source, data.alarms, sharedMinutes = 0)
            val entries = checkNotNull(grant.preview(data, System.currentTimeMillis()))
            assertEquals(listOf(first), entries.map { it.at })
            val body = grant.connect(group, entries, replace = false)
            finish { done -> service.confirm(ReviewChange("", "", body, grant = grant)) { done() } }
            assertEquals("connect", sent.first { it.has("entries") }.getString("action"))

            assertQuiet("The same times, read again") {
                finish { engine.refresh(askAdapter = true, done = it) }
            }
            val second = first + 24 * hour
            val told = sentAfter { calendar.add("Band practice", second, second + hour) }
            val published = told.single { it.has("entries") }
            assertEquals("publish", published.getString("action"))
            assertEquals(
                listOf(first, second),
                published.items("entries") { it.getLong("at") },
            )
            assertQuiet("Already shared") { finish { engine.refresh(done = it) } }
        } finally {
            source?.let { engine.disconnect(it) }
            calendar.remove()
            settle()
        }
    }

    /**
     * [change] is something that a person has to hear about, in the message [id]. Returns what the
     * phone asked the service for that once the alarm was over.
     */
    private fun waitsForAnAlarmToStop(id: Int, change: () -> Unit): List<JSONObject> {
        signInWithAnAlarm()
        ring(walk())
        finish { engine.refresh(done = it) }
        waitFor { engine.data.value.ringing.isNotEmpty() }
        change()
        sync()
        assertNull("Nothing covers an alarm", notification(id))
        val asked = sentAfter { engine.complete(walk().id) }
        assertNotNull(notification(id))
        assertQuiet("Read") {}
        return asked
    }

    @Test
    fun newsWaitsForAnAlarmToStop() {
        val asked = waitsForAnAlarmToStop(GroupNotices.GROUP) {
            notices =
                listOf(
                    payload(
                        "seq" to 1L,
                        "kind" to "join",
                        "gid" to "00000000-0000-4000-8000-000000000003",
                        "at" to System.currentTimeMillis(),
                    ),
                )
        }
        assertEquals("Only the service knows the news", 1, asked.size)
    }

    @Test
    fun aLossWaitsForAnAlarmToStop() {
        val asked = waitsForAnAlarmToStop(GroupNotices.LOST) {
            // The service says nothing about it, as after a long time without a connection.
            groups = emptyList()
        }
        assertEquals("The phone saw it for itself", emptyList<JSONObject>(), asked)
    }

    @Test
    fun onlyThePageForGroupsKeepsAsking() {
        signInWithAnAlarm()
        assertQuiet("Home stays open") { ui.mainClock.advanceTimeBy(130_000) }
        val asked = sentAfter {
            tab("Groups")
            ready("Saturday club")
            ui.mainClock.advanceTimeBy(5_000)
        }
        assertTrue("Groups shows what is new: ${asked.size}", asked.size >= 2)
        assertQuiet("Back on Home") {
            tab("Alarms")
            ui.mainClock.advanceTimeBy(130_000)
        }
    }

    private fun report(name: String, seen: Long, until: Long): JSONObject {
        val event = groups.single().getJSONArray("events").getJSONObject(0)
        return payload(
            "name" to name,
            "event" to event.getString("id"),
            "revision" to event.getLong("revision"),
            "at" to event.getLong("at"),
            "state" to "armed",
            "seen" to seen,
            "until" to until,
        )
    }

    private fun reported(vararg rows: JSONObject) {
        groups =
            listOf(
                JSONObject(groups.single().toString()).put("receipts", JSONArray(rows.toList())),
            )
    }

    @Test
    fun aQuietPhoneShowsWhenItLastConfirmed() {
        signInWithAnAlarm()
        val now = System.currentTimeMillis()
        val sam = report("sam", now, now + 10 * hour)
        reported(report("alex", now - 5 * hour - 60_000, now + 10 * hour), sam)
        tab("Groups")
        skipGuide()
        ready("Scheduled on both")
        reveal(
            hasText("@alex", substring = true) and
                hasText("Scheduled · confirmed 5\u00a0h\u00a0ago", substring = true),
        )
        reveal(hasText("This phone looks for changes every few hours", substring = true))
        shot("quiet-phone")
        // It missed the look that it promised, so nobody can tell any more. The page moves its own
        // clock once a minute.
        reported(report("alex", now - 5 * hour, now - 10 * 60_000), sam)
        sync()
        reveal(hasText("Waiting for update", substring = true))
        ui.onNodeWithText("Scheduled on both").assertDoesNotExist()
        shot("quiet-phone-missing")
        try {
            switchLocale("es")
            reported(report("alex", now - 40 * 60_000, now + 10 * hour), sam)
            sync()
            ready("Programada en ambos")
            reveal(hasText("Programada · confirmado hace 40\u00a0min", substring = true))
            reveal(hasText("Este teléfono busca cambios cada pocas horas", substring = true))
            shot("quiet-phone-es")
        } finally {
            switchLocale("")
        }
    }

    private fun check(by: String, state: String, at: Long) =
        payload(
            "id" to "00000000-0000-4000-8000-000000000009",
            "by" to by,
            "title" to "Early start",
            "at" to at,
            "state" to state,
            "revision" to 1L,
            "asked" to false,
            "sent" to false,
        )

    private fun checked(row: JSONObject) {
        groups =
            listOf(JSONObject(groups.single().toString()).put("checks", JSONArray(listOf(row))))
    }

    @Test
    fun anAnswerThatNeverArrivedIsAskedForBeforeTheAlarm() {
        signInWithAnAlarm()
        // Without the friend's yes on this phone, the check-in would not ring.
        val at = System.currentTimeMillis() + 2 * hour
        checked(check("sam", "pending", at))
        sync()
        assertTrue(engine.data.value.alarms.none { it.friend })
        checked(check("sam", "accepted", at))
        assertQuiet("Still time") {
            service.clock = { System.currentTimeMillis() + hour }
            look()
        }
        sentAfter {
            service.clock = { System.currentTimeMillis() + 2 * hour - 9 * 60_000 }
            look()
        }
        waitFor { engine.data.value.alarms.any { it.friend && it.state == State.ARMED } }
    }

    @Test
    fun anAnswerInTheLastMinutesStillArrives() {
        signInWithAnAlarm()
        // Asked for so late that the look ten minutes before the alarm is over.
        val minute = 60_000L
        val at = System.currentTimeMillis() + 9 * minute
        checked(check("sam", "pending", at))
        sync()
        fun lookAt(left: Int) = sentAfter {
            service.clock = { at - left * minute + 1000 }
            look()
        }
        offline = true
        assertEquals("One try", 1, lookAt(8).size)
        offline = false
        assertTrue("The next one does not wait for hours", lookAt(6).isNotEmpty())
        checked(check("sam", "accepted", at))
        lookAt(4)
        waitFor { engine.data.value.alarms.any { it.friend && it.state == State.ARMED } }
        assertEquals("Google hears from this phone once an hour", 1, google.kept)
    }

    @Test
    fun aHelperIsRemindedOfEveryCheckInWithoutAskingTheService() {
        signInWithAnAlarm()
        val at = System.currentTimeMillis() + 2 * hour
        val minute = 60_000L
        val row =
            check("alex", "accepted", at)
                .put("strict", true)
                .put("checkinIntervalMs", hour)
                .put("responseWindowMs", 10 * minute)
        checked(row)
        sync()
        fun reminders() =
            engine.prefs.getStringSet("helperTimes", emptySet()).orEmpty().filter { "checkin" in it }
        val planned = reminders()
        assertEquals(1, planned.size)
        val (deadline, next) = planned.single().split('-').takeLast(2).map { it.toLong() }
        assertEquals(at + hour, next)
        assertEquals(at + hour + 10 * minute, deadline)
        // Once the alarm rings, the service says the same. That must not remind twice.
        checked(
            row.put("nextCheckinAt", next).put("checkinDeadlineAt", deadline),
        )
        sync()
        assertEquals(planned, reminders())
    }
}
