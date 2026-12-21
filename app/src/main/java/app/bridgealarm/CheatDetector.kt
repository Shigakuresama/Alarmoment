package app.bridgealarm

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlin.math.abs

/** What the phone looks like now, compared with the [LockSnapshot] taken when the lock began. */
internal data class DeviceSnapshot(
    val wallMs: Long,
    val elapsedMs: Long,
    val bootCount: Int,
    val overlay: Boolean,
    val notifications: Boolean,
    val exact: Boolean,
    /** The person force-stopped Alarmoment after the lock began. */
    val userStopped: Boolean = false,
)

/**
 * Strict accountability cheats. Each one is detected on the phone itself, so it counts even
 * offline; a friend check-in also reports it to the service once the phone is back online.
 */
internal object CheatDetector {
    const val CLOCK_TOLERANCE_MS = 120_000L

    /** One of [cheatReasons] (never emergency_exit or uninstall_reinstall here), or null. */
    fun evaluate(snapshot: LockSnapshot, current: DeviceSnapshot): String? {
        if (!snapshot.active) return null
        // 1. Switched off or restarted while locked. A flat or unknown battery is not a cheat.
        if (current.bootCount > snapshot.bootCountAtStart)
            return if (snapshot.lastBatteryPct in 0..2 || snapshot.lastBatteryPct < 0) null
            else "reboot"
        // 2. Force stop.
        if (current.userStopped) return "force_stop"
        // 3. The wall clock moved against the time since the lock began (same boot only).
        if (current.bootCount == snapshot.bootCountAtStart && snapshot.startedElapsedMs > 0) {
            val wall = current.wallMs - snapshot.startedWallMs
            val elapsed = current.elapsedMs - snapshot.startedElapsedMs
            if (elapsed >= 0 && abs(wall - elapsed) > CLOCK_TOLERANCE_MS) return "clock_tamper"
        }
        // 4. Access the lock relies on was taken away while it was on.
        if (
            (snapshot.hadOverlay && !current.overlay) ||
                (snapshot.hadNotifications && !current.notifications) ||
                (snapshot.hadExact && !current.exact)
        )
            return "permission_revoked"
        return null
    }

    /** True when Android recorded a force stop of this app after [since]. */
    fun userStoppedSince(context: Context, since: Long): Boolean {
        if (Build.VERSION.SDK_INT < 30 || since <= 0L) return false
        return runCatching {
                context
                    .getSystemService(ActivityManager::class.java)
                    .getHistoricalProcessExitReasons(context.packageName, 0, 5)
                    .any { info ->
                        // Only treat an explicit AMS force-stop record as cheating. Recents removal
                        // and user-profile stops are ambiguous and must not cause a false penalty.
                        val desc = info.description.orEmpty().lowercase()
                        val update = "update" in desc || "install" in desc || "replace" in desc
                        val forceStop =
                            info.reason == ApplicationExitInfo.REASON_USER_REQUESTED &&
                                ("force" in desc || "stop" in desc)
                        forceStop && !update && info.timestamp > since
                    }
            }
            .getOrDefault(false)
    }

    fun device(context: Context, since: Long = 0L) =
        DeviceSnapshot(
            wallMs = System.currentTimeMillis(),
            elapsedMs = SystemClock.elapsedRealtime(),
            bootCount = AccountabilityLock.bootCount(context),
            overlay = AccountabilityLock.overlayAllowed(context),
            notifications = AccountabilityLock.notificationsAllowed(context),
            exact = context.exact(),
            userStopped = userStoppedSince(context, since),
        )

    /** Evaluate the lock now. Never throws: this runs at boot, before the first unlock. */
    fun check(context: Context, includeExits: Boolean = false): String? =
        runCatching {
                val lock = AccountabilityLock.snapshot(context)
                if (!lock.active) return@runCatching null
                val current = device(context, if (includeExits) lock.startedWallMs else 0L)
                val reason = evaluate(lock, current)
                if (reason == null) {
                    if (current.bootCount > lock.bootCountAtStart)
                        AccountabilityLock.acknowledgeExemptReboot(
                            context,
                            lock.lockGen,
                            current.bootCount,
                        )
                    return@runCatching null
                }
                caught(context, reason, expectedGen = lock.lockGen)
                reason
            }
            .onFailure { Log.w("Alarmoment", "Accountability check failed") }
            .getOrNull()

    /** Record [reason] locally and pass a friend check-in's report on when the phone can. */
    fun caught(context: Context, reason: String, expectedGen: Long? = null) {
        val report = AccountabilityLock.recordCheat(context, reason, expectedGen = expectedGen)
        if (report != null && context.unlocked())
            runCatching { context.groups().refresh() }
    }

    fun onBoot(context: Context) = check(context)

    fun onTimeChanged(context: Context) = check(context)

    /** App start: the only moment a force stop can be seen, since it ends every process. */
    fun checkOnStart(context: Context) = check(context, includeExits = true)
}
