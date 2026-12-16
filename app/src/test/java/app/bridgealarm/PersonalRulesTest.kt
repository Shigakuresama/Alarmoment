package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class PersonalRulesTest {
    private val source = Source("work", Mode.PREFIX, 10 * 60, Task.PHRASE, prefix = "Focus")
    private val timed = Occurrence("one", 0, "Focus: Morning run", 1200000L)
    private val old =
        Alarm(
            "alarm",
            "Focus: Morning run",
            timed.start,
            Task.PHRASE,
            source.id,
            timed.event,
            phrase = "¡Vamos!",
            state = State.ARMED,
        )

    @Test
    fun punctuationIsLiteralAndAWordHasABoundary() {
        for (title in
            listOf("Focus", "  focus: call", "FOCUS – Call", "Focus. Gym", "Focus,Gym")) assertTrue(
            title,
            source.acceptsTitle(title),
        )
        for (title in
            listOf("Focusing now", "my Focus", "Focusé", "Work", "Bridge Alarm: Call")) assertFalse(
            title,
            source.acceptsTitle(title),
        )
        assertTrue(PrefixRule.matches("[!]Walk", "[!]"))
        assertFalse(PrefixRule.matches("Ax", "A.*"))
        assertTrue(PrefixRule.matches("¡CAFÉ! cita", "¡Cafe\u0301!"))
        assertFalse(PrefixRule.matches("anything", " "))
        assertFalse(PrefixRule.valid("\u200b"))
        assertFalse(PrefixRule.valid("no\nline"))
        assertFalse(PrefixRule.valid("A".repeat(41)))
        assertTrue(PrefixRule.matches(" Alarma Reto — Cita", null))
    }

    @Test
    fun contentRemovedOnlyAtTheStartOfPrefixRules() {
        assertEquals("Morning run", source.promptTitle(timed.title))
        assertEquals(timed.title, source.copy(mode = Mode.TIMED).promptTitle(timed.title))
        assertEquals("Coffee Focus", source.promptTitle("Coffee Focus"))
        assertEquals(
            "Morning run",
            ReadCalendar(
                    source.copy(phraseStyle = PhraseStyle.SMART),
                    CalendarChoice("work", 2, "Work", "example", true, false),
                    CalendarScan(listOf(timed)),
                )
                .phraseFor(timed, null, false, TitleGenerator { title, _, _ -> title }),
        )
    }

    @Test
    fun changingFilterCannotCancelSnoozeOrRearmCompletedEvent() {
        val updated = source.copy(prefix = "Travel")
        assertEquals(State.CANCELLED, Rules.merge(updated, timed, old, 1000, "x")?.state)
        val sleeping = old.copy(snoozes = 1)
        assertEquals(sleeping.fire, Rules.merge(updated, timed, sleeping, 1000, "x")?.fire)
        assertEquals(sleeping.phrase, Rules.merge(updated, timed, sleeping, 1000, "x")?.phrase)
        assertEquals(
            State.DONE,
            Rules.merge(updated, timed, old.copy(state = State.DONE), 1000, "x")?.state,
        )
        assertEquals(
            State.RINGING,
            Rules.merge(updated, timed, old.copy(state = State.RINGING), 1000, "x")?.state,
        )
        assertTrue(Rules.merge(updated, timed, old.copy(custom = true), 1000, "x")!!.active)
    }

    @Test
    fun reviewCountsOnlyAffectedRows() {
        val next = timed.copy(title = "New: lunch", event = "two")
        val impact =
            ruleImpact(
                source.copy(prefix = "New"),
                CalendarReport(
                    listOf(timed, next, next.copy(allDay = true), next.copy(cancelled = true)),
                ),
                listOf(old),
                1L,
            )
        assertEquals(listOf(next), impact.additions)
        assertEquals(listOf(timed), impact.removals)
        assertEquals(1, impact.total)
    }

    @Test
    fun fixesAreExactAndPrivateDoesNotRunTheModel() {
        val none = TitleGenerator { _, _, _ -> throw AssertionError("Unexpected suggestion") }
        val answer = ManualPhrase.FIXED.resolve("new", "  ¡Café  con leche!  ", null, none, false)
        assertEquals("¡Café  con leche!", answer)
        assertFalse(Puzzle(answer!!, answer).matches("¡Café con leche!"))
        assertTrue(Puzzle(answer, answer).matches(" ¡Café  con leche! "))
        listOf("", "  ", "\u200b", "x\ny", "x".repeat(61)).forEach {
            assertNull(ManualPhrase.FIXED.resolve("", it, null, none, false))
        }
        assertEquals(
            "Estoy listo para hoy",
            ManualPhrase.PRIVATE.resolve("secret", "", null, none, true),
        )
        assertEquals("I am ready for today", ManualPhrase.SMART.resolve("", "", null, none, false))
    }

    @Test
    fun smartRegeneratesOnlyWhenAppropriate() {
        var runs = 0
        val fresh = TitleGenerator { title, _, _ ->
            runs++
            "Try $title"
        }
        val saved = old.copy(phraseMode = ManualPhrase.SMART, snoozes = 2)
        assertEquals(old.phrase, ManualPhrase.SMART.resolve(old.title, "", saved, fresh, false))
        assertEquals(0, runs)
        assertEquals("Try Plan", ManualPhrase.SMART.resolve("Plan", "", saved, fresh, true))
        assertEquals(1, runs)
        assertEquals(
            "I am ready for today",
            ManualPhrase.SMART.resolve("Plan", "", null, TitleGenerator { _, _, _ -> null }, false),
        )
    }

    @Test
    fun namesAndStylesHaveNoScheduleIdentity() {
        val v =
            ViewData(
                alarms = listOf(old),
                sources = listOf(source),
                categories = listOf(Category("c", "Family", 1, "leaf")),
                links = mapOf(source.id to "c"),
            )
        val renamed = v.copy(categories = listOf(Category("c", "Study", 3, "sun")))
        assertEquals("Study", renamed.category(source.id)?.name)
        assertEquals(v.alarms, renamed.alarms)
        assertEquals(v.sources, renamed.sources)
        assertEquals(old, renamed.copy(categories = emptyList()).alarms.single())
    }

    @Test
    fun assistantUsesLocalPrefixWithoutAccount() {
        val calendar = CalendarChoice("work", 22, "Studio", "never-show", true, true)
        val text = voiceExample(listOf(calendar), listOf(source))
        assertTrue(text.example.contains("Focus "))
        assertTrue(text.note.contains("Focus"))
        assertFalse(text.example.contains(calendar.account))
    }
}
