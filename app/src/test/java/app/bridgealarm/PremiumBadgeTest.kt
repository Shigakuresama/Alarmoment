package app.bridgealarm

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class PremiumBadgeTest {
    private fun contrastRatio(a: Color, b: Color): Float {
        val lighter = maxOf(a.luminance(), b.luminance())
        val darker = minOf(a.luminance(), b.luminance())
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    @Test
    fun lightAndDarkPalettesMeetContrastAcrossEveryGradientStop() {
        for (dark in listOf(false, true)) {
            val palette = premiumPalette(dark)
            assertTrue("Expected at least 3 gradient stops (dark=$dark)", palette.gradient.size >= 3)
            for ((index, stop) in palette.gradient.withIndex()) {
                val ratio = contrastRatio(palette.content, stop)
                assertTrue(
                    "dark=$dark stop=$index contrast=$ratio below WCAG AA 4.5",
                    ratio >= 4.5f,
                )
            }
            assertEquals("Ring gradient must wrap seamlessly", palette.ring.first(), palette.ring.last())
        }
    }

    @Test
    fun shineRespectsSystemAnimationSetting() {
        assertTrue(premiumShineAllowed(animatorsEnabled = true))
        assertFalse(premiumShineAllowed(animatorsEnabled = false))
    }
}
