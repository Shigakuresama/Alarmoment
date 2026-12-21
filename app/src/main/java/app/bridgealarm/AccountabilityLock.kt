package app.bridgealarm

import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What was true when a strict accountability lock began. */
internal data class LockSnapshot(
    val active: Boolean = false,
    val alarmId: String = "",
    val checkId: String = "",
    val groupId: String = "",
    val startedWallMs: Long = 0L,
    val startedElapsedMs: Long = 0L,
    val bootCountAtStart: Int = 0,
    val hadOverlay: Boolean = false,
    val hadNotifications: Boolean = false,
    val hadExact: Boolean = false,
    // -1 = unknown. A phone that died at 0–2 % (or unknown battery) is not called a cheat.
    val lastBatteryPct: Int = -1,
    val ownerUid: String = "",
    val lockGen: Long = 0L,
    val lastBatteryBoot: Int = 0,
)

/** A cheat that a friend check-in still has to hear about from the service. */
internal data class PendingCheat(
    val groupId: String,
    val checkId: String,
    val reason: String,
    val ownerUid: String = "",
)

internal const val CHEAT_BANNER_MS = 7L * 86_400_000L

internal val cheatReasons =
    listOf(
        "reboot",
        "force_stop",
        "clock_tamper",
        "permission_revoked",
        "emergency_exit",
        "uninstall_reinstall",
    )

/**
 * Strict lock state lives in device-protected storage, so it is readable at LOCKED_BOOT_COMPLETED
 * before the first unlock. It holds only opaque ids, times and on/off facts. Never screen text.
 */
internal object AccountabilityLock {
    private const val FILE = "accountability_lock"
    private const val PENDING = "pendingReports"

    private val changed = MutableStateFlow(0)

    /** Changes whenever the lock or the cheat banner changes, so open screens redraw. */
    val changes: StateFlow<Int> = changed

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext
            .createDeviceProtectedStorageContext()
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun bootCount(context: Context): Int =
        runCatching {
                Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
            }
            .getOrDefault(0)

    fun batteryPct(context: Context): Int =
        runCatching {
                context
                    .getSystemService(BatteryManager::class.java)
                    .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }
            .getOrDefault(-1)
            .takeIf { it in 0..100 } ?: -1

    fun overlayAllowed(context: Context) =
        runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    fun notificationsAllowed(context: Context) =
        runCatching {
                context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
            }
            .getOrDefault(false)

    fun snapshot(context: Context): LockSnapshot {
        val p = prefs(context)
        return LockSnapshot(
            active = p.getBoolean("active", false),
            alarmId = p.getString("alarmId", "").orEmpty(),
            checkId = p.getString("checkId", "").orEmpty(),
            groupId = p.getString("groupId", "").orEmpty(),
            startedWallMs = p.getLong("startedWallMs", 0L),
            startedElapsedMs = p.getLong("startedElapsedMs", 0L),
            bootCountAtStart = p.getInt("bootCountAtStart", 0),
            hadOverlay = p.getBoolean("hadOverlay", false),
            hadNotifications = p.getBoolean("hadNotifications", false),
            hadExact = p.getBoolean("hadExact", false),
            lastBatteryPct = p.getInt("lastBatteryPct", -1),
            ownerUid = p.getString("ownerUid", "").orEmpty(),
            lockGen = p.getLong("lockGen", 0L),
            lastBatteryBoot = p.getInt("lastBatteryBoot", p.getInt("bootCountAtStart", 0)),
        )
    }

    fun isStrictLockActive(context: Context) =
        runCatching { prefs(context).getBoolean("active", false) }.getOrDefault(false)

    /**
     * Begin (or keep) the lock for [alarmId]. Starting it again for the same alarm keeps its
     * start. An overlapping alarm does not overwrite an earlier strict alarm that is still ringing.
     */
    @Synchronized
    fun start(
        context: Context,
        alarmId: String,
        checkId: String = "",
        groupId: String = "",
        ownerUid: String = "",
        activeRingingIds: Set<String> = emptySet(),
    ) {
        val current = snapshot(context)
        if (current.active && current.alarmId == alarmId) {
            // A friend check's ids may arrive after the ring started.
            if (checkId.isNotEmpty() && current.checkId.isEmpty())
                prefs(context).edit(commit = true) {
                    putString("checkId", checkId)
                    putString("groupId", groupId)
                    if (ownerUid.isNotEmpty()) putString("ownerUid", ownerUid)
                }
            return
        }
        if (current.active && current.alarmId in activeRingingIds) return
        val p = prefs(context)
        val gen = p.getLong("nextGen", 0L) + 1L
        val boot = bootCount(context)
        p.edit(commit = true) {
            putBoolean("active", true)
            putLong("nextGen", gen)
            putLong("lockGen", gen)
            putString("alarmId", alarmId)
            putString("checkId", checkId)
            putString("groupId", groupId)
            putString("ownerUid", ownerUid)
            putLong("startedWallMs", System.currentTimeMillis())
            putLong("startedElapsedMs", SystemClock.elapsedRealtime())
            putInt("bootCountAtStart", boot)
            putBoolean("hadOverlay", overlayAllowed(context))
            putBoolean("hadNotifications", notificationsAllowed(context))
            putBoolean("hadExact", context.exact())
            putInt("lastBatteryPct", batteryPct(context))
            putInt("lastBatteryBoot", boot)
        }
        changed.value++
    }

