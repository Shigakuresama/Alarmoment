package app.bridgealarm

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.UserManager

/**
 * Optional Device-Owner receiver included only in debug and standalone demo APKs, never in the
 * Google Play release bundle. Provisioned once via ADB / Wireless Debugging without Shizuku.
 */
class AccountabilityAdminReceiver : DeviceAdminReceiver()

/**
 * Native Android Device-Owner lock mode (stronger than Shizuku and survives reboots) plus
 * Play-safe ADB / Wireless Debugging reliability commands usable on every build.
 */
internal object DeviceOwnerLock {
    val supported: Boolean
        get() = BuildConfig.STRICT_DEVICE_GUARD

    fun component(context: Context) =
        ComponentName(context.applicationContext, AccountabilityAdminReceiver::class.java)

    fun isDeviceOwner(context: Context): Boolean =
        supported &&
            runCatching {
                    context
                        .getSystemService(DevicePolicyManager::class.java)
                        .isDeviceOwnerApp(context.packageName)
                }
                .getOrDefault(false)

    fun setupCommand(packageName: String) =
        "adb shell dpm set-device-owner $packageName/app.bridgealarm.AccountabilityAdminReceiver"

    fun reliabilityCommands(packageName: String): List<String> =
        listOf(
            "adb shell dumpsys deviceidle whitelist +$packageName",
            "adb shell appops set $packageName SYSTEM_ALERT_WINDOW allow",
            "adb shell appops set $packageName USE_FULL_SCREEN_INTENT allow",
            "adb shell appops set $packageName SCHEDULE_EXACT_ALARM allow",
            "adb shell appops set $packageName RUN_ANY_IN_BACKGROUND allow",
        )

    fun engage(activity: Activity) {
        if (!isDeviceOwner(activity)) return
        runCatching {
            val dpm = activity.getSystemService(DevicePolicyManager::class.java)
            val admin = component(activity)
            dpm.setLockTaskPackages(admin, arrayOf(activity.packageName))
            // Keep keyguard enabled so Android preserves the lock screen and emergency-call path.
            dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD)
            dpm.setUninstallBlocked(admin, activity.packageName, true)
            dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
            activity.startLockTask()
        }
    }

    /** Temporarily allow only the resolved dialer package while keeping strict alarm policies on. */
    fun allowDialerTemporarily(activity: Activity, dialerPackage: String?) {
        if (!isDeviceOwner(activity) || dialerPackage.isNullOrBlank()) return
        runCatching {
            val dpm = activity.getSystemService(DevicePolicyManager::class.java)
            dpm.setLockTaskPackages(
                component(activity),
                arrayOf(activity.packageName, dialerPackage),
            )
        }
    }

    /** Tighten lock-task packages back to Alarmoment only after returning from the dialer. */
    fun restoreAlarmOnly(activity: Activity) {
        if (!isDeviceOwner(activity)) return
        runCatching {
            val dpm = activity.getSystemService(DevicePolicyManager::class.java)
            dpm.setLockTaskPackages(component(activity), arrayOf(activity.packageName))
        }
    }

    fun release(context: Context, activity: Activity? = null) {
        if (!isDeviceOwner(context)) return
        runCatching {
            activity?.let { runCatching { it.stopLockTask() } }
            val dpm = context.getSystemService(DevicePolicyManager::class.java)
            val admin = component(context)
            dpm.setUninstallBlocked(admin, context.packageName, false)
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
            dpm.setLockTaskPackages(admin, emptyArray())
        }
    }

    fun clearDeviceOwner(context: Context): Boolean {
        if (!isDeviceOwner(context) || AccountabilityLock.isStrictLockActive(context)) return false
        return runCatching {
                release(context)
                val dpm = context.getSystemService(DevicePolicyManager::class.java)
                @Suppress("DEPRECATION") dpm.clearDeviceOwnerApp(context.packageName)
                true
            }
            .getOrDefault(false)
    }
}
