package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class TypedPhraseTest {
    @Test
    fun aPastedPhraseCanBeTypedOnAnOrdinaryKeyboard() {
        val raw = "\ufeffCafé\u00a0en\u200b  casa\u2060"
        val puzzle = Challenges.create(Task.PHRASE, raw)
        assertEquals("Café en  casa", puzzle.question)
        assertTrue(puzzle.matches("Cafe\u0301 en  casa"))
        assertTrue(puzzle.matches(raw))
        for (s in listOf("Cafe en  casa", "Café en casa", "café en  casa")) assertFalse(
            puzzle.matches(s),
        )
        assertEquals(7, firstDifference("Café\u00a0e\u200bx", puzzle.answer))
        assertFalse(Puzzle("Code", "ABC123", false).matches("A\u200bBC123"))
    }

    @Test
    fun oldUnanswerablePromptsBecomeVisibleWithoutChangingStoredText() {
        for (raw in listOf("", "\u200b", "\ufeff\u00ad", "ok\nline", "bad\ud83c")) {
            val p = Challenges.create(Task.PHRASE, raw)
            assertTrue(validText(p.question, 100))
            assertTrue(p.matches(p.question))
            assertFalse(p.matches(""))
        }
        val joined = "👩‍💻 6:00"
        assertEquals(joined, Challenges.create(Task.PHRASE, joined).question)
        assertFalse(Challenges.create(Task.PHRASE, joined).matches("👩💻 6:00"))
    }

    @Test
    fun calendarPhrasesCannotSaveInvisibleAnswersOrSplitEmoji() {
        val base = Source("home", Mode.TIMED, 0, Task.PHRASE, PhraseStyle.CUSTOM, "Mi día")
        assertTrue(Policy.canConfigure(Access.VERIFIED, base, null))
        for (text in listOf("\u200b", "new\nline", "a".repeat(59) + "🌞")) {
            val bad = base.copy(customPhrase = text)
            assertFalse(Policy.canConfigure(Access.VERIFIED, bad, null))
            assertEquals("Estoy listo para hoy", CalendarPhrases.text(bad, "home", true))
        }
        val exact = base.copy(customPhrase = "a".repeat(58) + "🌞")
        assertEquals(exact.customPhrase, CalendarPhrases.text(exact, "home", true))
    }
}
