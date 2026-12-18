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
     * Returns whether the person opted in and Android still allows it. Revoked access also
     * withdraws the opt-in, so granting it again later never resumes takeovers silently.
     */
    fun optedIn(context: Context): Boolean {
        val prefs = context.engine().prefs
        if (!available || !prefs.getBoolean(PREFERENCE, false)) return false
        if (granted(context)) return true
        prefs.edit().remove(PREFERENCE).apply()
        return false
    }

    fun openIfAllowed(context: Context) {
        if (!optedIn(context)) return
        // Losing access while the alarm starts must never affect the alert or its audio.
        runCatching {
            if (!context.unlocked() || !granted(context) || !context.full()) return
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
            context.startActivity(RingActivity.intent(context, direct = true))
        }
    }
}
