package app.bridgealarm

import android.app.*
import android.app.job.*
import android.content.*
import android.os.*
import android.provider.CalendarContract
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
        Log.i("Bridge", "calendar job " + params.jobId)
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
        GroupNotices.restore(c)
        c.engine().refresh(reset = !zone, zone = zone) {
            if (c.unlocked()) c.groups().refresh()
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
        manager.createNotificationChannel(
            NotificationChannel("wake", "Bridge Alarm", NotificationManager.IMPORTANCE_HIGH).apply {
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

    fun confirm(c: Context, a: Alarm, count: Int) {
        channels(c)
        val manager = c.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        val open =
            PendingIntent.getActivity(
                c,
                0,
                Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val extra = if (count > 1) "  ·  +" + (count - 1) else ""
        val msg = c.time(a.fire) + "  ·  " + a.challenge().label() + a.startSuffix() + extra
        val n =
            NotificationCompat.Builder(c, "schedule")
                .setGroup("bridge.schedule")
                .setSmallIcon(R.drawable.notice)
                .setContentTitle(
                    if (a.snoozes > 0) tr("Alarm snoozed", "Alarma pospuesta")
                    else tr("Alarm scheduled", "Alarma programada"),
                )
                .setContentText(msg)
                .setTimeoutAfter(300000)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
        // Android can automatically group four independent notifications and
        // silence the full-screen alarm. Keep a single replaceable receipt.
        c.engine().prefs.edit { putString("lastReceipt", a.id) }
        manager.notify(RECEIPT_ID, n)
    }

    private const val RECEIPT_ID = 12

    fun clearConfirmation(c: Context, id: String) {
        if (c.engine().prefs.getString("lastReceipt", null) == id) {
            c.getSystemService(NotificationManager::class.java).cancel(RECEIPT_ID)
            c.engine().prefs.edit { remove("lastReceipt") }
        }
    }

    fun ringing(c: Context): Notification {
        channels(c)
        // Remove obsolete receipts before Android groups the urgent alert into a silent summary.
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.cancel(RECEIPT_ID)
        manager.cancel(GroupNotices.GROUP)
        val open =
            PendingIntent.getActivity(
                c,
                91,
                Intent(c, RingActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat.Builder(c, "wake")
            .setGroup("bridge.waking")
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_ALL)
            .setSmallIcon(R.drawable.notice)
            .setContentTitle("Bridge Alarm")
            .setContentText(tr("Solve the challenge to stop", "Resuelve el reto para detenerla"))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setSilent(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .setOnlyAlertOnce(true)
            .build()
    }
}

class SoundService : Service() {
    private val chime by lazy { Chime(this) }

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        startForeground(78, Notices.ringing(this))
        fun attach() {
            val head = engine().data.value.ringing.firstOrNull() ?: return
            engine().audio.attach(chime, getSystemService(PowerManager::class.java), head.id)
        }
        if (engine().data.value.ringing.isNotEmpty()) attach()
        else engine().recoverPlayback { Handler(Looper.getMainLooper()).post { attach() } }
        return START_STICKY
    }

    override fun onDestroy() {
        engine().audio.detach()
        Log.i("Bridge", "playback stopped")
        super.onDestroy()
    }
}
