package app.bridgealarm

import android.app.Notification
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** A group alarm that will not ring any more is announced, whoever or whatever took it away. */
class LostGroupTest : StandInGroups() {
    private fun notice() = notification(GroupNotices.LOST)

    private fun news(kind: String, seq: Int): JSONObject {
        val at = System.currentTimeMillis()
        return JSONObject("""{"seq":$seq,"kind":"$kind","gid":"$CLUB","at":$at}""")
    }

    private fun signInWithAnAlarm() {
        signIn()
        waitFor { groupAlarm()?.state == State.ARMED }
        assertNull(notice())
    }

    /** The same groups after someone has taken out what rings. */
    private fun withoutAlarms() =
        groups.map { group ->
            JSONObject(group.toString()).put("alarms", JSONArray()).put("events", JSONArray())
        }

    @Test
    fun aGroupThatIsGoneIsAnnouncedWithoutWordFromTheService() {
        signInWithAnAlarm()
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
        signInWithAnAlarm()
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
        signInWithAnAlarm()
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
        signInWithAnAlarm()
        val walk = walk()
        ring(walk)
        finish { engine.refresh(done = it) }
        waitFor { engine.data.value.ringing.isNotEmpty() }
        groups = emptyList()
        sync()
        assertNull("Nothing covers an alarm", notice())
        // Android often ends an app that nobody is looking at. The next one knows what to say.
        offline = true
        engine.complete(walk.id)
        waitFor { engine.data.value.ringing.isEmpty() }
        sync()
        offline = false
        fun restarted() =
            GroupService(ui.activity.applicationContext).apply { connection = standIn }
        // An invitation arrives in the meantime. It must not take the place of the loss.
        notices = listOf(news("invitation", 1))
        sync(restarted())
        assertNotNull(notice())
        val other = checkNotNull(notification(GroupNotices.GROUP))
        assertEquals("Alarm group invitation", other.text(Notification.EXTRA_TITLE))
        manager.cancel(GroupNotices.LOST)
        sync(restarted())
        assertNull("Said once", notice())
    }

    @Test
    fun aLossThatComesWithTheAnswerToSomethingElseIsAnnounced() {
        signInWithAnAlarm()
        groups = emptyList()
        // The first request after a long time offline can be a change, not a look at the groups.
        finish { done -> service.mutate(groupAction("invitations", "muted" to true)) { done() } }
        waitFor { groupAlarm() == null }
        assertNotNull(notice())
    }

    @Test
    fun whatAPersonTakesOutIsNotAnnounced() {
        signInWithAnAlarm()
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

    companion object {
        private const val CLUB = "00000000-0000-4000-8000-000000000003"
    }
}
