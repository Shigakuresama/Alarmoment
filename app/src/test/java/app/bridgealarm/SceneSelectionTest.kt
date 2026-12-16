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
}
