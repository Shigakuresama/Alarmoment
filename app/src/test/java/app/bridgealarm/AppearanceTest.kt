package app.bridgealarm

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class AppearanceTest {
    @Test fun phoneIsDefaultAndExplicitChoicesOverrideIt() {
        for (dark in listOf(true, false)) {
            assertEquals(dark, Appearance.from(null).dark(dark))
            assertEquals(dark, Appearance.from("unknown").dark(dark))
            assertTrue(Appearance.DARK.dark(dark))
            assertFalse(Appearance.LIGHT.dark(dark))
        }
    }

    /** An option that isn't chosen has no outline, so only its fill says it can be tapped. */
    @Test fun optionsStandOutFromCardsAndDialogs() {
        fun contrast(a: Color, b: Color): Float {
            val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
            return (high + .05f) / (low + .05f)
        }
        for (dark in listOf(true, false)) with(bridgePalette(dark)) {
            for ((place, behind) in mapOf("card" to surface, "dialog" to surfaceContainerHigh)) {
                val ratio = contrast(surfaceContainer, behind)
                assertTrue("dark=$dark $place: $ratio", ratio >= 1.09f)
                assertTrue(contrast(onSurface, surfaceContainer) >= 4.5f)
            }
        }
    }

    @Test fun singleEmojiOnly() {
        for (value in listOf("💼", "👍🏽", "🇲🇽", "👨‍👩‍👧‍👦", "1️⃣", "❤️", "👩🏾‍⚕️"))
            assertTrue(value, singleEmoji(value))
        for (value in listOf("", "A", "1", "🇲", "🏽", "🦊🦊", " 🦊", "🦊x", "🦊‍", "🍕‍🍕", "😀🏽", "A️⃣"))
            assertFalse(value, singleEmoji(value))
    }

    @Test fun pastedEmojiGetTheirColorForm() {
        val forms = mapOf(
            "\u263A" to "\u263A\uFE0F", "\u2764" to "\u2764\uFE0F", "#\u20E3" to "#\uFE0F\u20E3",
            "\uD83D\uDC41\u200D\uD83D\uDDE8" to "\uD83D\uDC41\uFE0F\u200D\uD83D\uDDE8\uFE0F",
        )
        for ((plain, color) in forms) {
            assertEquals(color, colorEmoji(plain))
            assertEquals(color, colorEmoji(color))
        }
        for (same in listOf("💼", "👍🏽", "🇲🇽", "x", "", "🦊🦊")) assertEquals(same, colorEmoji(same))
    }
}
