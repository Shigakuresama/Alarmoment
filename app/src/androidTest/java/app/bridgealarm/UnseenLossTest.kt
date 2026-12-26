package app.bridgealarm

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Android can keep every notification from people, or only those about groups. */
class UnseenLossTest : StandInGroups() {
    @Test
    fun aLossIsAnnouncedOnceNotificationsAreAllowed() {
        // The script has taken the permission away. Granting it does not end the app.
        assertFalse(manager.areNotificationsEnabled())
        signInWithAnAlarm()
        groups = emptyList()
        sync()
        waitFor { groupAlarm() == null }
        assertQuiet("Asking the service again changes nothing") {}
        InstrumentationRegistry.getInstrumentation()
            .uiAutomation
            .grantRuntimePermission(ui.activity.packageName, Manifest.permission.POST_NOTIFICATIONS)
        waitFor { manager.areNotificationsEnabled() }
        sync()
        assertNotNull("Nobody has seen it yet", notification(GroupNotices.LOST))
        manager.cancel(GroupNotices.LOST)
        sync()
        assertNull("Said once", notification(GroupNotices.LOST))
    }

    @Test
    fun aLossIsNotSaidWhileItsChannelIsOff() {
        // An app may switch its own channel off, but only a person can switch it on again. So
        // this is the last test on its phone.
        val off = NotificationManager.IMPORTANCE_NONE
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Alarm groups", off))
        assertEquals(off, manager.getNotificationChannel(CHANNEL).importance)
        assertTrue(manager.areNotificationsEnabled())
        assertFalse("Nobody can see it", GroupNotices.lost(ui.activity))
        assertNull(notification(GroupNotices.LOST))
    }

    companion object {
        private const val CHANNEL = "group_updates"
    }
}
