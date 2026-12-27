package app.bridgealarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import java.util.concurrent.atomic.AtomicBoolean

class GroupJob : JobService() {
    companion object {
        private const val ID = 190
        private const val RETRY = 191

        /** [behind]: the last visit left something undone. */
        fun watch(context: Context, on: Boolean, behind: Boolean = false) {
            val service = context.getSystemService(JobScheduler::class.java)
            if (!on) {
                service.cancel(ID)
                service.cancel(RETRY)
                LookReceiver.disarm(context)
            } else if (service.getPendingJob(ID) == null) {
                val job =
                    JobInfo.Builder(ID, ComponentName(context, GroupJob::class.java))
                        .setPeriodic(15 * 60 * 1000L)
                        .setPersisted(true)
                        .build()
                check(service.schedule(job) == JobScheduler.RESULT_SUCCESS)
                // Someone stopped the app in Android's settings, and that removes every job.
                if (behind) retry(context)
            }
        }

        /** Another visit as soon as there is a connection. Android waits longer after each failure. */
        fun retry(context: Context) {
            val service = context.getSystemService(JobScheduler::class.java)
            // Without this job, the next routine look or the daily one does it later.
            runCatching {
                // It may be running right now. A new one would start with the shortest wait again.
                if (service.getPendingJob(RETRY) != null) return
                service.schedule(
                    JobInfo.Builder(RETRY, ComponentName(context, GroupJob::class.java))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setMinimumLatency(60 * 1000L)
                        .setBackoffCriteria(10 * 60 * 1000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                        .setPersisted(true)
                        .build(),
                )
            }
        }

        fun settled(context: Context) =
            context.getSystemService(JobScheduler::class.java).cancel(RETRY)
    }

    override fun onStartJob(params: JobParameters): Boolean {
        if (!unlocked()) return false
        val service = groups()
        if (params.jobId == RETRY) service.catchUp { undone -> jobFinished(params, undone) }
        else if (!service.access.allowed) return false
        // Stay awake for the phrases the coming alarms need, too.
        else
            service.tell(scheduleChanged = false) {
                engine().ringPhrases.topUp { jobFinished(params, false) }
            }
        return true
    }

    /** Android lost patience or the connection. A retry has to come back, a routine look does anyway. */
    override fun onStopJob(params: JobParameters) = params.jobId == RETRY
}

/** The few minutes in which every quiet phone asks the service whether something changed. */
class LookReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!context.unlocked() || !context.groups().access.allowed) return
        val pending = goAsync()
        val waiting = AtomicBoolean(true)
        val finish = { if (waiting.getAndSet(false)) pending.finish() }
        // Android ends an app that takes a minute. A slow visit goes on without the broadcast.
        Handler(Looper.getMainLooper()).postDelayed(finish, 20_000)
        // The times of a shared calendar only count right after it was read.
        context.engine().refresh { context.groups().tell(done = finish) }
    }

    companion object {
        private fun operation(c: Context) =
            PendingIntent.getBroadcast(
                c,
                0,
                Intent(c, LookReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )

        fun arm(c: Context, at: Long) = c.wakeAt(at, operation(c))

        fun disarm(c: Context) =
            c.getSystemService(AlarmManager::class.java).cancel(operation(c))
    }
}

/** On time even while the phone sleeps. Without access to exact alarms it can take up to an hour. */
private fun Context.wakeAt(at: Long, operation: PendingIntent) {
    val manager = getSystemService(AlarmManager::class.java)
    runCatching {
        if (exact()) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
        else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
    }
}

class HelperReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.data?.lastPathSegment ?: return
        GroupNotices.deliver(context, key)
    }
}

object GroupNotices {
    const val OPEN = "app.bridgealarm.SHOW_GROUPS"
    const val GROUP = 64
    const val HELPER = 65
    const val CHECKIN = 66
    const val SIGNED_OUT = 67
    const val LOST = 68
    /** What the service calls the end of a group, an alarm, a shared calendar or a check-in. */
    private val losses = setOf("ended", "remove", "disconnect", "changeFeed", "cancelled")
    /** What the service calls a question to this person. The group says whether it is still open. */
    private val questions = setOf("invitation", "check_invite")
    // Without a limit, Android 16 takes a notification away after three days.
    private const val MONTH = 30 * 24
    private const val WAITS = "helperTimes"
    private const val CHANNEL = "group_updates"
    private const val CHECKIN_CHANNEL = "partner_checkins"
    // Strict check-in reminders use their own keys, so they never replace the first notice.
    private const val CHECKIN_PREFIX = "checkin-"

