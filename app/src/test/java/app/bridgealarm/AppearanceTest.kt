package app.bridgealarm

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

    @Test fun singleEmojiOnly() {
        for (value in listOf("💼", "👍🏽", "🇲🇽", "👨‍👩‍👧‍👦", "1️⃣", "❤️", "👩🏾‍⚕️"))
            assertTrue(value, singleEmoji(value))
        for (value in listOf("", "A", "1", "🇲", "🏽", "🦊🦊", " 🦊", "🦊x", "🦊‍", "🍕‍🍕", "😀🏽", "A️⃣"))
            assertFalse(value, singleEmoji(value))
    }

    @Test fun readableCalendarInk() {
        assertTrue(useBlackInk(0xffffffff.toInt()))
        assertTrue(useBlackInk(0xffffff00.toInt()))
        assertFalse(useBlackInk(0xff000000.toInt()))
        assertFalse(useBlackInk(0xff0000ff.toInt()))
    }
}
