package app.bridgealarm

import android.content.Intent
import androidx.compose.ui.test.*
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FcmBroadcastProcessor
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** A phone that Google can reach hears of changes at once. Google's side is a stand-in. */
class PushMessagesTest : StandInGroups() {
    private val offer =
        PushOffer(
            "sample-project",
            "fictional-public-key-0001",
            "1:123456789012:android:abcdef0123456789",
        )
    private val first = "fictional-address-0001"
    private val second = "fictional-address-0002"

    /** The address that the service has for this phone. */
    @Volatile private var known = ""

    /** Whether the service has a key for messages. */
    @Volatile private var hasKey = true

    override fun answer(body: JSONObject): JSONObject {
        val reply = super.answer(body)
        // The service forgets the address with the sign-in that it belongs to.
        if (body.getString("action") in setOf("login", "logout")) known = ""
        if (!hasKey || !body.optBoolean("next")) return reply
        if (body.has("push")) known = body.getString("push")
        val settings =
            payload(
                "project" to offer.project,
                "key" to offer.key,
                "apps" to payload(ui.activity.packageName to offer.app),
            )
        return reply.put("push", if (known.isEmpty()) settings else true)
    }

    private fun List<JSONObject>.addresses() =
        filter { it.has("push") }.map { it.getString("push") }

    /** What the library does with everything that arrives from Google. */
    private fun deliver(action: String, vararg extras: Pair<String, String>) {
        val intent = Intent(action)
        for ((name, value) in extras) intent.putExtra(name, value)
        Tasks.await(FcmBroadcastProcessor(ui.activity).process(intent), 30, TimeUnit.SECONDS)
    }

    private fun registered(address: String) =
        deliver("com.google.firebase.messaging.FCM_REGISTERED", "token" to address)

    private fun message() =
        deliver(
            "com.google.android.c2dm.intent.RECEIVE",
            "google.message_id" to "test-${System.nanoTime()}",
            "sync" to "1",
        )

    private fun signInWithAnAddress() {
        signInWithAnAlarm()
        registered(first)
        settle()
        assertEquals(first, known)
    }

    @Test
    fun aPhoneTellsOnceHowGoogleReachesIt() {
        signInWithAnAlarm()
        assertEquals("At sign-in, and not on every visit", listOf(offer to false), google.asked)
        assertFalse(service.state.value.reachable)
        assertEquals(listOf(first), sentAfter { registered(first) }.addresses())
        assertTrue(service.state.value.reachable)
        assertQuiet("Google repeats the same address") { registered(first) }
        assertQuiet("Older Google Play services answer something else") {
            registered("fictional:" + "x".repeat(140))
        }
        tab("Groups")
        skipGuide()
        reveal(hasText("Changes arrive on their own.", substring = true))
        shot("push-reachable")
        try {
            switchLocale("es")
            reveal(hasText("Los cambios llegan solos.", substring = true))
            shot("push-reachable-es")
        } finally {
            switchLocale("")
        }
        // The service lost its key. The page must not promise quick news any more.
        hasKey = false
        sync()
        reveal(hasText("This phone looks for changes every few hours", substring = true))
    }

    @Test
    fun aMessageBringsAChangeWhileNobodyLooks() {
        signInWithAnAddress()
        val before = sent.size
        val group = JSONObject(groups.single().toString()).put("rev", 3)
        val later = checkNotNull(groupAlarm()).start + hour
        for (list in listOf("alarms", "events")) group
            .getJSONArray(list)
            .getJSONObject(0)
            .put("revision", 2)
            .put("at", later)
        groups = listOf(group)
        message()
        // Android may put the phone back to sleep now, so the visit has to be over.
        val asked = sent.drop(before)
        assertEquals("One look and one report", 2, asked.size)
        assertEquals(listOf("armed"), asked.reports())
        waitFor { groupAlarm()?.start == later }
    }

    @Test
    fun aMessageIsNotLostWhenAndroidEndsTheApp() {
        signInWithAnAddress()
        assertNull("Nothing to repeat", jobs.getPendingJob(retryJob))
        hold = CountDownLatch(1)
        val before = sent.size
        val visit = thread { message() }
        waitFor { sent.size > before }
        assertNotNull("Without the app, only this job still knows", jobs.getPendingJob(retryJob))
        hold.countDown()
        visit.join(30_000)
        assertNull("The answer arrived after all", jobs.getPendingJob(retryJob))
    }

