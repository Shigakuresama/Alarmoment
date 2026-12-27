package app.bridgealarm

import android.app.Notification
import java.util.concurrent.CountDownLatch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** A group alarm that will not ring any more is announced, whoever or whatever took it away. */
class LostGroupTest : StandInGroups() {
    private fun notice() = notification(GroupNotices.LOST)

    private fun signInWithoutNotice() {
        signInWithAnAlarm()
        assertNull(notice())
    }

    /** The same groups after someone has taken out what rings. */
    private fun withoutAlarms() =
        groups.map { group ->
            JSONObject(group.toString()).put("alarms", JSONArray()).put("events", JSONArray())
        }

    @Test
    fun aGroupThatIsGoneIsAnnouncedWithoutWordFromTheService() {
        signInWithoutNotice()
        // The service forgets its news after a week. This phone may have been off for longer.
        groups = emptyList()
        sync()
        waitFor { groupAlarm() == null }
        val notice = checkNotNull(notice()) { "Nobody said that the group alarm is gone" }
        assertEquals("A group or one of its alarms is gone", notice.text(Notification.EXTRA_TITLE))
        assertEquals(
            "It won’t ring on this phone any more. Open Groups to see what is left.",
            notice.text(Notification.EXTRA_BIG_TEXT),
        )
        assertTrue("It waits longer than a holiday", notice.timeoutAfter > 14 * 86400000L)
        manager.cancel(GroupNotices.LOST)
        sync()
        assertNull("Said once", notice())
    }

    @Test
    fun theAnnouncementIsInSpanishToo() {
        signInWithoutNotice()
        groups = emptyList()
        inLanguage("es") { sync() }
        val notice = checkNotNull(notice())
        assertEquals(
            "Un grupo o una de sus alarmas ya no está",
            notice.text(Notification.EXTRA_TITLE),
        )
        assertEquals(
            "Ya no sonará en este teléfono. Abre Grupos para ver lo que queda.",
            notice.text(Notification.EXTRA_BIG_TEXT),
        )
    }

    @Test
    fun theServicesWordOfTheSameLossIsNotRepeated() {
        signInWithoutNotice()
        groups = emptyList()
        notices = listOf(news("ended", 1))
        sync()
        assertNotNull(notice())
        assertNull("One loss, one message", notification(GroupNotices.GROUP))
        manager.cancelAll()
        notices = listOf(news("ended", 1), news("expired", 2))
        sync()
        assertNotNull("Something else happened", notification(GroupNotices.GROUP))
        assertNull(notice())
    }

    @Test
    fun itWaitsForTheAlarmThatRingsAndForNobodyElse() {
        signInWithoutNotice()
        val walk = walk()
        ring(walk)
        finish { engine.refresh(done = it) }
        waitFor { engine.data.value.ringing.isNotEmpty() }
        // An invitation arrives at the same time. It must not take the place of the loss.
        groups = listOf(otherGroup(joined = false))
        notices = listOf(news("invitation", 1, OTHER))
        sync()
        assertNull("Nothing covers an alarm", notice())
        engine.complete(walk.id)
        waitFor { engine.data.value.ringing.isEmpty() }
        settle()
        assertNotNull(notice())
        val other = checkNotNull(notification(GroupNotices.GROUP))
        assertEquals("Alarm group invitation", other.text(Notification.EXTRA_TITLE))
        manager.cancel(GroupNotices.LOST)
        sync(restarted())
        assertNull("Said once", notice())
    }

    @Test
    fun theNextAppKnowsWhatIsStillToSay() {
        signInWithoutNotice()
        val walk = walk()
        ring(walk)
        finish { engine.refresh(done = it) }
        waitFor { engine.data.value.ringing.isNotEmpty() }
        groups = emptyList()
        sync()
        // This app waits for the service until Android ends it.
        hold = CountDownLatch(1)
        val before = sent.size
        service.refresh()
        waitFor { sent.size == before + 1 }
        engine.complete(walk.id)
        waitFor { engine.data.value.ringing.isEmpty() }
        assertNull(notice())
        val next = restarted()
        finish { next.tell(scheduleChanged = false, it) }
        assertNotNull("Nobody said that the group alarm is gone", notice())
        assertEquals("It has no question for the service", before + 1, sent.size)
    }

