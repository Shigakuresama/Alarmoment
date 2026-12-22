package app.bridgealarm

import android.Manifest
import androidx.compose.ui.test.*
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** A different AI phrase every time an alarm rings. LiveChallengesTest rings them for real. */
class AiRingsTest : StandInAi() {
    private val switch = "New AI phrase every ring"

    private fun asked() = sent.filter { it.getString("action") == "aiRings" }

    private fun topics(request: JSONObject) =
        request.getJSONArray("titles").let { rows ->
            List(rows.length()) { rows.getJSONObject(it).getString("title") }
        }

    /** What starting to ring does to the phrases, without the sound and the lock screen. */
    private fun ring(alarm: Alarm) {
        val key = PhraseNeeds.key(checkNotNull(alarm.smartTitle(rule(alarm))), spanish = false)
        ui.runOnUiThread { engine.ringPhrases.ring(alarm, key, System.currentTimeMillis()) }
    }

    private fun rule(alarm: Alarm) = engine.data.value.sources.firstOrNull { it.id == alarm.source }

    @Test
    fun aSmartAlarmHasItsNextPhraseReadyUntilTheSwitchIsOff() {
        val original = engine.data.value.alarms.map { it.id }.toSet()
        ui.onNodeWithContentDescription("Add alarm").performClick()
        ready("Manual alarm")
        fill("Label", "Antibiotic")
        choose("Daily")
        choose(switch)
        ready("New AI phrase every ring?")
        shot("ai-rings-consent")
        tap("Not now")
        ui.onNodeWithText(switch).assertIsOff()
        choose(switch)
        ready("New AI phrase every ring?")
        tap("Turn on")
        ui.onNodeWithText(switch).assertIsOn().performScrollTo()
        shot("ai-rings-editor")
        assertTrue("Nothing is sent before the alarm is saved", sent.isEmpty())
        try {
            tap("Save")
            waitFor { added(original).singleOrNull()?.state == State.ARMED }
            val alarm = added(original).single()
            assertEquals(ManualPhrase.SMART, alarm.phraseMode)
            waitFor { engine.nextAiPhrase(alarm) != null }
            val request = asked().single()
            assertEquals(listOf("Antibiotic"), topics(request))
            assertEquals("en", request.getString("lang"))
            assertEquals("gentle", request.getString("tone"))
            val first = checkNotNull(engine.nextAiPhrase(alarm))
            assertNotEquals("The alarm keeps its own for when the AI has none", alarm.phrase, first)

            val row = hasText("Antibiotic", substring = true) and hasClickAction()
            reveal(row)
            ui.onNode(row).performClick()
            reveal(hasText("Next AI phrase"))
            reveal(hasText(first))
            reveal(hasText("It changes every time it rings."))
            shot("ai-rings-next")
            ring(alarm)
            ready("Last time: “$first”")
            val second = checkNotNull(engine.nextAiPhrase(alarm))
            assertNotEquals(first, second)
            reveal(hasText(second))
            shot("ai-rings-last")

            ui.runOnUiThread { engine.aiRings = false }
            ready("Smart text")
            ui.onNodeWithText(second).assertDoesNotExist()
            ui.onNodeWithText(alarm.phrase).assertExists()
            assertEquals("Off means no more requests", 1, asked().size)
        } finally {
            val left = added(original).map { it.id }
            engine.removeBatch(left)
            waitFor { added(original).isEmpty() }
        }
    }

    @Test
    fun repeatedCalendarEventsGetAnotherPhraseEachTime() {
        assertTrue(ui.activity.has(Manifest.permission.READ_CALENDAR))
        val account = "music@example.invalid"
        fun afternoon(days: Long) =
            LocalDate.now().plusDays(days).atTime(17, 0).atZone(ZoneId.systemDefault()).toInstant()
                .toEpochMilli()
        val calendar = TestCalendar(ui.activity.contentResolver, "Music", account)
        try {
            for (day in 1L..2L) calendar.add(
                "Alarmoment Piano lesson",
                afternoon(day),
                afternoon(day) + 3_600_000,
            )
            engine.refresh()
            waitFor { engine.data.value.choices.any { it.account == account } }
            val id = engine.data.value.choices.single { it.account == account }.id
            fun lessons() =
                engine.data.value.alarms.filter { it.source == id && it.active }.sortedBy { it.fire }
            tab("Calendars")
            ready("Categories")
            skipGuide()
            reveal(hasText("Music"))
            tap("Music")
            reveal(hasText("Prefix"))
            tap("Prefix")
            ready("2 matching alarms")
            reveal(hasText("Smart text · Premium"))
            tap("Smart text · Premium")
            reveal(hasText(switch))
            tap(switch)
            ready("New AI phrase every ring?")
            tap("Turn on")
            reveal(hasText(switch))
            shot("ai-rings-calendar")
            reveal(hasText("Connect calendar"))
            tap("Connect calendar")
            ready("Confirm rule")
            tap("Confirm rule")
            waitFor { lessons().size == 2 && lessons().all { it.state == State.ARMED } }
            val (first, second) = lessons()
            waitFor { engine.nextAiPhrase(first) != null }
            // The prefix is only for the alarm rule, so the AI reads the event's name.
            assertEquals(listOf("Piano lesson"), topics(asked().single()))
            val phrase = engine.phraseFor(first)
            ring(first)
            assertNotEquals(phrase, engine.phraseFor(second))
        } finally {
            engine.data.value.sources.firstOrNull { source ->
                engine.data.value.choices.any { it.account == account && it.id == source.id }
            }
                ?.let { source ->
                    engine.disconnect(source)
                    waitFor { engine.data.value.sources.none { it.id == source.id } }
                }
            calendar.remove()
        }
    }
}
