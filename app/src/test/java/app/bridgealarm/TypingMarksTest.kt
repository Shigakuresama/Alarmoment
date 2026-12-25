package app.bridgealarm

import androidx.compose.ui.graphics.*
import app.bridgealarm.LetterMark.*
import org.junit.Assert.*
import org.junit.Test

class TypingMarksTest {
    /** "gg.r" reads as right, right, waiting, wrong. */
    private fun marks(typed: String, expected: String) =
        letterMarks(typed, expected).joinToString("") {
            when (it) {
                WAITING -> "."
                RIGHT -> "g"
                WRONG -> "r"
            }
        }

    @Test
    fun lettersTurnGreenAsTheyAreTypedAndRedWhenWrong() {
        assertEquals("........", marks("", "Get up 7"))
        assertEquals("ggg.....", marks("Get", "Get up 7"))
        assertEquals("grg.....", marks("Gwt", "Get up 7"))
        assertEquals("gggr....", marks("Getu", "Get up 7"))
        assertEquals("rgg.....", marks("get", "Get up 7"))
        assertEquals("gggggggg", marks("Get up 7", "Get up 7"))
    }

    @Test
    fun fixingALetterTurnsItGreenAgain() {
        assertEquals("gr...", marks("Wo", "Water"))
        assertEquals("g....", marks("W", "Water"))
        assertEquals("gg...", marks("Wa", "Water"))
    }

    @Test
    fun accentsAndEmojiCountAsOneLetter() {
        assertEquals("gggg", marks("Cafe\u0301", "Café"))
        assertEquals("gggr", marks("Cafe", "Café"))
        // Java and Android split a joined emoji differently, but neither may leave a part red.
        assertEquals(setOf('g'), marks("👩‍💻 6", "👩‍💻 6").toSet())
    }

    @Test
    fun theColorsAgreeWithTheAnswerThatIsAccepted() {
        val puzzle = Challenges.create(Task.PHRASE, "Estoy listo para hoy")
        for (typed in
            listOf(
                "Estoy listo para hoy",
                "  Estoy listo para hoy ",
                "Estoy listo\u00a0para hoy",
                "Estoy listo para hoyy",
                "Estoy listo para ho",
                "estoy listo para hoy",
                "Estoy  listo para hoy",
                "Estoy listo para hoy.",
            )) {
            val green = letterMarks(typed, puzzle.question).all { it == RIGHT }
            assertEquals(typed, puzzle.matches(typed), green)
        }
    }

    @Test
    fun onlyTheCopiedTextIsColoredAndItsWordsNeverChange() {
        val tones = letterColors(Color.White)
        val shown = markedText("Gwt", "Get up", tones)
        assertEquals("Get up", shown.text)
        assertEquals(
            listOf(tones.right to "G", tones.wrong to "e", tones.right to "t"),
            shown.spanStyles.map { it.item.color to shown.text.substring(it.start, it.end) },
        )
    }

    @Test
    fun bothColorsAreReadableOnEveryAlarmPanel() {
        fun contrast(a: Color, b: Color): Float {
            val light = maxOf(a.luminance(), b.luminance())
            val dark = minOf(a.luminance(), b.luminance())
            return (light + .05f) / (dark + .05f)
        }
        // Horizon and pictures, Midnight, Focus, and Classic in dark and light.
        for (panel in listOf(0xff323059, 0xff151414, 0xfffffdf6, 0xff1e1d34, 0xffffffff)) {
            val tones = letterColors(Color(panel))
            assertTrue(contrast(tones.right, Color(panel)) >= 4.5f)
            assertTrue(contrast(tones.wrong, tones.wrongTile) >= 4.5f)
        }
    }
}
