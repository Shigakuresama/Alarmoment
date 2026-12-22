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
}
