package app.bridgealarm

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class ChoiceLayoutTest {
    @Test
    fun threeColumnsCollapseWithoutLeavingAShortRow() {
        assertEquals(3, choiceColumns(3, 330f, 1f, 3))
        assertEquals(3, choiceColumns(6, 330f, 1f, 3))
        // Two columns would orphan the third of three, so it stacks. Six still fits in pairs.
        assertEquals(1, choiceColumns(3, 330f, 2f, 3))
        assertEquals(2, choiceColumns(6, 330f, 2f, 3))
        assertEquals(1, choiceColumns(6, 200f, 2f, 3))
    }

    @Test
    fun onlyExactPresetsAreSelected() {
        assertEquals(0, 0.advancePreset())
        assertEquals(15, 900.advancePreset())
        assertEquals(60, 3600.advancePreset())
        assertNull(45.advancePreset())
        assertNull(3930.advancePreset())
    }

    @Test
    fun theSystemOutputHasOneName() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("System", AlarmAudioOutput.SYSTEM.label())
            Locale.setDefault(Locale.forLanguageTag("es"))
            assertEquals("Sistema", AlarmAudioOutput.SYSTEM.label())
        } finally {
            Locale.setDefault(saved)
        }
        // Stored by name.
        assertEquals(
            listOf("SYSTEM", "SPEAKER", "BLUETOOTH"),
            AlarmAudioOutput.entries.map { it.name },
        )
    }
}