    private fun operation(c: Context, key: String) =
        PendingIntent.getBroadcast(
            c,
            0,
            Intent(c, HelperReceiver::class.java).setData("bridge://helper/$key".toUri()),
            PendingIntent.FLAG_IMMUTABLE,
        )

    /** Returns whether Android lets the phone show it. It can also hide just one channel. */
    private fun notify(
        c: Context,
        title: String,
        detail: String,
        id: Int,
        urgent: Boolean = false,
        hours: Int = 12,
    ): Boolean {
        val manager = c.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        val channel = if (urgent) CHECKIN_CHANNEL else CHANNEL
        manager.createNotificationChannel(
            if (urgent)
                NotificationChannel(
                    CHECKIN_CHANNEL,
                    tr("Friend check-ins", "Avisos de amigos"),
                    NotificationManager.IMPORTANCE_HIGH,
                )
            else
                NotificationChannel(
                    CHANNEL,
                    tr("Alarm groups", "Grupos de alarmas"),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
        )
        val open =
            PendingIntent.getActivity(
                c,
                87,
                Intent(c, MainActivity::class.java)
                    .setAction(OPEN)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        manager.notify(
            id,
            NotificationCompat.Builder(c, channel)
                .setGroup("bridge.updates.$id")
                .setPriority(
                    if (urgent) NotificationCompat.PRIORITY_HIGH
                    else NotificationCompat.PRIORITY_DEFAULT,
                )
                .setSmallIcon(R.drawable.notice)
                .setContentTitle(title)
                .setContentText(detail)
                .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
                .setAutoCancel(true)
                .setContentIntent(open)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setTimeoutAfter(hours * 60 * 60 * 1000L)
                .build(),
        )
        return manager.getNotificationChannel(channel)?.importance !=
            NotificationManager.IMPORTANCE_NONE
    }

    /**
     * The one notice of [news] to show. A question comes first, for as long as it is open. Anything
     * else is old if it came [before] this phone signed in. A loss that is [covered] has a message
     * of its own.
     */
    fun choose(
        view: SharedView,
        news: List<Incoming>,
        before: Long,
        covered: Long,
    ): Incoming? =
        news.lastOrNull { view.asks(it) }
            ?: news.lastOrNull {
                it.kind !in questions &&
                    it.seq > before &&
                    (it.kind !in losses || it.seq > covered)
            }

    fun update(c: Context, notice: Incoming) {
        val title =
            when (notice.kind) {
                "invitation" -> tr("Alarm group invitation", "Invitación a un grupo de alarmas")
                "check_invite" -> tr("Friend check-in request", "Solicitud de reto con amigo")
                "code_requested" -> tr("Your friend needs a code", "Tu amigo necesita un código")
                "code_shared" -> tr("Your friend replied", "Tu amigo respondió")
                "members" ->
                    tr(
                        "Group expanded · Organizer manages alarms",
                        "Grupo ampliado · Solo quien organiza edita alarmas",
                    )
                "join" -> tr("Your invitation was accepted", "Se aceptó tu invitación")
                "confirmed" -> tr("Friend confirmed", "Confirmado por un amigo")
                "backup" -> tr("Backup used", "Se usó la alternativa")
                "skipped" -> tr("Check-in skipped", "Reto omitido")
                "partner_confirmed" ->
                    tr("Your friend is still there", "Tu amigo sigue disponible")
                "partner_timeout" ->
                    tr(
                        "Partner timed out · unlocked fairly",
                        "Tu amigo no respondió · desbloqueado",
                    )
                "cheated" ->
                    tr("Bypassed (cheat recorded)", "Evadido (trampa registrada)")
                else -> tr("Alarm group updated", "Se actualizó el grupo")
            }
        notify(
            c,
            title,
            tr("Open Groups to see the details.", "Abre Grupos para ver los detalles."),
            GROUP,
        )
    }

    /**
     * The service ended the sign-in, and the group alarms went with it. It says the same after 90
     * unused days and when the account moves to another phone, so this has to be true for both.
     */
    fun signedOut(c: Context) =
        notify(
            c,
            tr("You’re signed out on this phone", "Se cerró tu sesión en este teléfono"),
            tr(
                "Group alarms won’t ring here until you sign in again. Your own alarms still ring.",
                "Las alarmas de grupo no sonarán aquí hasta que vuelvas a entrar. Las tuyas sí sonarán.",
            ),
            SIGNED_OUT,
            hours = MONTH,
        )

    /**
     * An alarm that was still to ring has left the phone, and the person didn't take it out.
     * Returns whether Android lets the phone show it.
     */
    fun lost(c: Context) =
        notify(
            c,
            tr("A group or one of its alarms is gone", "Un grupo o una de sus alarmas ya no está"),
            tr(
                "It won’t ring on this phone any more. Open Groups to see what is left.",
                "Ya no sonará en este teléfono. Abre Grupos para ver lo que queda.",
            ),
            LOST,
            hours = MONTH,
        )

    // Only an opaque id and time are needed before first unlock. No code is stored or shown here.
    @Synchronized
    fun sync(c: Context, view: SharedView?) {
        val now = System.currentTimeMillis()
        val wanted = mutableSetOf<String>()
        val prefs = c.engine().prefs
        if (view != null)
            for (g in view.groups.filter { it.joined }) for (item in g.checks) {
                if (item.by == view.me || item.state != "accepted" || item.sent) continue
                val key = digest(item.id) + "-" + item.at
                if (item.at + 1800000L > now && !prefs.getBoolean("notice.$key", false))
                    wanted.add(key)
            }
        // A strict check-in asks the friend to confirm at each interval.
        if (view != null)
            for (g in view.groups.filter { it.joined }) for (item in g.checks) {
                if (item.by == view.me) continue
                val (next, deadline) = item.nextConfirmation() ?: continue
                val key = CHECKIN_PREFIX + digest(item.id) + "-" + deadline + "-" + next
                if (deadline > now && !prefs.getBoolean("notice.$key", false))
                    wanted.add(key)
            }
        val previous = prefs.getStringSet(WAITS, emptySet()).orEmpty()
        val manager = c.getSystemService(AlarmManager::class.java)
        for (key in previous - wanted) manager.cancel(operation(c, key))
        prefs.edit {
            putStringSet(WAITS, wanted)
            for (key in prefs.all.keys.filter { it.startsWith("notice.") }) {
                if (
                    view == null ||
                        (key.substringAfterLast('-').toLongOrNull() ?: 0L) < now - 86400000L
                )
                    remove(key)
            }
        }
        val alerts = c.getSystemService(NotificationManager::class.java)
        // Someone is signed in, or has just signed out on purpose.
        alerts.cancel(SIGNED_OUT)
        if (view == null) {
            alerts.cancel(GROUP)
            alerts.cancel(HELPER)
            alerts.cancel(CHECKIN)
            alerts.cancel(LOST)
        }
        arm(c, wanted - previous)
    }

    @Synchronized
    fun restore(c: Context) {
        if (c.groups().access.allowed)
            arm(c, c.engine().prefs.getStringSet(WAITS, emptySet()).orEmpty())
    }

    private fun arm(c: Context, keys: Set<String>) {
        for (key in keys) {
            val at = key.substringAfterLast('-').toLongOrNull() ?: continue
            if (at <= System.currentTimeMillis()) deliver(c, key) else c.wakeAt(at, operation(c, key))
        }
    }

    @Synchronized
    fun deliver(c: Context, key: String) {
        if (!c.groups().access.allowed) return
        val prefs = c.engine().prefs
        val pending = prefs.getStringSet(WAITS, emptySet()).orEmpty()
        val at = key.substringAfterLast('-').toLongOrNull() ?: return
        if (key !in pending || at > System.currentTimeMillis() + 1000) return
        prefs.edit {
            putStringSet(WAITS, pending - key)
            putBoolean("notice.$key", true)
        }
        if (key.startsWith(CHECKIN_PREFIX)) {
            val deadline =
                key.removePrefix(CHECKIN_PREFIX).split('-').getOrNull(1)?.toLongOrNull() ?: at
            val left = minutesToDeadline(deadline, System.currentTimeMillis())
            if (left > 0)
                notify(
                    c,
                    tr("Check in for your friend", "Confirma para tu amigo"),
                    tr(
                        "Tap “I'm still available” within $left min, or their alarm unlocks.",
                        "Toca «Sigo disponible» en $left min o su alarma se desbloqueará.",
                    ),
                    CHECKIN,
                    urgent = true,
                )
        } else if (System.currentTimeMillis() < at + 1800000L)
            notify(
                c,
                tr("Time to help your friend", "Es hora de ayudar a tu amigo"),
                tr(
                    "Open Groups to share the one-use code.",
                    "Abre Grupos para enviar el código de un solo uso.",
                ),
                HELPER,
            )
        if (c.unlocked()) c.groups().refresh()
    }
}
