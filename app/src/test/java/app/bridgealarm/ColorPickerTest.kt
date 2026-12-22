package app.bridgealarm

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.*
import org.junit.Test

class ColorPickerTest {
    @Test
    fun hexCodesRoundTripAsOpaqueColors() {
        for (code in listOf("#000000", "#FFFFFF", "#333333", "#1A2B3C", "#FF8800")) {
            val argb = parseHexColor(code)!!
            // Negative keeps a custom color apart from the preset positions 0 to 5.
            assertTrue(code, argb < 0)
            assertEquals(code, hexColor(argb))
        }
        assertEquals("#ABCDEF", hexColor(parseHexColor(" abcdef ")!!))
        for (bad in listOf("", "#12", "#12345G", "1234567", "#-1-1-1"))
            assertNull(bad, parseHexColor(bad))
    }

    @Test
    fun theSpectrumShowsTheColorItWasGiven() {
        for (code in listOf("#000000", "#FFFFFF", "#FF0000", "#00FF00", "#0000FF", "#1A2B3C")) {
            val (hue, shade, light) = hsvOf(parseHexColor(code)!!)
            assertEquals(code, hexColor(Color.hsv(hue, shade, light).toArgb()))
        }
    }
}
