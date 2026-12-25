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
import androidx.core.content.edit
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

    // Lazy, so the pure update rule can be unit-tested off the device.
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private const val CHECK_MS = 1500L
    private const val ASSIST_MS = 3000L

    // Only builds declaring Android's special access can offer the extra unlocked-screen option.
    const val available = BuildConfig.ALARM_OVER_APPS

    fun granted(context: Context) =
        available && runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    /** Set once this install has applied the update rule in [settle]. */
    internal const val SETTLED = "openAlarmOverAppsSettled"

    /** The version that last settled the choice. Installs older than 0.5.10 never stored it. */
    internal const val SEEN_VERSION = "overAppsSeenVersion"

    /**
     * Keeps alarms opening over other apps for people who had that before updating. Builds made
     * during 0.5.7 development (version 18) read an unset choice as on; the 0.5.7 release made it
     * off until chosen, so updating turned it off without anyone choosing. The published 0.5.6
     * preview (17) already read unset as off and kept only an explicit on, which is stored and
     * wins here. So the first run of 0.5.10 or later after an update from 0.5.9 or earlier
     * (version 20 or lower, which never stored [SEEN_VERSION], so it reads 0) records on only
     * when everything below holds:
     * - no choice is stored. Since 0.5.7, Continue on the setup page and turning on bubbles
     *   there both store off, so anyone who went through that page, bubble users included,
     *   keeps their off;
     * - setup was finished;
     * - Android already allows Display over other apps; without it the option never applied;
     * - bubble reminders are not showing on the phone screen. The Bubble reminders screen grants
     *   the same access without storing a choice, so a bubbles-only person never gets alarms
     *   over apps from an update.
     * Blind spot: access granted only for bubbles outside setup, with phone-screen bubbles
     * turned off again before updating, looks the same as an earlier on and gets it on.
     * Fresh installs and updates from 0.5.10 or later never turn it on: it stays undecided.
     */
    internal fun settle(
        stored: Boolean?,
        updated: Boolean,
        setupDone: Boolean,
        granted: Boolean,
        bubblesOutside: Boolean,
        priorVersionCode: Int,
    ): Boolean? =
        stored
            ?: if (updated && setupDone && granted && !bubblesOutside && priorVersionCode in 0..17)
                true
            else null

    private fun stored(prefs: android.content.SharedPreferences): Boolean? =
        if (prefs.contains(PREFERENCE)) prefs.getBoolean(PREFERENCE, false) else null

    private fun updatedInPlace(context: Context) =
        runCatching {
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                info.lastUpdateTime > info.firstInstallTime
            }
            .getOrDefault(false)

    /**
     * The person's choice: true on, false off, null not decided yet. The first call after
     * installing or updating applies [settle] once, so an alarm that rings before the app is
     * opened already sees the settled value.
     */
    internal fun choice(context: Context): Boolean? {
        val prefs = context.engine().prefs
        if (!prefs.contains(SETTLED)) settleOnce(context, updatedInPlace(context))
        return stored(prefs)
    }

    /** Applies [settle] once. [updated] is a parameter so tests can stand in for an update. */
    internal fun settleOnce(context: Context, updated: Boolean) {
        val prefs = context.engine().prefs
        // Bubble settings live in credential storage, which is unreadable before the first
        // unlock after a reboot. Settle on a later call rather than guess; the screen is locked
        // then, so this path doesn't act anyway.
        if (!context.unlocked()) return
        val bubblesOutside =
            runCatching {
                    context
                        .getSharedPreferences("gentle_reminders", Context.MODE_PRIVATE)
                        .getBoolean("outside", false)
                }
                .getOrElse { return }
        val settled =
            settle(
                stored = stored(prefs),
                updated = updated,
                setupDone = prefs.getBoolean(SETUP_DONE, false),
                granted = granted(context),
                bubblesOutside = bubblesOutside,
                priorVersionCode = prefs.getInt(SEEN_VERSION, 0),
            )
        prefs.edit {
            settled?.let { putBoolean(PREFERENCE, it) }
            putBoolean(SETTLED, true)
            putInt(SEEN_VERSION, BuildConfig.VERSION_CODE)
        }
    }

    /**
     * Opening over other apps stays off until the person turns it on. Android access granted
     * for another reason, such as bubble reminders, never turns it on by itself.
     */
    fun enabled(context: Context) = available && choice(context) == true && granted(context)

    /** Not decided yet: setup and Home may offer it, and leaving setup records off. */
    fun undecided(context: Context) = available && choice(context) == null

    /** Not decided yet, or turned on while Android access is missing: Home offers it. */
    fun wanted(context: Context): Boolean {
        if (!available) return false
        return when (choice(context)) {
            null -> true
            true -> !granted(context)
            false -> false
        }
    }

    /** Records the choice; turning it on only takes effect once Android allows it. */
    fun choose(context: Context, on: Boolean) {
        context.engine().prefs.edit { putBoolean(PREFERENCE, on) }
    }

    fun duringCalls(context: Context) = context.engine().prefs.getBoolean(DURING_CALLS, false)

    private val recorded = MutableStateFlow(0)

    /** Changes each time an outcome is stored, so an open Settings page shows the latest one. */
    val records: StateFlow<Int> = recorded

    /** The alarm this attempt is for, or null for a sound test or wake-up check. */
    private fun target(context: Context): Pair<String, Long>? =
        context.engine().data.value.ringing.firstOrNull()?.takeIf { it.tracked }?.let {
            it.id to it.fire
        }

    private fun record(context: Context, outcome: Outcome, target: Pair<String, Long>?) {
        context.engine().noteDelivery(listOfNotNull(target)) {
            it.copy(displayOutcome = outcome.name)
        }
        context.engine().prefs.edit { putString(LAST, "${System.currentTimeMillis()}|$outcome") }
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
            choice(context) != true -> Outcome.NO_ACCESS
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
        if (!available || choice(context) != true) return
        // Losing access while the alarm starts must never affect the alert or its audio.
        runCatching {
            // Locked or asleep: the full-screen notification owns the display, and the last
            // in-use record stays as it was. Display over other apps is enough on an unlocked
            // phone; full-screen notification access is often off for Play installs.
            if (!inUse(context)) return
            // A later alarm can start ringing before this attempt ends. Keep the one it is for.
            val target = target(context)
            blocker(context)?.let { return record(context, it, target) }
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
                        if (RingActivity.resumedAt >= asked) {
                            return@runCatching record(context, Outcome.OPENED, target)
                        }
                        if (!stillWanted(context, target)) return@runCatching
                        assist(context, asked, target)
                    }
                },
                CHECK_MS,
            )
        }
    }

    /** Rechecked before each delayed step: a call, the lock screen or a stop can arrive meanwhile. */
    private fun stillWanted(context: Context, target: Pair<String, Long>?): Boolean {
        if (context.engine().data.value.ringing.isEmpty() || !inUse(context)) return false
        // Turned off meanwhile: stop quietly, as openIfAllowed does, without a stale record.
        if (choice(context) != true) return false
        blocker(context)?.let {
            record(context, it, target)
            return false
        }
        return true
    }

    /**
     * An alarm opened its Spotify link in front of the challenge. Android lets the app that just
     * opened it come back. [direct] says how the challenge was opened before.
     */
    fun backFromSpotify(context: Context, direct: Boolean) {
        runCatching { launch(context, direct = direct) }
    }

    private fun launch(context: Context, assisted: Boolean = false, direct: Boolean = true) {
        // Open the normal alarm activity once. Not a user action: a video app in front must not
        // jump to picture-in-picture and float over the challenge.
        // Log a refused start and rethrow it, so callers keep handling it as before.
        try {
            context.startActivity(
                RingActivity.intent(context, direct)
                    .putExtra(RingActivity.ASSISTED, assisted)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            )
        } catch (e: RuntimeException) {
            android.util.Log.w("Alarmoment", "Full screen did not open " + e.javaClass.simpleName)
            throw e
        }
    }

    private fun assist(context: Context, asked: Long, target: Pair<String, Long>?) {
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
                    runCatching { record(context, Outcome.OPENED, target) }
                    return@postDelayed
                }
                val retry = runCatching { stillWanted(context, target) }.getOrDefault(false)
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
                                target,
                            )
                        }
                    },
                    ASSIST_MS,
                )
            },
            if (added) 150L else 0L,
        )
    }

    /** Strict accountability: bring the challenge back after it left the screen. */
    fun reopenStrictLock(context: Context) {
        val app = context.applicationContext
        main.postDelayed(
            {
                runCatching {
                    val calling =
                        app.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL
                    if (
                        AccountabilityLock.isStrictLockActive(app) &&
                            app.engine().data.value.ringing.isNotEmpty() &&
                            inUse(app) &&
                            !calling &&
                            SystemClock.elapsedRealtime() >= RingActivity.leaveAllowedUntil
                    )
                        launch(app)
                }
            },
            400L,
        )
    }
}
