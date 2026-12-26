package app.bridgealarm

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Every phone that asks the service something keeps its database awake. So these tests count. */
class QuietPhoneTest : StandInGroups() {
    private val hour = 3_600_000L

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation()
                    .uiAutomation
                    .executeShellCommand(command),
            )
            .bufferedReader()
            .use { it.readText() }

    private fun finish(start: (done: () -> Unit) -> Unit) {
        val done = CountDownLatch(1)
        start { done.countDown() }
        check(done.await(30, TimeUnit.SECONDS))
    }

    /** The alarm worker can give work to the one for the service, and the other way round. */
    private fun settle() =
        repeat(2) {
            finish { engine.refresh(done = it) }
            finish { service.tell(scheduleChanged = false, it) }
        }

    /** What this phone sent because of [event]. */
    private fun sentAfter(event: () -> Unit): List<JSONObject> {
        settle()
        val before = sent.size
        event()
        settle()
        return sent.drop(before)
    }

    private fun assertQuiet(because: String, event: () -> Unit) =
        assertEquals(because, emptyList<String>(), sentAfter(event).map { it.toString() })

    /** What the service heard about the group alarm. A visit first asks, then reports. */
    private fun List<JSONObject>.reports() =
        filter { it.has("receipts") }
            .flatMap { body -> body.items("receipts") { it.getString("state") } }

    private fun signInWithAnAlarm() {
        signIn()
        waitFor { groupAlarm()?.state == State.ARMED }
        settle()
        assertEquals(listOf("armed"), sent.reports())
    }

    /** Rings as on the alarm screen, without four hours of waiting. */
    private fun ring(alarm: Alarm) {
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        db.records().put(alarm.copy(state = State.RINGING))
        db.close()
    }

    private fun stop(alarm: Alarm) {
        ring(alarm)
        engine.complete(alarm.id)
        waitFor { engine.data.value.alarms.find { it.id == alarm.id }?.state == State.DONE }
    }

    private fun walk() =
        Alarm(
            "test-quiet-walk",
            "Morning walk",
            System.currentTimeMillis(),
            Task.MATH,
            phrase = "Ready for my walk",
        )

    private val jobs
        get() = ui.activity.getSystemService(JobScheduler::class.java)

    private fun run(job: Int) = shell("cmd jobscheduler run -f ${ui.activity.packageName} $job")

    private val routineJob = 190
    private val retryJob = 191

    @Test
    fun aPhoneWithoutNewsAsksNothing() {
        signInWithAnAlarm()
        assertQuiet("Its own alarm") { stop(walk()) }
        assertQuiet("The routine look at itself") {
            run(routineJob)
            Thread.sleep(2000)
        }
        // Android often ends an app that nobody is looking at.
        val restarted = GroupService(ui.activity.applicationContext)
        restarted.connection = standIn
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

    /** The service keeps the times of a shared calendar and gives them to the group. */
    override fun answer(body: JSONObject): JSONObject {
        val action = body.getString("action")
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

    @Test
    fun newsWaitsForAnAlarmToStop() {
        signInWithAnAlarm()
        ring(walk())
        finish { engine.refresh(done = it) }
        waitFor { engine.data.value.ringing.isNotEmpty() }
        notices =
            listOf(
                payload(
                    "seq" to 1L,
                    "kind" to "join",
                    "gid" to "00000000-0000-4000-8000-000000000003",
                    "at" to System.currentTimeMillis(),
                ),
            )
        sync()
        assertNull("Nothing covers an alarm", notification(GroupNotices.GROUP))
        val asked = sentAfter { engine.complete(walk().id) }
        assertTrue("Nobody came back for the news", asked.isNotEmpty())
        assertNotNull(notification(GroupNotices.GROUP))
        assertQuiet("Read") {}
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

    private fun look() {
        ui.activity.sendBroadcast(Intent(ui.activity, LookReceiver::class.java))
        Thread.sleep(1500)
    }
}
