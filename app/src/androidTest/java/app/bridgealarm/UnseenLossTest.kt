package app.bridgealarm

import android.Manifest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Without the permission for notifications nobody can see that a group alarm is gone. */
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
}
