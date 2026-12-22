package app.bridgealarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiPhrasingTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val studio = Source("studio", Mode.TIMED, 0, Task.PHRASE, PhraseStyle.SMART)

    private fun event(id: String, title: String, after: Long, source: String = "studio") =
        Alarm(id, title, now + after, Task.PHRASE, source, state = State.ARMED)

    private fun impact(vararg titles: String) =
        RuleImpact(
            titles.mapIndexed { index, title ->
                val at = now + (index + 1) * hour
                PreviewTime(Occurrence("event$index", at, title, at), at, null, false)
            },
            emptyList(),
            0,
            0,
            0,
        )

    @Test
    fun aCalendarsExamplesAreItsNextDifferentTitles() {
        val rule = studio.copy(mode = Mode.PREFIX, prefix = "Wake")
        val coming = impact("Wake: Piano", "Wake: Piano", "Wake: Studio review", "Wake:", "Wake: Yoga", "Wake: Dinner")
        assertEquals(listOf("Piano", "Studio review", "Yoga"), exampleTitles(rule, coming, emptyList()))
    }

    @Test
    fun aCalendarThatCantBeReadUsesTheAlarmsItAlreadyHas() {
        val alarms =
            listOf(
                event("b", "Studio review", 2 * hour),
                event("a", "Piano", hour),
                event("c", "Other", hour, source = "other"),
                event("d", "Done", hour).copy(state = State.DONE),
            )
        assertEquals(listOf("Piano", "Studio review"), exampleTitles(studio, null, alarms))
        // Read, and nothing is coming.
        assertEquals(emptyList<String>(), exampleTitles(studio, impact(), alarms))
    }

    @Test
    fun everySampleCanBeTypedAndNamesItsTitle() {
        for (tone in AiTone.entries) for (spanish in listOf(false, true)) {
            val samples = phraseSamples(tone, spanish)
            assertEquals(3, samples.size)
            for ((title, phrase) in samples) {
                assertEquals(phrase, TypedPhrase.custom(phrase))
                assertTrue(phrase, phrase.length <= 56)
                val words = title.lowercase().split(" ").filter { it.length > 3 }
                assertTrue("$title: $phrase", words.any { it.take(4) in phrase.lowercase() })
            }
        }
        assertEquals(18, AiTone.entries.flatMap { tone ->
            listOf(false, true).flatMap { phraseSamples(tone, it) }
        }.map { it.phrase }.toSet().size)
    }
}