    @Test
    fun aWrongClockEndsTheRetries() {
        signInWithAnAddress()
        offline = true
        message()
        assertNotNull("Once there is a connection", jobs.getPendingJob(retryJob))
        offline = false
        ahead = hour
        message()
        assertEquals("clock", service.state.value.issue)
        assertNull("Only setting the clock helps", jobs.getPendingJob(retryJob))
    }

    @Test
    fun anAddressThatGoogleDroppedIsReplaced() {
        signInWithAnAddress()
        known = ""
        sync()
        assertEquals("Once an hour is enough", 1, google.asked.size)
        assertFalse(service.state.value.reachable)
        service.clock = { System.currentTimeMillis() + 2 * hour }
        sync()
        assertEquals("The old address is no use", offer to true, google.asked.last())
        assertQuiet("Google still gives the old one") { registered(first) }
        assertEquals(listOf(second), sentAfter { registered(second) }.addresses())
        assertTrue(service.state.value.reachable)
    }

    @Test
    fun aRoutineLookDoesNotHoldBackANewAddress() {
        signInWithAnAddress()
        service.clock = { System.currentTimeMillis() + 4 * hour }
        sync()
        assertEquals("The routine look registers again", 1, google.kept)
        // Right after that, Google drops the address.
        known = ""
        sync()
        assertEquals(listOf(offer to false, offer to true), google.asked)
        sync()
        assertEquals("Once an hour is enough", 2, google.asked.size)
    }

    @Test
    fun withoutGooglePlayServicesThePhoneSaysSo() {
        google.available = false
        signInWithAnAlarm()
        assertEquals(emptyList<Any>(), google.asked)
        google.available = true
        sync()
        assertEquals(1, google.asked.size)
        registered(first)
        settle()
        assertTrue(service.state.value.reachable)
        val told = sentAfter { google.available = false }
        assertEquals("Messages would be lost now", listOf(""), told.addresses())
        assertFalse(service.state.value.reachable)
        assertQuiet("Already told") {}
    }

    @Test
    fun aPhoneThatLeavesOfflineIsForgottenOnceItIsBack() {
        signInWithAnAddress()
        google.online = false
        offline = true
        finish { done -> service.turnOff { done() } }
        assertFalse(service.access.allowed)
        waitFor { jobs.getPendingJob(retryJob) != null }
        val before = sent.size
        run(retryJob)
        Thread.sleep(2000)
        assertNotNull("Still no connection", jobs.getPendingJob(retryJob))
        assertTrue(google.knowsPhone)
        google.online = true
        run(retryJob)
        waitFor { !google.knowsPhone }
        waitFor { jobs.getPendingJob(retryJob) == null }
        assertEquals("This is between the phone and Google", before, sent.size)
    }

    @Test
    fun aGoodbyeThatWasInterruptedIsFinishedLater() {
        signInWithAnAddress()
        google.online = false
        signOut()
        waitFor { jobs.getPendingJob(retryJob) != null }
        // Stopping the app in Android's settings removes its jobs. Opening it brings this one back.
        jobs.cancel(retryJob)
        service.restoreOnLaunch()
        waitFor { jobs.getPendingJob(retryJob) != null }
        assertTrue(google.knowsPhone)
        // A message for somebody who has left.
        google.online = true
        message()
        assertFalse(google.knowsPhone)
        // Someone who is signed in keeps their address when they open the app.
        signInWithAnAddress()
        service.restoreOnLaunch()
        settle()
        assertTrue(google.knowsPhone)
    }

    @Test
    fun nothingStartsBeforeSomeoneSignsInAndWrongSettingsDoNoHarm() {
        val app = ui.activity.applicationContext
        assertEquals("Firebase started on its own", emptyList<Any>(), FirebaseApp.getApps(app))
        val real = GooglePush(app)
        finish { done -> real.stop { gone -> assertTrue(gone).also { done() } } }
        real.keep()
        finish { done -> real.stop { done() } }
        assertEquals("There was nothing to forget", emptyList<Any>(), FirebaseApp.getApps(app))
        // Google's library refuses this key before it contacts anyone.
        real.start(offer, fresh = false)
        var gone = false
        finish { done ->
            real.stop {
                gone = it
                done()
            }
        }
        assertTrue(gone)
        assertEquals(1, FirebaseApp.getApps(app).size)
    }
}
