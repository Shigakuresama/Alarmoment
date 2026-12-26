package app.bridgealarm

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.core.content.edit
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.installations.FirebaseInstallations
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** How Google wakes this phone. Its messages say that something changed, never what. */
internal interface PushChannel {
    /** Without Google Play services, no message arrives. */
    val available: Boolean

    /**
     * Registers this phone. Google's address for it arrives in [GroupService.reached]. [fresh] gives
     * up the address from before.
     */
    fun start(offer: PushOffer, fresh: Boolean)

    /** Registers again from time to time. Google drops phones that never come back. */
    fun keep()

    /** Google forgets this phone. Says whether nothing is left there. */
    fun stop(done: (gone: Boolean) -> Unit)
}

/**
 * Google may have dropped this phone long ago, and then it can't be asked to. So asking ends some
 * day, but never before a try with a connection.
 */
internal fun hopeless(left: Long, now: Long, connected: Boolean) =
    connected && now - left > 30 * 86_400_000L

/**
 * Firebase Cloud Messaging. Nothing of it starts by itself: the settings come from the group service
 * once an adult has signed in. They are public, and stay here until Google has forgotten the phone.
 */
internal class GooglePush(private val app: Context) : PushChannel {
    private val prefs by lazy { app.getSharedPreferences("bridge_push", Context.MODE_PRIVATE) }
    // One thing at a time. An address that is still on its way must not outlive a sign-out.
    private val worker = Executors.newSingleThreadExecutor()

    override val available
        get() =
            GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(app) !in
                setOf(
                    ConnectionResult.SERVICE_MISSING,
                    ConnectionResult.SERVICE_DISABLED,
                    ConnectionResult.SERVICE_INVALID,
                )

    override fun start(offer: PushOffer, fresh: Boolean) = work {
        // Whoever signs in now gets an address of their own.
        val before = saved()
        if (before != null && (fresh || prefs.contains(LEFT))) {
            // Fails if Google dropped the old address first. The new one doesn't depend on it.
            attempt { unregister(before) }
            delete(before)
        }
        prefs.edit(commit = true) {
            clear()
            putString("project", offer.project)
            putString("key", offer.key)
            putString("app", offer.app)
        }
        register(offer)
    }

    override fun keep() = work {
        if (prefs.contains(LEFT)) leave() else saved()?.let(::register)
    }

    override fun stop(done: (gone: Boolean) -> Unit) = worker.execute { done(leave()) }

    private fun work(action: () -> Unit) = worker.execute { attempt(action) }

    // Google may be out of reach, and its library refuses settings with a mistake in them. The
    // phone then looks for changes on its own.
    private fun attempt(action: () -> Unit) =
        runCatching(action)
            .onFailure {
                Log.w("Alarmoment", "No messages (${(it.cause ?: it).javaClass.simpleName})")
            }
            .isSuccess

    private fun saved(): PushOffer? {
        return PushOffer(
            prefs.getString("project", null) ?: return null,
            prefs.getString("key", null) ?: return null,
            prefs.getString("app", null) ?: return null,
        )
    }

    /** The library keeps its first settings until the app starts again. */
    private fun open(offer: PushOffer) {
        val options =
            FirebaseOptions.Builder()
                .setProjectId(offer.project)
                .setApiKey(offer.key)
                .setApplicationId(offer.app)
                .build()
        val running =
            FirebaseApp.getApps(app).firstOrNull() ?: FirebaseApp.initializeApp(app, options)
        check(running.options == options)
    }

    private fun <T> Task<T>.wait() = Tasks.await(this, 30, TimeUnit.SECONDS)

    private fun register(offer: PushOffer) {
        open(offer)
        // Settings with a mistake fail here. Inside register they would end the app.
        FirebaseInstallations.getInstance().id.wait()
        FirebaseMessaging.getInstance().register().wait()
    }

    private fun unregister(offer: PushOffer) {
        open(offer)
        FirebaseMessaging.getInstance().unregister().wait()
    }

    private fun delete(offer: PushOffer) {
        open(offer)
        FirebaseInstallations.getInstance().delete().wait()
    }

    private fun leave(): Boolean {
        val offer = saved() ?: return true
        val now = System.currentTimeMillis()
        if (!prefs.contains(LEFT)) prefs.edit(commit = true) { putLong(LEFT, now) }
        // A phone that is still registered would get a new address right after the old one is deleted.
        val done = attempt {
            unregister(offer)
            delete(offer)
        }
        val connected =
            app.getSystemService(ConnectivityManager::class.java).activeNetwork != null
        val gone = done || hopeless(prefs.getLong(LEFT, now), now, connected)
        if (gone) prefs.edit(commit = true) { clear() }
        return gone
    }

    private companion object {
        /** Since when nobody is signed in here. */
        const val LEFT = "left"
    }
}

/** Everything that Google sends arrives here. */
class PushService : FirebaseMessagingService() {
    override fun onRegistered(installationId: String) = groups().reached(installationId)

    override fun onMessageReceived(message: RemoteMessage) = look()

    // Too many messages, or a phone that was away for weeks. One look covers them all.
    override fun onDeletedMessages() = look()

    // Android may put the phone back to sleep once this returns. The library allows 20 seconds.
    private fun look() {
        // It can also end the app before the answer is here. A visit that worked cancels this job.
        GroupJob.retry(this)
        val done = CountDownLatch(1)
        groups().catchUp { done.countDown() }
        done.await(18, TimeUnit.SECONDS)
    }
}
