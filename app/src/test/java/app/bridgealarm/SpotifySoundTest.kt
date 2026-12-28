package app.bridgealarm

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SpotifySoundTest {
    private val id = "0123456789ABCDEFGHIJKL"
    private val song = "spotify:track:$id"
    private val list = "spotify:playlist:$id"

    @Test fun onlyRealLinksCount() {
        assertEquals(song, spotifyLink("https://open.spotify.com/intl-es/track/$id?si=abc"))
        assertEquals(song, spotifyLink("https://open.spotify.com/intl-es-419/track/$id?si=abc"))
        assertEquals(song, spotifyLink("https://open.spotify.com/intl-pt-BR/track/$id"))
        assertEquals(song, spotifyLink(" $song "))
        for (bad in listOf(
            "https://open.spotify.com.fake/track/$id", "http://open.spotify.com/track/$id",
            "https://me@open.spotify.com/track/$id", "https://spotify.link/abc", "$song!",
            "spotify:user:$id", "spotify:playlist:short", "",
        ))
            assertNull(bad, spotifyLink(bad))
    }

    @Test fun readsWhatPeoplePaste() {
        val web = "https://open.spotify.com/playlist/$id?si=abc"
        assertEquals(list, SpotifySound.read(web))
        assertEquals(list, SpotifySound.read("Listen to this:\n$web\n"))
        assertEquals("$list $song", SpotifySound.read("$web\n$song\n$list"))
        for (bad in listOf("", "wake up", "https://spotify.link/abc", "$web https://example.org/a", "$web spotify:user:$id"))
            assertNull(bad, SpotifySound.read(bad))
    }

    @Test fun saysWhyNothingCanPlay() {
        val short = SpotifySound.problem("https://spotify.link/abc")
        for (text in listOf("Listen: https://spotify.link/abc?x=1", "spotify.app.link/abc", "https://spoti.fi/3abc"))
            assertEquals(short, SpotifySound.problem(text))
        val other = SpotifySound.problem("https://example.org/spotify.link/abc")
        assertNotEquals(short, other)
        for (text in listOf("https://open.spotify.com/user/$id", "spotify:user:$id", "open.spotify.com/tr"))
            assertEquals(text, other, SpotifySound.problem(text))
        val many = List(21) { "spotify:track:" + "%022d".format(it) }.joinToString("\n")
        assertTrue(SpotifySound.problem(many).contains("20"))
        assertEquals(SpotifySound.problem(""), SpotifySound.problem("wake up"))
        assertNotEquals(other, SpotifySound.problem(""))
    }

    @Test fun textReadsBackAsTheSameSound() {
        val sound = "$list $song"
        assertEquals("https://open.spotify.com/playlist/$id", SpotifySound.webUrl(list))
        assertEquals("https://open.spotify.com/track/$id", SpotifySound.webUrl(song))
        assertEquals("https://open.spotify.com/playlist/$id\nhttps://open.spotify.com/track/$id", SpotifySound.text(sound))
        assertEquals(sound, SpotifySound.read(SpotifySound.text(sound)))
        assertEquals("", SpotifySound.text("sunrise"))
    }

    @Test fun embedUrlsAndKindsMatchSupportedTypes() {
        assertEquals("https://open.spotify.com/embed/track/$id", SpotifySound.embedUrl(song))
        assertEquals("https://open.spotify.com/embed/playlist/$id?theme=0", SpotifySound.embedUrl(list, dark = true))
        assertTrue(SpotifySound.isAllowedEmbedUrl("https://open.spotify.com/embed/track/$id"))
        assertTrue(SpotifySound.isAllowedEmbedUrl("https://open.spotify.com/embed/playlist/$id?theme=0"))
        for (bad in listOf(
            "http://open.spotify.com/embed/track/$id",
            "https://open.spotify.com/track/$id",
            "https://open.spotify.com.evil/embed/track/$id",
            "https://user@open.spotify.com/embed/track/$id",
            "javascript:alert(1)",
            "file:///etc/passwd",
        ))
            assertFalse(bad, SpotifySound.isAllowedEmbedUrl(bad))

        val saved = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.ENGLISH)
            assertEquals("Song", SpotifySound.itemKind(song))
            assertEquals("Playlist", SpotifySound.itemKind(list))
            assertEquals("Album", SpotifySound.itemKind("spotify:album:$id"))
            assertEquals("Artist", SpotifySound.itemKind("spotify:artist:$id"))
            assertEquals("Podcast", SpotifySound.itemKind("spotify:show:$id"))
            assertEquals("Episode", SpotifySound.itemKind("spotify:episode:$id"))
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("es"))
            assertEquals("Canción", SpotifySound.itemKind(song))
            assertEquals("Álbum", SpotifySound.itemKind("spotify:album:$id"))
            assertEquals("Artista", SpotifySound.itemKind("spotify:artist:$id"))
            assertEquals("Episodio", SpotifySound.itemKind("spotify:episode:$id"))
        } finally {
            java.util.Locale.setDefault(saved)
        }
    }

    @Test fun atMostTwentyLinks() {
        val many = List(21) { "spotify:track:" + "%022d".format(it) }
        val twenty = many.take(20).joinToString(" ")
        assertEquals(20, SpotifySound.links(twenty).size)
        assertEquals(twenty, SpotifySound.read(many.take(20).joinToString("\n")))
        assertNull(SpotifySound.read(many.joinToString("\n")))
        assertTrue(SpotifySound.links(many.joinToString(" ")).isEmpty())
        assertEquals(listOf(song), SpotifySound.links("$song $song"))
        assertTrue(SpotifySound.links(List(21) { song }.joinToString(" ")).isEmpty())
    }

    @Test fun savedTextThatIsNotALinkIsNeverOpened() {
        for (bad in listOf("sunrise", "", "spotify:", "$song intent:bad", "$song  $list", "$song\n$list")) {
            assertTrue(bad, SpotifySound.links(bad).isEmpty())
            assertNull(bad, SpotifySound.pick(bad, null))
        }
    }

    @Test fun severalLinksTakeTurns() {
        repeat(20) { assertEquals(list, SpotifySound.pick("$song $list", song)) }
        assertEquals(song, SpotifySound.pick(song, song))
    }

    @Test fun aSoundThatIsGoneRingsAsSunrise() {
        val sounds = builtInSounds()
        assertEquals(DEFAULT_SOUND, sounds.named("deleted.mp3").id)
        assertEquals(DEFAULT_SOUND, sounds.named("$song!").id)
        val spotify = sounds.named(song)
        assertEquals(song, spotify.id)
        assertFalse(spotify.imported)
        assertEquals("Spotify · " + SpotifySound.kind(song), spotify.title)
    }

    /** What 0.5.14 saved for after the alarm. */
    private fun old(random: Boolean, vararg more: Pair<String, Any>) =
        JSONObject(mapOf("v" to 1, "links" to listOf(song, list)) + more)
            .apply { if (random) put("random", true) }
            .toString()

    @Test fun linksFromAfterTheAlarmBecomeItsSound() {
        val alarm = Alarm("local", "Read", 123, Task.MATH, sound = "bells", after = old(true, "speak" to true))
        val moved = checkNotNull(alarm.withSpotifySound())
        assertEquals("$song $list", moved.sound)
        assertEquals(AfterActions(speak = true), AfterActions.read(moved.after))
        assertNull("Only once", moved.withSpotifySound())
        // Without a different one each time, only the first ever played.
        assertEquals(song, alarm.copy(after = old(false)).withSpotifySound()?.sound)
        assertEquals("", alarm.copy(after = old(false)).withSpotifySound()?.after)

        val source = Source("local", Mode.TIMED, 0, Task.MATH, after = old(false, "flash" to true))
        val calendar = checkNotNull(source.withSpotifySound())
        assertEquals(song, calendar.sound)
        assertEquals(AfterActions(flash = true), AfterActions.read(calendar.after))
    }

    @Test fun otherAfterAlarmChoicesStay() {
        val alarm = Alarm("local", "Read", 123, Task.MATH, sound = "bells")
        for (after in listOf(
            "", "{}", "nonsense", AfterActions(speak = true).encode(),
            """{"v":1,"links":[]}""", """{"v":1,"links":["intent:bad"]}""",
        ))
            assertNull(after, alarm.copy(after = after).withSpotifySound())
    }

    @Test fun backupsKeepLinksAndNoOtherSound() {
        fun restored(sound: String, change: JSONObject.() -> Unit = {}): Alarm {
            val alarm = Alarm("local", "Read", 123, Task.MATH, clock = "08:00", state = State.ARMED, sound = sound)
            val root = JSONObject(String(BackupArchive.encode(RestoreSet(listOf(alarm), emptyList()))))
            root.getJSONArray("alarms").getJSONObject(0).change()
            return BackupArchive.decode(root.toString().toByteArray(), 0).alarms.single()
        }
        assertEquals("$song $list", restored("$song $list").sound)
        assertEquals(song, restored("") { put("sound", "$song $song") }.sound)
        assertEquals("", restored("bells").sound)
        assertEquals("", restored("") { put("sound", "intent:bad") }.sound)
        // A backup from 0.5.14.
        val moved = restored("") { put("after", old(true, "speak" to true)) }
        assertEquals("$song $list", moved.sound)
        assertEquals(AfterActions(speak = true), AfterActions.read(moved.after))
    }
}