    @Test
    fun aLossDoesNotHideWhatHappensLater() {
        signInWithoutNotice()
        val walk = walk()
        ring(walk)
        finish { engine.refresh(done = it) }
        waitFor { engine.data.value.ringing.isNotEmpty() }
        groups = emptyList()
        notices = listOf(news("ended", 1))
        sync()
        // The phone says it by itself, because it has no connection when the alarm stops.
        offline = true
        engine.complete(walk.id)
        waitFor { engine.data.value.ringing.isEmpty() }
        settle()
        assertNotNull(notice())
        manager.cancel(GroupNotices.LOST)
        // Later, a friend in another group takes back a check-in that this person helped with.
        notices = listOf(news("ended", 1), news("cancelled", 2))
        offline = false
        sync()
        assertNotNull("Nobody said so", notification(GroupNotices.GROUP))
        assertNull(notice())
    }

    @Test
    fun aLossThatComesWithTheAnswerToSomethingElseIsAnnounced() {
        signInWithoutNotice()
        groups = emptyList()
        // The first request after a long time offline can be a change, not a look at the groups.
        finish { done -> service.mutate(groupAction("invitations", "muted" to true)) { done() } }
        waitFor { groupAlarm() == null }
        assertNotNull(notice())
    }

    @Test
    fun whatAPersonTakesOutIsNotAnnounced() {
        signInWithoutNotice()
        fun remove() {
            val group = checkNotNull(service.state.value.view).groups.single()
            val body = group.action("remove", "alarm" to "run", "scope" to "series")
            finish { done -> service.confirm(ReviewChange("Remove", "Trail run", body)) { done() } }
        }
        val full = groups
        val empty = withoutAlarms()
        groups = empty
        remove()
        waitFor { groupAlarm() == null }
        assertNull("They took it out themselves", notice())

        groups = full
        sync()
        waitFor { groupAlarm() != null }
        // The change arrives, but its answer gets lost on the way back.
        offline = true
        remove()
        assertNotNull(service.pending.value)
        groups = empty
        offline = false
        sync()
        waitFor { groupAlarm() == null }
        assertNull("They took it out themselves", notice())
    }

    @Test
    fun aChangeWithoutAnAnswerDoesNotHideWhatOthersTakeOut() {
        signInWithAnAlarm()
        val group = checkNotNull(service.state.value.view).groups.single()
        val body = group.action("edit", "alarm" to "run", "title" to "Hill run")
        offline = true
        finish { done -> service.confirm(ReviewChange("Save", "Hill run", body)) { done() } }
        assertNotNull("Nobody knows whether it was saved", service.pending.value)
        groups = withoutAlarms()
        offline = false
        sync()
        waitFor { groupAlarm() == null }
        assertNotNull("Someone else took it out", notice())
    }

    @Test
    fun anAlarmStoppedWithoutAConnectionIsNotAnnounced() {
        signInWithAnAlarm()
        // It can ring long before its time. The service still counts on it.
        offline = true
        val alarm = checkNotNull(groupAlarm())
        ring(alarm)
        finish { engine.refresh(done = it) }
        waitFor { engine.data.value.ringing.isNotEmpty() }
        engine.complete(alarm.id)
        waitFor { engine.data.value.ringing.isEmpty() }
        sync()
        // Someone takes it out before this phone can say that it is over.
        groups = withoutAlarms()
        offline = false
        sync()
        assertTrue(engine.data.value.alarms.none { it.shared })
        assertNull("They stopped it themselves", notice())
    }
}
