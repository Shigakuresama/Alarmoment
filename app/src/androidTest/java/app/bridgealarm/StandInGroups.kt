package app.bridgealarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Intent
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before

/** Google's side of the messages. It notes what the app asked for, and nothing leaves the phone. */
internal class StandInPush : PushChannel {
    override var available = true
    /** Without a connection, Google can't forget a phone. */
    @Volatile var online = true
    @Volatile var knowsPhone = false
    /** How often this phone registered again. */
    @Volatile var kept = 0
    val asked = CopyOnWriteArrayList<Pair<PushOffer, Boolean>>()

    override fun start(offer: PushOffer, fresh: Boolean) {
        asked.add(offer to fresh)
        knowsPhone = true
    }

    override fun keep() {
        kept++
    }

    override fun stop(done: (gone: Boolean) -> Unit) {
        if (online) knowsPhone = false
        done(!knowsPhone)
    }
}

/**
 * The account "sam" with one group, against a stand-in service, so nothing leaves the phone. The
 * server's own tests cover the real requests.
 */
open class StandInGroups : ToolFlow() {
    protected val hour = 3_600_000L

    protected val service
        get() = ui.activity.groups()

    /** Every request that a phone made, oldest first. */
    protected val sent = CopyOnWriteArrayList<JSONObject>()

    /** Why the service refuses every request, such as "session". Empty when it answers. */
    @Volatile protected var refusal = ""

    /** The phone has no connection. It still notes what it tried to send. */
    @Volatile protected var offline = false

    /** The connection breaks after this many more answers. */
    @Volatile protected var answers = Int.MAX_VALUE

    /** The service takes its time, until someone counts this down. */
    @Volatile protected var hold = CountDownLatch(0)

    /** How far the clock of the service is ahead of this phone. */
    @Volatile protected var ahead = 0L

    /** The groups that the service has for sam. */
    @Volatile protected var groups = listOf<JSONObject>()

    /** What the service would tell sam about. */
    @Volatile protected var notices = listOf<JSONObject>()

    internal lateinit var standIn: (String) -> GroupConnection
    private lateinit var real: (String) -> GroupConnection

    internal val google = StandInPush()
    private lateinit var realGoogle: PushChannel

    @Before
    fun standIn() {
        val access = service.access
        standIn = { server ->
            object : GroupConnection(server, access) {
                override val pinned = true

                override fun send(body: JSONObject, token: String?): JSONObject {
                    // A test can change this as soon as it sees the request.
                    val latch = hold
                    sent.add(body)
                    latch.await(60, TimeUnit.SECONDS)
                    if (offline || answers-- <= 0) throw IOException()
                    if (refusal.isNotEmpty()) throw RemoteError(refusal)
                    return answer(body)
                }
            }
        }
        real = service.connection
        service.connection = standIn
        realGoogle = service.push
        service.push = google
        groups = listOf(club())
        access.resetAfterUnlock()
        check(access.choose(true))
    }

    @After
    fun leaveNothing() {
        refusal = ""
        offline = false
        answers = Int.MAX_VALUE
        ahead = 0
        hold.countDown()
        google.online = true
        signOut()
        service.connection = real
        service.push = realGoogle
        service.clock = System::currentTimeMillis
        service.access.disable()
        manager.cancelAll()
    }

    protected open fun answer(body: JSONObject): JSONObject =
        payload(
                "protocol" to 1,
                "now" to System.currentTimeMillis() + ahead,
                "name" to "sam",
                "uid" to "00000000-0000-4000-8000-000000000002",
                "google" to false,
                "linked" to false,
                "groups" to JSONArray(groups),
                "notices" to JSONArray(notices),
            )
            .apply { if (body.getString("action") == "login") put("token", "synthetic") }

    /** One alarm, four hours from now. */
    private fun club(): JSONObject {
        val at = System.currentTimeMillis() + 4 * 60 * 60 * 1000L
        return JSONObject(
            """{"id":"$CLUB","name":"Saturday club","owner":"alex",
            "guest":"sam","rev":2,"grants":0,"joined":true,"feeds":[],"checks":[],"receipts":[],
            "alarms":[{"id":"run","by":"alex","title":"Trail run","at":$at,"zone":"UTC","days":0,"others":0}],
            "events":[{"id":"run/day1","revision":1,"at":$at,"lead":0,"title":"Trail run","alarm":"run"}]}""",
        )
    }

    /** A second group for sam, still without alarms. */
    protected fun otherGroup(joined: Boolean): JSONObject =
        club()
            .put("id", OTHER)
            .put("name", "Sunday club")
            .put("joined", joined)
            .put("alarms", JSONArray())
            .put("events", JSONArray())

    protected fun news(kind: String, seq: Int, group: String = CLUB) =
        payload(
            "seq" to seq,
            "kind" to kind,
            "gid" to group,
            "at" to System.currentTimeMillis(),
        )

    protected fun check(by: String, state: String, at: Long) =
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

