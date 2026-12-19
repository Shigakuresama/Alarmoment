package app.bridgealarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri

/**
 * "Still awake?" is an ordinary alarm row with its own ID, so it is armed with setAlarmClock,
 * survives Doze and reboots, and rings through the normal challenge. The row's advance holds the
 * quiet prompt: it first fires [AWAKE_WINDOW_MS] early (the prompt), then at its start (the ring).
 */
internal const val AWAKE_PREFIX = "awake-"
internal const val AWAKE_DELAY_MS = 5 * 60_000L
internal const val AWAKE_WINDOW_MS = 60_000L

internal val Alarm.awakeRecheck: Boolean
    get() = id.startsWith(AWAKE_PREFIX)

internal fun awakeIdFor(alarmId: String) = AWAKE_PREFIX + alarmId

/** The prompt is due before the row's start. A snoozed or delayed ring has no prompt left. */
internal val Alarm.awakePromptDue: Boolean
    get() = awakeRecheck && snoozes == 0 && fire < start

/**
 * The check to schedule when [this] alarm's challenge is cleared at [now], or null. Only personal
 * alarms with the switch on. Clearing a check never schedules another, so it cannot loop. Its ID
 * is derived from the alarm, so a second stop replaces the pending check instead of stacking.
 */
internal fun Alarm.awakeFollowUp(now: Long): Alarm? {
    if (!awakeCheck || !manual || shared || soundTest || awakeRecheck) return null
    val ring = now + AWAKE_DELAY_MS + AWAKE_WINDOW_MS
    return Alarm(
        awakeIdFor(id),
        title,
        ring,
        task,
        leadSeconds = (AWAKE_WINDOW_MS / 1000).toInt(),
        fire = ring - AWAKE_WINDOW_MS,
        phrase = phrase,
        sound = sound,
        phraseMode = phraseMode,
        categoryId = categoryId,
        detected = now,
    )
}

/** After the prompt: ring at the row's start, and never sooner than a full minute from now. */
internal fun Alarm.afterAwakePrompt(now: Long): Alarm =
    copy(
        fire = maxOf(start, now + AWAKE_WINDOW_MS),
        state = State.DETECTED,
        armed = 0,
        detected = now,
    )

object AwakeNotice {
    const val CONFIRM = "app.bridgealarm.AWAKE_CONFIRM"
    const val EXTRA_ID = "awakeId"
    private const val CHANNEL = "awake"
    private const val ID = 79

    private fun channel(manager: NotificationManager) {
        // High importance so the question peeks on screen; no sound or vibration of its own.
        manager.createNotificationChannel(
            NotificationChannel(
                    CHANNEL,
                    tr("Still awake?", "¿Sigues despierto?"),
                    NotificationManager.IMPORTANCE_HIGH,
                )
                .apply {
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                },
        )
    }

    private fun confirmIntent(c: Context, id: String) =
        PendingIntent.getBroadcast(
            c,
            0,
            Intent(c, AwakeReceiver::class.java).setData("bridge://awake/$id".toUri()),
            PendingIntent.FLAG_IMMUTABLE,
        )

    private fun openIntent(c: Context, id: String) =
        PendingIntent.getActivity(
            c,
            0,
            Intent(c, MainActivity::class.java)
                .setAction(CONFIRM)
                .setData("bridge://awake/$id".toUri())
                .putExtra(EXTRA_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

    fun show(c: Context, row: Alarm) {
        val manager = c.getSystemService(NotificationManager::class.java)
        channel(manager)
        if (!manager.areNotificationsEnabled()) return
        val n =
            NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.notice)
                .setContentTitle(tr("Still awake?", "¿Sigues despierto?"))
                .setContentText(
                    tr(
                        "Tap I’m up, or the alarm rings again at ${c.time(row.fire)}.",
                        "Toca Ya me levanté o la alarma volverá a sonar a las ${c.time(row.fire)}.",
                    ),
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setTimeoutAfter(maxOf(1_000L, row.fire - System.currentTimeMillis()))
                .setContentIntent(openIntent(c, row.id))
                .addAction(R.drawable.notice, tr("I’m up", "Ya me levanté"), confirmIntent(c, row.id))
                .build()
        manager.notify(row.id, ID, n)
    }

    fun clear(c: Context, id: String) {
        c.getSystemService(NotificationManager::class.java).cancel(id, ID)
    }
}

class AwakeReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.data?.lastPathSegment?.takeIf { it.startsWith(AWAKE_PREFIX) } ?: return
        val pending = goAsync()
        c.engine().confirmAwake(id) { pending.finish() }
    }
}

/** Home shows a pending check with a direct I'm up, instead of listing it as an alarm. */
@Composable
internal fun AwakeCheckCard(a: MainActivity, row: Alarm) {
    Panel {
        Info(
            Icons.Outlined.WbSunny,
            tr("Still awake?", "¿Sigues despierto?"),
            if (row.awakePromptDue)
                tr(
                    "Check at ${a.time(row.fire)} for ${row.title}",
                    "Comprobación a las ${a.time(row.fire)} para ${row.title}",
                )
            else
                tr(
                    "${row.title} rings again at ${a.time(row.fire)} unless you confirm.",
                    "${row.title} volverá a sonar a las ${a.time(row.fire)} si no confirmas.",
                ),
        )
        FilledTonalButton(
            { a.engine().confirmAwake(row.id) },
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(tr("I’m up", "Ya me levanté"))
        }
    }
}

/** Off by default. Lives with the challenge because it decides what happens after it. */
@Composable
internal fun AwakeCheckSwitch(checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tr("Check I’m awake", "Comprobar que sigo despierto"), style = type.titleSmall)
            Hint(
                tr(
                    "5 minutes after you stop it, a quiet notice asks if you’re up. No answer within a minute and it rings again.",
                    "5 minutos después de detenerla, un aviso silencioso pregunta si sigues despierto. Si no respondes en un minuto, vuelve a sonar.",
                ),
            )
        }
        Switch(checked, null)
    }
}
