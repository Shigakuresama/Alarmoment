package app.bridgealarm

import android.app.Notification
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** The service keeps its news for a week, and it sends all of it to a phone that signs in. */
class OldNoticesTest : StandInGroups() {
    private fun title() = notification(GroupNotices.GROUP)?.text(Notification.EXTRA_TITLE)

    /** The connection breaks right after the service has signed this phone in. */
    private fun signInHalfway() {
        answers = 1
        finish { done ->
            service.signIn(ORIGIN, "sam", "Synthetic example only", register = false) { done() }
        }
        assertTrue(service.state.value.offline)
        answers = Int.MAX_VALUE
    }

    @Test
    fun signingInRepeatsNothingOld() {
        notices = listOf(news("invitation", 3), news("add", 4))
        signInWithAnAlarm()
        assertNull("They joined that group long ago", title())
        notices = notices + news("edit", 5)
        sync()
        assertEquals("Alarm group updated", title())
    }

    @Test
    fun anOpenInvitationIsAnnouncedAfterSigningIn() {
        groups = groups + otherGroup(joined = false)
        notices = listOf(news("invitation", 3, OTHER), news("add", 4))
        signInWithAnAlarm()
        assertEquals("Alarm group invitation", title())
        manager.cancelAll()
        sync(restarted())
        assertNull("Said once", title())
    }

    @Test
    fun aSignInThatBreaksOffRepeatsNothingOld() {
        notices = listOf(news("invitation", 3), news("add", 4))
        signInHalfway()
        sync(restarted())
        assertNull("They joined that group long ago", title())
    }

    @Test
    fun aSignInThatBreaksOffDoesNotHideAnOpenInvitation() {
        groups = groups + otherGroup(joined = false)
        notices = listOf(news("invitation", 3, OTHER), news("add", 4))
        signInHalfway()
        assertNull("Too early for this test", title())
        sync(restarted())
        assertEquals("Alarm group invitation", title())
    }

    @Test
    fun anInvitationThatIsAnsweredFirstIsNotAnnounced() {
        signInWithAnAlarm()
        // The page shows the invitation, but the connection breaks before the visit is over: the
        // phone can't confirm the new time of its alarm.
        val moved = JSONObject(groups.single().toString().replace("run", "swim")).put("rev", 3)
        groups = listOf(moved, otherGroup(joined = false))
        notices = listOf(news("invitation", 1, OTHER))
        answers = 1
        sync()
        assertEquals(1, service.state.value.view?.pending())
        assertNull("Too early for this test", title())
        answers = Int.MAX_VALUE
        groups = listOf(moved, otherGroup(joined = true))
        val invitation = checkNotNull(service.state.value.view?.group(OTHER))
        finish { done -> service.mutate(invitation.action("join")) { done() } }
        assertEquals(0, service.state.value.view?.pending())
        assertNull("They have just joined", title())
    }
}
