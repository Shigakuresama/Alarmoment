package app.bridgealarm

import android.annotation.SuppressLint
import android.app.*
import android.app.job.*
import android.content.*
import android.os.*
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.edit

class FeedJob : JobService() {
    companion object {
        private const val WATCH = 180
        private const val BACKUP = 181
        private const val VERIFY = 182
        private const val NEXT = 183

        fun watch(c: Context, enabled: Boolean, running: Int = 0) {
            val jobs = c.getSystemService(JobScheduler::class.java)
            val service = ComponentName(c, FeedJob::class.java)
            if (!enabled) {
                listOf(WATCH, NEXT, BACKUP, VERIFY).forEach { jobs.cancel(it) }
                return
            }
            // A waiting job keeps the triggers it was made with. Contacts access may differ now.
            if (running == 0) {
                val contacts = c.has(android.Manifest.permission.READ_CONTACTS)
                for (id in listOf(WATCH, NEXT)) {
                    val uris = jobs.getPendingJob(id)?.triggerContentUris ?: continue
                    if (uris.any { it.uri == ContactsContract.AUTHORITY_URI } != contacts)
                        jobs.cancel(id)
                }
            }
            if (
                running != 0 ||
                    (jobs.getPendingJob(WATCH) == null && jobs.getPendingJob(NEXT) == null)
            ) {
                val job =
                    JobInfo.Builder(if (running == WATCH) NEXT else WATCH, service)
                        .addTriggerContentUri(
                            JobInfo.TriggerContentUri(
                                CalendarContract.CONTENT_URI,
                                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                            ),
                        )
                        .apply {
                            if (c.has(android.Manifest.permission.READ_CONTACTS))
                                addTriggerContentUri(
                                    JobInfo.TriggerContentUri(
                                        ContactsContract.AUTHORITY_URI,
                                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                                    ),
                                )
                        }
                        .setTriggerContentUpdateDelay(600)
                        .setTriggerContentMaxDelay(1500)
                        .build()
                check(jobs.schedule(job) == JobScheduler.RESULT_SUCCESS)
            }
            if (jobs.getPendingJob(BACKUP) == null) {
                check(
                    jobs.schedule(
                        JobInfo.Builder(BACKUP, service)
                            .setPeriodic(15 * 60 * 1000L)
                            .setPersisted(true)
                            .build(),
                    ) == JobScheduler.RESULT_SUCCESS,
                )
            }
        }

        fun verify(c: Context) {
            val jobs = c.getSystemService(JobScheduler::class.java)
            jobs.schedule(
                JobInfo.Builder(VERIFY, ComponentName(c, FeedJob::class.java))
                    .setMinimumLatency(5500)
                    .setOverrideDeadline(12000)
                    .build(),
            )
        }
    }

    override fun onStartJob(params: JobParameters): Boolean {
        Log.i("Alarmoment", "calendar job " + params.jobId)
        if (params.jobId == WATCH || params.jobId == NEXT)
            runCatching { watch(this, true, params.jobId) }
        engine().refresh(askAdapter = params.jobId == BACKUP) { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}

class ResetReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pending = goAsync()
        if (i.action == Intent.ACTION_BOOT_COMPLETED) BridgeLanguage.refresh(c)
        val zone =
            i.action == Intent.ACTION_TIMEZONE_CHANGED || i.action == Intent.ACTION_TIME_CHANGED
        // A strict lock that was on when the phone restarted, or whose clock was moved.
        when (i.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_BOOT_COMPLETED -> CheatDetector.onBoot(c)
            Intent.ACTION_TIME_CHANGED -> CheatDetector.onTimeChanged(c)
        }
        GroupNotices.restore(c)
        c.engine().refresh(
            reset = !zone,
            zone = zone,
            clockMoved = i.action == Intent.ACTION_TIME_CHANGED,
        ) {
            if (c.unlocked()) {
                if (!zone) c.groups().remind()
                // The service turns away a phone with a wrong clock. This one may be right now.
                if (i.action == Intent.ACTION_TIME_CHANGED) c.groups().refresh()
                else c.groups().tell()
            }
            pending.finish()
        }
    }
}

class FireReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pending = goAsync()
        val parts = i.data?.pathSegments
        c.engine().fire(parts?.getOrNull(0), parts?.getOrNull(1)?.toLongOrNull()) {
            pending.finish()
        }
    }
}

