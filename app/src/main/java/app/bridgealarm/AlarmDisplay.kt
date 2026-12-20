package app.bridgealarm

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The standard full-screen notification always owns locked and sleeping displays. */
internal object AlarmDisplay {
    const val PREFERENCE = "openAlarmOverApps"
    /** "epoch millis|outcome" of the last unlocked-screen attempt, shown in Settings. */
    const val LAST = "overAppsLast"
    /** Opt-in: also open over a call or voice/video chat instead of waiting as a notification. */
    const val DURING_CALLS = "openAlarmDuringCalls"

    /** Outcomes recorded for the last alarm that rang while the phone was in use. */
    enum class Outcome { OPENED, ASSISTED, BLOCKED, CALL, NOTIFICATIONS, CHANNEL, NO_ACCESS }

    private val main = Handler(Looper.getMainLooper())
    private const val CHECK_MS = 1500L
    private const val ASSIST_MS = 3000L

    // Only builds declaring Android's special access can offer the extra unlocked-screen option.
    const val available = BuildConfig.ALARM_OVER_APPS

    fun granted(context: Context) =
        available && runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    /**
     * Opening over other apps stays off until the person turns it on. Android access granted
     * for another reason, such as bubble reminders, never turns it on by itself.
     */
    fun enabled(context: Context) =
        available && context.engine().prefs.getBoolean(PREFERENCE, false) && granted(context)

    /** Not decided yet, or turned on while Android access is missing: Home offers it. */
    fun wanted(context: Context): Boolean {
        if (!available) return false
        val prefs = context.engine().prefs
        if (!prefs.contains(PREFERENCE)) return true
        return prefs.getBoolean(PREFERENCE, false) && !granted(context)
    }

    /** Records the choice; turning it on only takes effect once Android allows it. */
    fun choose(context: Context, on: Boolean) {
        context.engine().prefs.edit().putBoolean(PREFERENCE, on).apply()
    }

    fun duringCalls(context: Context) = context.engine().prefs.getBoolean(DURING_CALLS, false)

    private val recorded = MutableStateFlow(0)

    /** Changes each time an outcome is stored, so an open Settings page shows the latest one. */
    val records: StateFlow<Int> = recorded

    private fun record(context: Context, outcome: Outcome) {
        context.engine().prefs.edit().putString(LAST, "${System.currentTimeMillis()}|$outcome").apply()
        recorded.value++
    }

    fun last(context: Context): Pair<Long, Outcome>? =
        context.engine().prefs.getString(LAST, null)?.split('|')?.let { parts ->
            val at = parts.getOrNull(0)?.toLongOrNull() ?: return null
            val outcome = runCatching { Outcome.valueOf(parts[1]) }.getOrNull() ?: return null
            at to outcome
        }

    /** Unlocked, awake and past the lock screen: the only state this path ever acts in. */
    private fun inUse(context: Context) =
        context.unlocked() &&
            context.getSystemService(PowerManager::class.java).isInteractive &&
            !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** What keeps the challenge from opening over apps right now, or null when nothing does. */
    private fun blocker(context: Context): Outcome? =
        when {
            !context.engine().prefs.getBoolean(PREFERENCE, false) -> Outcome.NO_ACCESS
            !granted(context) -> Outcome.NO_ACCESS
            !context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() ->
                Outcome.NOTIFICATIONS
            context.channelOff() -> Outcome.CHANNEL
            // A call or voice/video chat stays in front, and the alert waits as a notification,
            // unless the person chose to have the challenge cover calls too.
            !duringCalls(context) &&
                context.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL ->
                Outcome.CALL
            else -> null
        }

    fun openIfAllowed(context: Context) {
        // Turned off or never chosen: stay silent and record nothing.
        if (!available || !context.engine().prefs.getBoolean(PREFERENCE, false)) return
        // Losing access while the alarm starts must never affect the alert or its audio.
        runCatching {
            // Locked or asleep: the full-screen notification owns the display, and the last
            // in-use record stays as it was. Display over other apps is enough on an unlocked
            // phone; full-screen notification access is often off for Play installs.
            if (!inUse(context)) return
            blocker(context)?.let { return record(context, it) }
            val asked = SystemClock.elapsedRealtime()
            // Debug builds can skip the direct start to exercise the assisted one.
            val skipDirect =
                BuildConfig.DEBUG && context.engine().prefs.getBoolean("debugSkipDirectOpen", false)
            if (!skipDirect) launch(context)
            // Some phones (Samsung among them) refuse an activity start from the background even
            // with Display over other apps. Android does allow it while the app shows a window
            // of its own, so if the challenge did not appear, briefly show an invisible,
            // untouchable overlay and ask once more.
            main.postDelayed(
                {
                    runCatching {
                        if (RingActivity.resumedAt >= asked) return@runCatching record(context, Outcome.OPENED)
                        if (!stillWanted(context)) return@runCatching
                        assist(context, asked)
                    }
                },
                CHECK_MS,
            )
        }
    }

    /** Rechecked before each delayed step: a call, the lock screen or a stop can arrive meanwhile. */
    private fun stillWanted(context: Context): Boolean {
        if (context.engine().data.value.ringing.isEmpty() || !inUse(context)) return false
        // Turned off meanwhile: stop quietly, as openIfAllowed does, without a stale record.
        if (!context.engine().prefs.getBoolean(PREFERENCE, false)) return false
        blocker(context)?.let {
            record(context, it)
            return false
        }
        return true
    }

    private fun launch(context: Context, assisted: Boolean = false) {
        // Open the normal alarm activity once. Not a user action: a video app in front must not
        // jump to picture-in-picture and float over the challenge.
        context.startActivity(
            RingActivity.intent(context, direct = true)
                .putExtra(RingActivity.ASSISTED, assisted)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        )
    }

    private fun assist(context: Context, asked: Long) {
        val wm = context.getSystemService(WindowManager::class.java)
        val view = View(context.applicationContext)
        val params =
            WindowManager.LayoutParams(
                    1,
                    1,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSPARENT,
                )
                .apply { gravity = Gravity.TOP or Gravity.START }
        val added = runCatching { wm.addView(view, params) }.isSuccess
        val remove = Runnable { if (added) runCatching { wm.removeView(view) } }
        // Give the window a frame to become visible before asking again.
        main.postDelayed(
            {
                // The direct start can still land while the helper window appears.
                if (RingActivity.resumedAt >= asked) {
                    remove.run()
                    runCatching { record(context, Outcome.OPENED) }
                    return@postDelayed
                }
                val retry = runCatching { stillWanted(context) }.getOrDefault(false)
                if (!retry) {
                    remove.run()
                    return@postDelayed
                }
                val retried = SystemClock.elapsedRealtime()
                // Debug builds can skip this start too, to exercise a manual open during the wait.
                val skip =
                    BuildConfig.DEBUG &&
                        context.engine().prefs.getBoolean("debugSkipAssistOpen", false)
                if (!skip) runCatching { launch(context, assisted = true) }
                main.postDelayed(
                    {
                        remove.run()
                        // Only the assisted start counts. Opening it from the notification during
                        // the wait means Android still refused both automatic starts.
                        runCatching {
                            record(
                                context,
                                if (RingActivity.assistResumedAt >= retried) Outcome.ASSISTED
                                else Outcome.BLOCKED,
                            )
                        }
                    },
                    ASSIST_MS,
                )
            },
            if (added) 150L else 0L,
        )
    }
}
