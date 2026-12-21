package app.bridgealarm

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.edit

/**
 * Optional Accountability Guard. It does nothing unless the person opted in and a strict
 * accountability lock is ringing. It reads only short labels of the window in front to tell a
 * power menu or an uninstall page apart, keeps nothing, logs nothing and sends nothing anywhere.
 * Emergency calls are always allowed.
 */
class AccountabilityGuardService : AccessibilityService() {
    companion object {
        private const val COOLDOWN_MS = 350L
        private const val MAX_NODES = 60
        private const val MAX_DEPTH = 6
        private const val OPT_IN = "guardOptIn"

        private fun prefs(context: Context) =
            context.applicationContext
                .createDeviceProtectedStorageContext()
                .getSharedPreferences("accountability_guard", Context.MODE_PRIVATE)

        fun optedIn(context: Context) =
            runCatching { prefs(context).getBoolean(OPT_IN, false) }.getOrDefault(false)

        fun setOptIn(context: Context, on: Boolean) {
            prefs(context).edit { putBoolean(OPT_IN, on) }
        }

        /** True when Android has the service turned on in Accessibility settings. */
        fun isEnabled(context: Context): Boolean {
            val mine = ComponentName(context, AccountabilityGuardService::class.java)
            val enabled =
                runCatching {
                        Settings.Secure.getString(
                            context.contentResolver,
                            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        )
                    }
                    .getOrNull()
                    .orEmpty()
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == mine }
        }
    }

    private var lastAction = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !BuildConfig.STRICT_DEVICE_GUARD) return
        if (!optedIn(this) || !AccountabilityLock.isStrictLockActive(this)) return
        val type = event.eventType
        if (
            type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        )
            return
        val now = SystemClock.elapsedRealtime()
        if (now - lastAction < COOLDOWN_MS) return
        // The dialer opened from the check-in, or another purposeful exit.
        if (now < RingActivity.leaveAllowedUntil) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == packageName) return
        val texts = buildList {
            event.text?.forEach { add(it.toString()) }
            addAll(labels())
        }
        val action =
            GuardWindowClassifier.classify(pkg, event.className?.toString().orEmpty(), texts, packageName)
        when (action) {
            GuardAction.ALLOW -> return
            GuardAction.DISMISS_POWER_MENU,
            GuardAction.DISMISS_EVASION_SETTINGS -> {
                lastAction = now
                performGlobalAction(GLOBAL_ACTION_BACK)
                AlarmDisplay.reopenStrictLock(this)
            }
            GuardAction.REOPEN_LOCK -> {
                // Only the window change itself: a content change in another app is not a move.
                if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
                lastAction = now
                AlarmDisplay.reopenStrictLock(this)
            }
        }
    }

    /** A shallow, bounded read of the labels on screen. Never stored or sent. */
    private fun labels(): List<String> {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return emptyList()
        val out = ArrayList<String>()
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var seen = 0
        while (queue.isNotEmpty()) {
            val (node, depth) = queue.removeFirst()
            if (seen++ < MAX_NODES) {
                runCatching {
                    node.text?.let { out.add(it.toString()) }
                    node.contentDescription?.let { out.add(it.toString()) }
                    if (depth < MAX_DEPTH)
                        for (i in 0 until node.childCount) {
                            val child = node.getChild(i) ?: continue
                            queue.add(child to depth + 1)
                        }
                }
            }
            release(node)
        }
        return out
    }

    private fun release(node: AccessibilityNodeInfo) {
        // Android 13 recycles nodes itself.
        if (Build.VERSION.SDK_INT < 33)
            runCatching {
                @Suppress("DEPRECATION")
                node.recycle()
            }
    }

    override fun onInterrupt() = Unit
}