object Notices {
    fun channels(c: Context) {
        val manager = c.getSystemService(NotificationManager::class.java)
        BackupAlert.createChannel(manager)
        manager.createNotificationChannel(
            NotificationChannel("wake", "Alarmoment", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                "schedule",
                c.getString(R.string.notices),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
    }

    const val OPEN_RECEIPT = "app.bridgealarm.SCHEDULE_RECEIPT"
    const val RECEIPT_ROWS = "rows"

    private const val RECEIPT_ID = 12
    private const val RECEIPT_MS = 300_000L
    private const val LAST_RECEIPT = "receiptRows"
    private const val RECEIPT_AT = "receiptAt"

    /** Only alarms Android accepted. Returns whether this replaced any earlier receipt. */
    fun confirm(c: Context, batch: List<Alarm>): Boolean {
        val armed = batch.filter { it.state == State.ARMED }
        if (armed.isEmpty()) return false
        return post(c, armed, RECEIPT_MS, quiet = false)
    }

    private fun post(c: Context, batch: List<Alarm>, timeout: Long, quiet: Boolean): Boolean {
        channels(c)
        val manager = c.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        val open =
            PendingIntent.getActivity(
                c,
                0,
                Intent(c, MainActivity::class.java)
                    .setAction(OPEN_RECEIPT)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putStringArrayListExtra(RECEIPT_ROWS, ArrayList(batch.map { it.id })),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val text = receiptText(batch, c::time)
        val n =
            NotificationCompat.Builder(c, "schedule")
                .setGroup("bridge.schedule")
                .setSmallIcon(R.drawable.notice)
                .setContentTitle(text.title)
                .setContentText(text.line)
                .apply {
                    if (text.event != null)
                        setStyle(
                            NotificationCompat.BigTextStyle().bigText(text.line + "\n" + text.event),
                        )
                }
                .setTimeoutAfter(timeout)
                .setOnlyAlertOnce(quiet)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
        // Android can automatically group four independent notifications and
        // silence the full-screen alarm. Keep a single replaceable receipt.
        c.engine().prefs.edit {
            remove("lastReceipt")
            putString(LAST_RECEIPT, batch.joinToString("\n") { it.id })
            if (!quiet) putLong(RECEIPT_AT, System.currentTimeMillis())
        }
        manager.notify(RECEIPT_ID, n)
        return true
    }

    /**
     * Some of the alarms a visible receipt names were removed or changed. Show the ones that are
     * still scheduled, or nothing. A receipt that was dismissed or timed out never comes back.
     */
    fun withdraw(c: Context, ids: Set<String>, alarms: () -> List<Alarm>) {
        val prefs = c.engine().prefs
        val shown = prefs.getString(LAST_RECEIPT, null)?.split('\n') ?: return
        if (shown.none { it in ids }) return
        val manager = c.getSystemService(NotificationManager::class.java)
        val rows = alarms().associateBy { it.id }
        val left = (shown - ids).mapNotNull(rows::get).filter { it.state == State.ARMED }
        val age = System.currentTimeMillis() - prefs.getLong(RECEIPT_AT, 0L)
        val visible =
            age in 0 until RECEIPT_MS && manager.activeNotifications.any { it.id == RECEIPT_ID }
        if (left.isEmpty() || !visible || !post(c, left, RECEIPT_MS - age, quiet = true))
            cancelReceipt(c)
    }

    fun cancelReceipt(c: Context) {
        c.getSystemService(NotificationManager::class.java).cancel(RECEIPT_ID)
        c.engine().prefs.edit { remove(LAST_RECEIPT) }
    }

    const val RINGING_ID = 78

    // Android ignores extras when matching PendingIntents. Keep a tap distinct from the
    // automatic lock-screen launch so only the tap retires the heads-up banner.
    private const val WAKE_SCREEN = 91
    private const val OPEN_CHALLENGE = 92

    private fun challenge(c: Context, direct: Boolean): PendingIntent =
        PendingIntent.getActivity(
            c,
            if (direct) OPEN_CHALLENGE else WAKE_SCREEN,
            RingActivity.intent(c, direct),
            PendingIntent.FLAG_IMMUTABLE,
        )

    fun ringing(c: Context, backup: Boolean = false, onScreen: Boolean = false): Notification {
        channels(c)
        // Remove obsolete receipts before Android groups the urgent alert into a silent summary.
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.cancel(RECEIPT_ID)
        manager.cancel(GroupNotices.GROUP)
        val open = challenge(c, direct = true)
        return NotificationCompat.Builder(c, if (backup) BackupAlert.CHANNEL else "wake")
            .setGroup("bridge.waking")
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_ALL)
            .setSmallIcon(R.drawable.notice)
            .setContentTitle(tr("Alarm ringing", "Alarma sonando"))
            .setContentText(
                if (backup)
                    tr(
                        "Playback failed. Open the backup alarm.",
                        "Falló el audio. Abre la alarma de respaldo.",
                    )
                else
                    tr(
                        "Tap to solve it in full screen",
                        "Toca para resolver el reto a pantalla completa",
                    ),
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setSilent(onScreen)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .apply { if (!onScreen) setFullScreenIntent(challenge(c, direct = false), true) }
            .addAction(R.drawable.notice, tr("Open challenge", "Abrir reto"), open)
            .setOnlyAlertOnce(true)
            .build()
    }
}

class SoundService : Service() {
    private val chime by lazy { Chime(this) }

    override fun onBind(i: Intent?) = null

    // AGP 8.13.2 lint misses foregroundServiceType when src/debug/AndroidManifest.xml exists;
    // main manifest declares mediaPlayback and verify-play.py checks the merged release bundle.
    @SuppressLint("ForegroundServiceType")
    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(
                Notices.RINGING_ID,
                Notices.ringing(this, onScreen = engine().delivery.showing),
            )
        } catch (_: RuntimeException) {
            engine().delivery.warn()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        fun attach() {
            val head = engine().data.value.ringing.firstOrNull() ?: return
            engine().delivery.acquired()
            try {
                engine().audio.attach(chime, getSystemService(PowerManager::class.java), head.id)
            } catch (_: RuntimeException) {
                engine().audio.detach()
                engine().delivery.detached()
                engine().delivery.warn()
                stopSelf(startId)
            }
        }
        if (engine().data.value.ringing.isNotEmpty()) attach()
        else engine().recoverPlayback { Handler(Looper.getMainLooper()).post { attach() } }
        return START_STICKY
    }

    override fun onDestroy() {
        engine().delivery.detached()
        engine().audio.detach()
        Log.i("Alarmoment", "playback stopped")
        super.onDestroy()
    }
}