    /** Keep the last known battery level for the same boot, so charging after a flat-battery reboot never erases evidence. */
    @Synchronized
    fun noteBattery(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean("active", false)) return
        val boot = bootCount(context)
        if (boot != p.getInt("bootCountAtStart", -1)) return
        val pct = batteryPct(context)
        if (pct >= 0) p.edit {
            putInt("lastBatteryPct", pct)
            putInt("lastBatteryBoot", boot)
        }
    }

    /** Advance lock baseline after an exempt (flat/unknown battery) reboot so subsequent reboots are judged fairly. */
    @Synchronized
    fun acknowledgeExemptReboot(context: Context, expectedGen: Long, currentBootCount: Int) {
        val p = prefs(context)
        if (!p.getBoolean("active", false)) return
        if (p.getLong("lockGen", 0L) != expectedGen) return
        if (currentBootCount <= p.getInt("bootCountAtStart", -1)) return
        p.edit(commit = true) {
            putInt("bootCountAtStart", currentBootCount)
            putLong("startedWallMs", System.currentTimeMillis())
            putLong("startedElapsedMs", SystemClock.elapsedRealtime())
            putInt("lastBatteryPct", batteryPct(context))
            putInt("lastBatteryBoot", currentBootCount)
        }
    }

    /** End the lock fairly: solved, confirmed by the friend, or the friend timed out. */
    @Synchronized
    fun clear(context: Context, alarmId: String? = null, releaseDevicePolicy: Boolean = true) {
        val p = prefs(context)
        if (alarmId != null && p.getString("alarmId", "") != alarmId) return
        p.edit(commit = true) {
            for (key in
                listOf(
                    "active",
                    "alarmId",
                    "checkId",
                    "groupId",
                    "ownerUid",
                    "lockGen",
                    "startedWallMs",
                    "startedElapsedMs",
                    "bootCountAtStart",
                    "hadOverlay",
                    "hadNotifications",
                    "hadExact",
                    "lastBatteryPct",
                    "lastBatteryBoot",
                ))
                remove(key)
        }
        RingActivity.cancelLeaveRecheck()
        if (releaseDevicePolicy) DeviceOwnerLock.release(context)
        changed.value++
    }

    fun localCheatedUntil(context: Context) =
        runCatching { prefs(context).getLong("localCheatedUntil", 0L) }.getOrDefault(0L)

    fun serverCheatedUntil(context: Context) =
        runCatching { prefs(context).getLong("serverCheatedUntil", 0L) }.getOrDefault(0L)

    /** The service's value survives a reinstall or cleared data. Never let it shorten the banner. */
    fun rememberServer(context: Context, serverCheatedUntil: Long) {
        if (serverCheatedUntil <= 0L) return
        val p = prefs(context)
        if (serverCheatedUntil > p.getLong("serverCheatedUntil", 0L))
        {
            p.edit { putLong("serverCheatedUntil", serverCheatedUntil) }
            changed.value++
        }
    }

    fun effectiveCheatedUntil(context: Context, serverCheatedUntil: Long = 0L): Long =
        maxOf(localCheatedUntil(context), serverCheatedUntil(context), serverCheatedUntil)

    /**
     * Record a cheat: a 7-day banner from now (never shorter than one already showing), and the
     * lock ends. Returns the friend check-in that still has to be told, if there is one.
     */
    @Synchronized
    fun recordCheat(
        context: Context,
        reason: String,
        now: Long = System.currentTimeMillis(),
        expectedGen: Long? = null,
    ): PendingCheat? {
        val lock = snapshot(context)
        if (expectedGen != null && (!lock.active || lock.lockGen != expectedGen)) return null
        val p = prefs(context)
        val until = maxOf(p.getLong("localCheatedUntil", 0L), now + CHEAT_BANNER_MS)
        val report =
            if (lock.checkId.isNotEmpty() && lock.groupId.isNotEmpty() && reason in cheatReasons)
                PendingCheat(lock.groupId, lock.checkId, reason, lock.ownerUid)
            else null
        p.edit(commit = true) {
            putLong("localCheatedUntil", until)
            putString("lastCheatReason", reason)
            if (report != null)
                putStringSet(
                    PENDING,
                    p.getStringSet(PENDING, emptySet()).orEmpty().filterNot {
                        it.split('|').getOrNull(1) == report.checkId
                    }.toSet() + encode(report),
                )
        }
        clear(context)
        return report
    }

    private fun encode(r: PendingCheat) = "${r.groupId}|${r.checkId}|${r.reason}|${r.ownerUid}"

    fun pendingReports(context: Context): List<PendingCheat> =
        runCatching { prefs(context).getStringSet(PENDING, emptySet()).orEmpty() }
            .getOrDefault(emptySet())
            .mapNotNull { raw ->
                val parts = raw.split('|')
                if (parts.size !in 3..4 || parts[2] !in cheatReasons) null
                else PendingCheat(parts[0], parts[1], parts[2], parts.getOrNull(3).orEmpty())
            }

    /** The service has the report, or the check-in no longer exists. */
    @Synchronized
    fun reported(context: Context, checkId: String) {
        val p = prefs(context)
        p.edit(commit = true) {
            putStringSet(
                PENDING,
                p.getStringSet(PENDING, emptySet()).orEmpty().filterNot {
                    it.split('|').getOrNull(1) == checkId
                }.toSet(),
            )
            putString("lastReportedCheckId", checkId)
        }
    }
}
