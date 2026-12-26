package app.bridgealarm

import android.app.Notification
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Group alarms leave the phone together with the sign-in, so the person must hear about it. */
class SignInEndTest : StandInGroups() {
    private fun notice() = notification(GroupNotices.SIGNED_OUT)

    private fun signInWithoutNotice() {
        signInWithAnAlarm()
        assertNull(notice())
    }

    @Test
    fun aSignInThatEndsIsAnnouncedAndExplained() {
        signInWithoutNotice()
        refusal = "session"
        sync()
        waitFor { groupAlarm() == null }
        val notice = checkNotNull(notice()) { "Nobody said that the group alarm is gone" }
        assertEquals("You’re signed out on this phone", notice.text(Notification.EXTRA_TITLE))
        assertEquals(
            "Group alarms won’t ring here until you sign in again. Your own alarms still ring.",
            notice.text(Notification.EXTRA_BIG_TEXT),
        )
        assertTrue("It waits longer than a holiday", notice.timeoutAfter > 14 * 86400000L)

        // Android often ends an app that nobody is looking at. The page explains it afterwards too.
        val restarted = GroupService(ui.activity.applicationContext)
        restarted.connection = standIn
        sync(restarted)
        assertEquals("session", restarted.state.value.issue)
        assertNotNull(notice())
        val a = ui.activity
        val ended = restarted.state.value
        ui.runOnUiThread {
            a.setContent {
                BridgeTheme {
                    Surface(Modifier.fillMaxSize(), color = colors.background) {
                        Column(
                            Modifier.safeDrawingPadding()
                                .verticalScroll(rememberScrollState())
                                .padding(18.dp),
                        ) {
                            AccountForm(a, ended, ServiceHealth(false))
                        }
                    }
                }
            }
        }
        ready("This session ended. Sign in again to receive group alarms.")
        ready("Sign in to Alarmoment")
        shot("signed-out")

        refusal = ""
        signIn()
        waitFor { groupAlarm()?.state == State.ARMED }
        assertNull("Signed in again", notice())
        val later = GroupService(ui.activity.applicationContext)
        later.connection = standIn
        sync(later)
        assertEquals("", later.state.value.issue)
    }

    @Test
    fun aRestartRepeatsTheAnnouncementUntilSomeoneHasSeenIt() {
        service.remind()
        assertNull("Nobody was signed in", notice())
        signInWithoutNotice()
        service.remind()
        assertNull("Still signed in", notice())
        refusal = "session"
        sync()
        // Android removes every notification when the phone restarts or the app is updated.
        manager.cancelAll()
        assertNull(notice())
        service.remind()
        assertNotNull(notice())
        service.dismiss()
        waitFor { notice() == null }
        service.remind()
        assertNull("Someone closed the message", notice())
    }

    @Test
    fun closingAnotherMessageLeavesTheAnnouncement() {
        signInWithAnAlarm()
        refusal = "slow"
        sync()
        assertEquals("slow", service.state.value.issue)
        // Someone closes that message while the phone asks again. This time the sign-in has ended.
        refusal = "session"
        hold = CountDownLatch(1)
        val asked = sent.size
        val over = CountDownLatch(1)
        service.refresh(scheduleChanged = true) { over.countDown() }
        waitFor { sent.size > asked }
        service.dismiss()
        hold.countDown()
        check(over.await(20, TimeUnit.SECONDS))
        sync()
        assertEquals("session", service.state.value.issue)
        assertNotNull("Nobody has read this one yet", notice())
        manager.cancelAll()
        service.remind()
        assertNotNull(notice())
    }

    @Test
    fun theAnnouncementIsInSpanishToo() {
        signInWithoutNotice()
        refusal = "session"
        inLanguage("es") { sync() }
        val notice = checkNotNull(notice())
        assertEquals("Se cerró tu sesión en este teléfono", notice.text(Notification.EXTRA_TITLE))
        assertEquals(
            "Las alarmas de grupo no sonarán aquí hasta que vuelvas a entrar. Las tuyas sí sonarán.",
            notice.text(Notification.EXTRA_BIG_TEXT),
        )
    }

    @Test
    fun signingOutOnPurposeIsNotAnnounced() {
        signInWithoutNotice()
        signOut()
        waitFor { groupAlarm() == null }
        assertNull(notice())
        // The service may also refuse something that a page asks for when nobody is signed in.
        service.mutate(groupAction("invitations", "muted" to true))
        waitFor { service.state.value.issue == "session" }
        assertNull(notice())
    }

    @Test
    fun aGroupThatIsGoneIsAnnouncedWithoutWordFromTheService() {
        signInWithoutNotice()
        // The service forgets its news after a week. This phone may have been off for longer.
        groups = emptyList()
        sync()
        waitFor { groupAlarm() == null }
        val notice = checkNotNull(notification(GroupNotices.GROUP))
        assertEquals("Alarm group updated", notice.text(Notification.EXTRA_TITLE))
        manager.cancel(GroupNotices.GROUP)
        sync()
        assertNull("Said once", notification(GroupNotices.GROUP))
    }

    @Test
    fun aGroupThatIsGoneIsAnnouncedAfterTheAlarmThatRings() {
        signInWithAnAlarm()
        val walk = walk()
        ring(walk)
        finish { engine.refresh(done = it) }
        waitFor { engine.data.value.ringing.isNotEmpty() }
        groups = emptyList()
        sync()
        assertNull("Nothing covers an alarm", notification(GroupNotices.GROUP))
        // Android often ends an app that nobody is looking at. The next one knows what is left to say.
        service.connection = { server ->
            object : GroupConnection(server, service.access) {
                override val pinned = true

                override fun send(body: JSONObject, token: String?): JSONObject =
                    throw IOException()
            }
        }
        engine.complete(walk.id)
        waitFor { engine.data.value.ringing.isEmpty() }
        settle()
        fun restarted() =
            GroupService(ui.activity.applicationContext).apply { connection = standIn }
        sync(restarted())
        assertNotNull(notification(GroupNotices.GROUP))
        manager.cancel(GroupNotices.GROUP)
        sync(restarted())
        assertNull("Said once", notification(GroupNotices.GROUP))
        service.connection = standIn
    }
}
