package app.bridgealarm

import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SoundLibraryTest {
    @Test
    fun copyHasStableContentAddressAndKeepsOriginal() {
        val sample = "abc".toByteArray()
        val out = ByteArrayOutputStream()
        val id = SoundFiles.copy(sample.inputStream(), out)
        assertTrue(SoundFiles.valid(id))
        assertEquals(digest("abc"), id)
        assertArrayEquals(sample, out.toByteArray())
        assertEquals(id, SoundFiles.copy(sample.inputStream(), ByteArrayOutputStream()))
    }

    @Test
    fun keysNeverAcceptPaths() {
        for (path in
            listOf(
                "../escape",
                "content://provider/1",
                "/sdcard/file",
                "a".repeat(63),
                "!b".repeat(32),
                "",
            )) assertFalse(SoundFiles.valid(path))
        assertEquals("Coast", "../unsafe/Coast.mp3".let { SoundFiles.display(it) })
        assertTrue(SoundFiles.display("x".repeat(300)).length <= 60)
    }

    @Test
    fun boundedAndNonempty() {
        for (n in listOf(0, 1000)) {
            val sink = ByteArrayOutputStream()
            val result = runCatching { SoundFiles.copy(ByteArray(n).inputStream(), sink, 500) }
            assertTrue(result.isFailure)
            assertTrue(sink.size() <= 500)
        }
    }

    @Test
    fun bundledSoundsExistAndAreDistinct() {
        val sounds = builtInSounds()
        assertEquals(8, sounds.size)
        assertEquals(DEFAULT_SOUND, sounds.first().id)
        assertEquals(8, sounds.map { it.id }.toSet().size)
        for (s in sounds) assertTrue(
            File("src/main/res/raw/" + if (s.id == DEFAULT_SOUND) "chime.flac" else s.id + ".ogg")
                .length() > 8000,
        )
    }

    @Test
    fun calendarSoundAndSnoozeStayOffline() {
        val src = Source("calendar", Mode.TIMED, 0, Task.PHRASE, sound = "harbor")
        val item = Occurrence("one", 0, "Breakfast", 1000000)
        val alarm = Rules.merge(src, item, null, 1, "Ready")!!
        assertEquals("harbor", alarm.sound)
        val snooze = WakeOptions().defer(alarm.copy(state = State.RINGING), 1000000)!!
        assertEquals("harbor", snooze.sound)
        val changed = Rules.merge(src.copy(sound = "rain"), item, alarm, 5, "Ready")!!
        assertEquals("rain", changed.sound)
        assertEquals(alarm.id, changed.id)
        assertEquals(alarm.fire, changed.fire)
    }
}
