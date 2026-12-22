package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class SceneSelectionTest {
    private val cycling = Category("id-A", "Cycling", 1, "sport")
    private val reading = Category("id-B", "Study", 4, "book")
    private val view =
        ViewData(
            categories = listOf(cycling, reading),
            links = mapOf("calendar-1" to cycling.id, "calendar-2" to reading.id),
        )

    @Test
    fun categoryBackgroundFollowsThePersonalAlarmOrItsCalendar() {
        val morning = Alarm("start", "Training", 123, Task.MATH, categoryId = cycling.id)
        val onCalendar = morning.copy(source = "calendar-2")
        assertEquals(cycling, view.category(morning))
        assertEquals(reading, view.category(onCalendar))
        assertEquals(cycling, view.category(onCalendar.copy(source = "calendar-1")))
        assertNull(view.category(onCalendar.copy(source = "another")))
        assertNull(view.category(morning.copy(categoryId = "gone")))
        assertNull(view.category(onCalendar.copy(source = "group:one")))
        val renamed = view.copy(categories = listOf(cycling.copy(name = "Sports")))
        assertEquals(cycling.id, renamed.category(morning)?.id)
        assertNull(renamed.category(onCalendar))
    }

    @Test
    fun anInheritedPhotoAlwaysUsesTheDefaultSlot() {
        val fallback = AlarmFace.PHOTO
        assertEquals(RingScene(fallback), RingScene.resolve(fallback, cycling.id, null))
        assertEquals(RingScene(fallback), RingScene.resolve(fallback, "", AlarmFace.FOCUS))
        for (face in AlarmFace.entries) {
            val first = RingScene.resolve(fallback, cycling.id, face)
            val second = RingScene.resolve(fallback, reading.id, face)
            assertEquals(RingScene(face, cycling.id), first)
            assertNotEquals(first, second)
            assertNotEquals(first, RingScene(face))
        }
    }

    @Test
    fun directBootAndSharedDeletionPreserveUnrelatedOverrides() {
        val prefs = MemoryPrefs()
        val options = OptionStore(prefs)
        options.save(WakeOptions(face = AlarmFace.PHOTO))
        val media = digest("shared")
        options.linkMedia(mapOf("" to media, cycling.id to media, reading.id to media))
        options.setFaceOverride(cycling.id, AlarmFace.PHOTO)
        options.setFaceOverride(reading.id, AlarmFace.FOCUS)
        val writes = prefs.writes
        assertEquals(AlarmFace.DAWN, options.scene(cycling.id).visibleFace(false))
        assertEquals(media, options.scene(cycling.id).mediaId)
        assertEquals(AlarmFace.PHOTO, options.scene(cycling.id).visibleFace(true))
        assertEquals(writes, prefs.writes)
        assertEquals(listOf("", cycling.id), options.ownersUsing(media, view.categories))
        options.detach(media)
        assertEquals(AlarmFace.DAWN, options.read().face)
        assertNull(options.faceOverride(cycling.id))
        assertEquals(AlarmFace.FOCUS, options.faceOverride(reading.id))
        assertTrue(options.ownersUsing(media, view.categories).isEmpty())
    }
}
