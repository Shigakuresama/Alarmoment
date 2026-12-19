package app.bridgealarm

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import android.provider.Settings

/** The standard full-screen notification always owns locked and sleeping displays. */
internal object AlarmDisplay {
    const val PREFERENCE = "openAlarmOverApps"

    // Only builds declaring Android's special access can offer the extra unlocked-screen option.
    const val available = BuildConfig.ALARM_OVER_APPS

    fun granted(context: Context) =
        available && runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    /**
     * Opening over other apps is on by default once Android allows Display over other apps,
     * like other alarm clocks. Only an explicit choice in Alarm setup turns it off.
     */
    fun enabled(context: Context) =
        available && context.engine().prefs.getBoolean(PREFERENCE, true) && granted(context)

    /** Android access is missing and the person has not turned the takeover off. */
    fun wanted(context: Context) =
        available && context.engine().prefs.getBoolean(PREFERENCE, true) && !granted(context)

    fun openIfAllowed(context: Context) {
        if (!enabled(context)) return
        // Losing access while the alarm starts must never affect the alert or its audio.
        runCatching {
            // Display over other apps is enough on an unlocked phone. Full-screen notification
            // access only matters on the lock screen and is often off for Play installs.
            if (!context.unlocked() || !granted(context)) return
            if (
                !context
                    .getSystemService(NotificationManager::class.java)
                    .areNotificationsEnabled() || context.channelOff()
            )
                return
            if (
                !context.getSystemService(PowerManager::class.java).isInteractive ||
                    context.getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
                    context.getSystemService(AudioManager::class.java).mode !=
                        AudioManager.MODE_NORMAL
            )
                return
            // Open the normal alarm activity once. Never create a window over another app.
            // Not a user action: a video app in front must not jump to picture-in-picture
            // and float over the challenge.
            context.startActivity(
                RingActivity.intent(context, direct = true)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            )
        }
    }
}
