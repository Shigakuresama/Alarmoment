package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class AfterActionsTest {
    private val id = "0123456789ABCDEFGHIJKL"
    private val track = "spotify:track:$id"

    @Test fun links() {
        assertEquals(track, spotifyLink("https://open.spotify.com/intl-es/track/$id?si=abc"))
        assertEquals(track, spotifyLink(track))
        for (bad in listOf("https://open.spotify.com.fake/track/$id", "$track!", "spotify:user:$id", "spotify:playlist:short"))
            assertNull(spotifyLink(bad))
    }

    @Test fun untrustedSettings() {
        val actions = AfterActions(links = listOf(track), speak = true, volume = 42)
        assertEquals(actions, AfterActions.read(actions.encode().replace("{", "{\"future\":true,")))
        for (bad in listOf("", "{}", actions.encode().replace("42", "142"), actions.encode().replace(track, "intent:bad")))
            assertEquals(AfterActions(), AfterActions.read(bad))
        assertEquals("", AfterActions(site = "http://example.org").encode())
        assertEquals("", AfterActions(links = List(21) { track }).encode())
    }

    @Test fun noRepeatAndOnlyLocal() {
        val second = "spotify:playlist:$id"
        val actions = AfterActions(links = listOf(track, second), random = true)
        repeat(20) { assertEquals(second, actions.pick(track)) }
        val alarm = Alarm("local", "Read", 123, Task.MATH, state = State.RINGING, after = actions.encode())
        assertEquals(actions, alarm.afterStopActions(false))
        assertNull(alarm.afterStopActions(true))
        assertNull(alarm.copy(id = TEST_ALARM_ID).afterStopActions(false))
        for (source in listOf("group:1", "check:1")) assertNull(alarm.copy(source = source).afterStopActions(false))
    }

    @Test fun backupValidatesOptionalActions() {
        val alarm = Alarm("local", "Read", 123, Task.MATH, clock = "08:00", state = State.ARMED,
            after = AfterActions(speak = true).encode())
        val bytes = BackupArchive.encode(RestoreSet(listOf(alarm), emptyList()))
        fun restored(data: ByteArray) = BackupArchive.decode(data, 0).alarms.single().after
        assertEquals(alarm.after, restored(bytes))
        val root = org.json.JSONObject(String(bytes))
        val row = root.getJSONArray("alarms").getJSONObject(0)
        row.put("after", """{"v":1,"site":"intent:bad"}""")
        assertEquals("", restored(root.toString().toByteArray()))
        row.remove("after")
        assertEquals("", restored(root.toString().toByteArray()))
    }

    @Test fun oldSerializedCopyStartsEmpty() {
        // Serialized with the original 0.5.13 DuplicateDraft class before adding after.
        val old = checkNotNull(javaClass.getResourceAsStream("/after-old-copy.txt"))
        val draft = java.io.ObjectInputStream(java.util.Base64.getMimeDecoder().wrap(old)).use {
            it.readObject() as DuplicateDraft
        }
        assertEquals("Walk", draft.title)
        assertEquals("", draft.template().after)
    }

    @Test fun copyCarriesActions() {
        val actions = AfterActions(flash = true).encode()
        val alarm = Alarm("local", "Read", 123, Task.MATH, clock = "08:00", after = actions)
        assertEquals(actions, alarm.duplicate("new", 0)?.after)
        assertEquals(actions, alarm.duplicateDraft("new", 0)?.template()?.after)
    }

    @Test fun calendarRefreshUsesLatestActions() {
        val source = Source("local", Mode.TIMED, 0, Task.MATH, after = AfterActions(speak = true).encode())
        val item = Occurrence("read", 0, "Read", 120000)
        val row = checkNotNull(Rules.merge(source, item, null, 0, "Read"))
        assertEquals(source.after, row.after)
        for (old in listOf(row, row.copy(snoozes = 1), row.copy(anchor = item.start, hours = 2))) {
            assertEquals(source.after, Rules.merge(source, item, old.copy(after = ""), 0, "Read")?.after)
            assertEquals("", Rules.merge(source.copy(after = ""), item, old, 0, "Read")?.after)
        }
    }

    @Test fun remoteAndCheckRowsStartEmpty() {
        val now = 1736000000000L
        val item = SharedTime("alarm/once", 2, now + 600000, title = "Team", alarm = "alarm")
        val check = SharedCheck("one", "alex", "Ready", item.at, "accepted", 2)
        val group = AlarmGroup("g", "Walks", "alex", "sam", 2, 3, true, events = listOf(item), checks = listOf(check))
        val view = SharedView("id", "alex", listOf(group), now)
        val rows = SharedPlan.forPhone(view, emptyList(), now, Task.PHRASE, "Wake up").write
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.after.isEmpty() && it.shared })
        val alarm = Alarm("local", "Read", now, Task.MATH, awakeCheck = true, after = AfterActions(speak = true).encode())
        assertEquals("", alarm.awakeFollowUp(now)?.after)
        assertEquals("", Alarm(TEST_ALARM_ID, "Check", now, Task.MATH).after)
    }

    @Test fun waitForCommittedStopAndUseCurrentCalendarRule() {
        val actions = AfterActions(speak = true)
        val row = Alarm("read", "Read", 123, Task.MATH, source = "calendar", state = State.RINGING)
        val source = Source("calendar", Mode.TIMED, 0, Task.MATH, after = actions.encode())
        val done = row.copy(state = State.DONE, completedAt = 789)
        val view = ViewData(alarms = listOf(done), sources = listOf(source), ready = true)
        assertEquals(actions, view.confirmedAfter(row))
        assertNull(view.copy(ready = false).confirmedAfter(row))
        assertNull(view.copy(alarms = listOf(done, row.copy(id = "other"))).confirmedAfter(row))
        assertNull(view.copy(alarms = listOf(done.copy(completedAt = 0))).confirmedAfter(row))
        assertNull(view.copy(sources = emptyList()).confirmedAfter(row.copy(after = actions.encode())))
        assertNull(view.copy(sources = listOf(source.copy(after = ""))).confirmedAfter(row.copy(after = actions.encode())))
    }
}
