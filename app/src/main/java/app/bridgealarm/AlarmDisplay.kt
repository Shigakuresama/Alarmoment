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

/** The standard full-screen notification always owns locked and sleeping displays. */
internal object AlarmDisplay {
    const val PREFERENCE = "openAlarmOverApps"
    /** "epoch millis|outcome" of the last unlocked-screen attempt, shown in Settings. */
    const val LAST = "overAppsLast"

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

    private fun record(context: Context, outcome: Outcome) {
        context.engine().prefs.edit().putString(LAST, "${System.currentTimeMillis()}|$outcome").apply()
    }

    fun last(context: Context): Pair<Long, Outcome>? =
        context.engine().prefs.getString(LAST, null)?.split('|')?.let { parts ->
            val at = parts.getOrNull(0)?.toLongOrNull() ?: return null
            val outcome = runCatching { Outcome.valueOf(parts[1]) }.getOrNull() ?: return null
            at to outcome
        }

    fun openIfAllowed(context: Context) {
        if (!enabled(context)) return
        // Losing access while the alarm starts must never affect the alert or its audio.
        runCatching {
            // Display over other apps is enough on an unlocked phone. Full-screen notification
            // access only matters on the lock screen and is often off for Play installs.
            if (!context.unlocked()) return
            if (!granted(context)) return record(context, Outcome.NO_ACCESS)
            if (!context.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
                return record(context, Outcome.NOTIFICATIONS)
            if (context.channelOff()) return record(context, Outcome.CHANNEL)
            // Locked or asleep: the full-screen notification owns the display.
            if (
                !context.getSystemService(PowerManager::class.java).isInteractive ||
                    context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
            )
                return
            // A call stays in front; the alert waits as a notification.
            if (context.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL)
                return record(context, Outcome.CALL)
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
                        if (context.engine().data.value.ringing.isEmpty()) return@runCatching
                        assist(context, asked)
                    }
                },
                CHECK_MS,
            )
        }
    }

    private fun launch(context: Context) {
        // Open the normal alarm activity once. Not a user action: a video app in front must not
        // jump to picture-in-picture and float over the challenge.
        context.startActivity(
            RingActivity.intent(context, direct = true)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        )
    }

    private fun assist(context: Context, asked: Long) {
        if (!granted(context)) return record(context, Outcome.BLOCKED)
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
                runCatching { if (context.engine().data.value.ringing.isNotEmpty()) launch(context) }
                main.postDelayed(
                    {
                        remove.run()
                        record(
                            context,
                            if (RingActivity.resumedAt >= asked) Outcome.ASSISTED else Outcome.BLOCKED,
                        )
                    },
                    ASSIST_MS,
                )
            },
            if (added) 150L else 0L,
        )
    }
}
