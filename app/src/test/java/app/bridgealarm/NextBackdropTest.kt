package app.bridgealarm

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

/** The next alarm's card shows the screen that alarm rings with. */
class NextBackdropTest {
    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + .05f) / (dark + .05f)
    }

    /** What lies behind the words, with the brightest photo anyone could choose. */
    private fun behind(face: AlarmFace, dark: Boolean): Color =
        when (face) {
            AlarmFace.CLASSIC -> bridgePalette(dark).secondaryContainer
            AlarmFace.MIDNIGHT -> Color.Black
            AlarmFace.FOCUS -> Color(0xffffd658)
            AlarmFace.HORIZON -> Ink
            else -> Ink.copy(alpha = READABLE_SHADE).compositeOver(Color.White)
        }

    @Test
    fun everyWordStaysReadableOnEveryScreenInLightAndDark() {
        for (face in AlarmFace.entries) for (dark in listOf(false, true)) {
            val ink = backdropInk(face, bridgePalette(dark))
            for (text in listOf(ink.text, ink.label, ink.soft)) {
                val ratio = contrast(text, behind(face, dark))
                assertTrue("$face dark=$dark $text is $ratio:1", ratio >= 4.5f)
            }
        }
    }

    @Test
    fun theDrawnHorizonShowsUnderTheWordsAndInsideTheStrip() {
        // Aurora and Coast are drawn for a whole phone, with the horizon near the middle.
        for (horizon in listOf(.438f, .459f)) {
            for (card in listOf(270, 330, 480)) {
                val y = UNDER_WORDS.top(card) + horizon * UNDER_WORDS.height(card)
                assertTrue("$horizon in $card is at $y", y > card * .84f && y < card)
                // Nothing below the drawing is left empty.
                assertTrue(UNDER_WORDS.top(card) + UNDER_WORDS.height(card) >= card)
            }
            val y = ACROSS.top(86) + horizon * ACROSS.height(86)
            assertTrue("$horizon in the strip is at $y", y > 86 * .5f && y < 86 * .8f)
            assertTrue(ACROSS.top(86) <= 0 && ACROSS.top(86) + ACROSS.height(86) >= 86)
        }
    }

    @Test
    fun theCardUsesTheScreenOfItsCategoryItsCalendarOrTheDefault() {
        val options = OptionStore(MemoryPrefs())
        options.save(WakeOptions(face = AlarmFace.COAST))
        val sport = Category("sport", "Cycling", 1, "sport")
        val work = Category("work", "Work", 3, "work")
        options.setFaceOverride(sport.id, AlarmFace.FOCUS)
        options.setFaceOverride(work.id, AlarmFace.MIDNIGHT)
        val view = ViewData(categories = listOf(sport, work), links = mapOf("office" to work.id))
        val ride = Alarm("ride", "Early ride", 100, Task.MATH, categoryId = sport.id)
        val meeting = ride.copy(id = "meeting", source = "office")
        assertEquals(AlarmFace.FOCUS, options.scene(ride, view).face)
        assertEquals(AlarmFace.MIDNIGHT, options.scene(meeting, view).face)
        assertEquals(AlarmFace.COAST, options.scene(ride.copy(categoryId = ""), view).face)
        assertEquals(AlarmFace.COAST, options.scene(null, view).face)
        assertEquals(options.scene(sport.id), options.scene(ride, view))
    }
}