    protected fun checked(vararg rows: JSONObject) {
        groups =
            listOf(JSONObject(groups.single().toString()).put("checks", JSONArray(rows.toList())))
    }

    protected fun groupAlarm() = engine.data.value.alarms.singleOrNull { it.shared && it.active }

    protected fun signIn() {
        val done = CountDownLatch(1)
        var worked = false
        service.signIn(ORIGIN, "sam", "Synthetic example only", register = false) {
            worked = it
            done.countDown()
        }
        check(done.await(20, TimeUnit.SECONDS) && worked) { "No sign-in: ${service.state.value}" }
    }

    protected fun signOut() {
        val done = CountDownLatch(1)
        service.signOut { done.countDown() }
        check(done.await(20, TimeUnit.SECONDS))
    }

    /** One check with the service, from start to finish. */
    protected fun sync(on: GroupService = service) {
        val done = CountDownLatch(1)
        on.refresh(scheduleChanged = true) { done.countDown() }
        check(done.await(20, TimeUnit.SECONDS))
    }

    /** Android often ends an app that nobody is looking at. This is the next one. */
    protected fun restarted() =
        GroupService(ui.activity.applicationContext).apply {
            connection = standIn
            push = google
            clock = service.clock
        }

    protected val manager: NotificationManager
        get() = ui.activity.getSystemService(NotificationManager::class.java)

    private fun shown(id: Int) = manager.activeNotifications.singleOrNull { it.id == id }

    /**
     * What Android shows once it has caught up. It posts and removes notifications in order but a
     * moment later, so one more goes in and out first.
     */
    protected fun notification(id: Int): Notification? {
        manager.createNotificationChannel(
            NotificationChannel("mark", "Mark", NotificationManager.IMPORTANCE_MIN),
        )
        val mark = Notification.Builder(ui.activity, "mark").setSmallIcon(R.drawable.notice)
        manager.notify(MARK, mark.build())
        waitFor { shown(MARK) != null }
        manager.cancel(MARK)
        waitFor { shown(MARK) == null }
        return shown(id)?.notification
    }

    protected fun Notification.text(field: String) = extras.getCharSequence(field)?.toString()

    protected fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation()
                    .uiAutomation
                    .executeShellCommand(command),
            )
            .bufferedReader()
            .use { it.readText() }

    protected fun finish(start: (done: () -> Unit) -> Unit) {
        val done = CountDownLatch(1)
        start { done.countDown() }
        check(done.await(30, TimeUnit.SECONDS))
    }

    /** Rings as on the alarm screen, without hours of waiting. */
    protected fun ring(alarm: Alarm) {
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        db.records().put(alarm.copy(state = State.RINGING))
        db.close()
    }

    protected fun stop(alarm: Alarm) {
        ring(alarm)
        engine.complete(alarm.id)
        waitFor { engine.data.value.alarms.find { it.id == alarm.id }?.state == State.DONE }
    }

    protected fun walk() =
        Alarm(
            "test-quiet-walk",
            "Morning walk",
            System.currentTimeMillis(),
            Task.MATH,
            phrase = "Ready for my walk",
        )

    /** The alarm worker can give work to the one for the service, and the other way round. */
    protected fun settle() =
        repeat(2) {
            finish { engine.refresh(done = it) }
            finish { service.tell(scheduleChanged = false, it) }
        }

    /** What this phone sent because of [event]. */
    protected fun sentAfter(event: () -> Unit): List<JSONObject> {
        settle()
        val before = sent.size
        event()
        settle()
        return sent.drop(before)
    }

    protected fun assertQuiet(because: String, event: () -> Unit) =
        assertEquals(because, emptyList<String>(), sentAfter(event).map { it.toString() })

    /** What the service heard about the group alarm. A visit first asks, then reports. */
    protected fun List<JSONObject>.reports() =
        filter { it.has("receipts") }
            .flatMap { body -> body.items("receipts") { it.getString("state") } }

    protected fun signInWithAnAlarm() {
        val before = sent.size
        signIn()
        waitFor { groupAlarm()?.state == State.ARMED }
        settle()
        assertEquals(listOf("armed"), sent.drop(before).reports())
    }

    protected val jobs
        get() = ui.activity.getSystemService(JobScheduler::class.java)

    protected fun run(job: Int) = shell("cmd jobscheduler run -f ${ui.activity.packageName} $job")

    protected val routineJob = 190
    protected val retryJob = 191

    protected fun look() {
        ui.activity.sendBroadcast(Intent(ui.activity, LookReceiver::class.java))
        Thread.sleep(1500)
    }

    // Android also lists the alarms that it removed, further down.
    protected fun plannedLooks() =
        shell("dumpsys alarm")
            .substringAfter("pending alarms")
            .substringBefore("Removal history")
            .lines()
            .count { "tag=" in it && "LookReceiver" in it }

    companion object {
        const val ORIGIN = "https://service.example.invalid"
        const val OTHER = "00000000-0000-4000-8000-000000000004"
        private const val CLUB = "00000000-0000-4000-8000-000000000003"
        private const val MARK = 9000
    }
}
