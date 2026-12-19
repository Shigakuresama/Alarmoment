package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

/** The home-screen widget's text and the Quick Settings tile's state, without Android. */
class HomeShortcutsTest {
    private val pending = Alarm("pending", "First", 6 * 3600000L, Task.MATH, state = State.ERROR)
    private val armed = Alarm("armed", "Bring the water", 7 * 3600000L, Task.CODE, state = State.ARMED)
    private val water = BubbleEntry("water", BubbleRule(text = " bring the water ", enabled = true))
    private val stretch = BubbleEntry("stretch", BubbleRule(text = "Stretch", enabled = false))

    private fun model(
        alarms: List<Alarm>,
        reminders: List<BubbleEntry> = emptyList(),
        counts: Map<String, Int> = emptyMap(),
    ) = widgetModel(alarms, reminders, counts, { "T$it" }, { "D$it" }, { it.ordinal })

    @Test
    fun widgetShowsTheSameNextAlarmAsHome() {
        val shown = model(listOf(pending, armed))
        assertEquals("Next alarm", shown.label)
        assertEquals("T${armed.fire}", shown.time)
        assertEquals("D${armed.fire} · Bring the water", shown.detail)
        assertEquals("Next alarm, T${armed.fire}, D${armed.fire} · Bring the water", shown.description)
        assertEquals("New alarm", shown.newAlarm)
        // A blank title never leaves a dangling separator.
        assertEquals("D${armed.fire}", model(listOf(armed.copy(title = "  "))).detail)
    }

    @Test
    fun widgetSaysWhenNothingIsScheduled() {
        val empty = model(emptyList())
        assertEquals("No alarm scheduled", empty.time)
        assertEquals("Tap + to add one", empty.detail)
        val done = model(listOf(armed.copy(state = State.DONE)))
        assertEquals("No alarm scheduled", done.time)
        // An alarm Android has not confirmed is never shown as scheduled.
        val unconfirmed = model(listOf(pending))
        assertEquals("Not scheduled", unconfirmed.time)
        assertEquals("Open Alarmoment to check", unconfirmed.detail)
    }

    @Test
    fun widgetTallyMatchesHomeOnlyWhileAReminderIsOn() {
        val counts = mapOf("water" to 4, "stretch" to 1)
        val tally = model(listOf(armed), listOf(water, stretch), counts).bubbles
        assertEquals(listOf("B", "S"), tally.map { it.letter })
        assertEquals(listOf(4, 1), tally.map { it.count })
        assertEquals(BubbleColor.entries.first().ordinal, tally.first().color)
        assertEquals("bring the water: 4 times today", tally.first().description)
        assertEquals("Stretch: 1 time today", tally.last().description)
        // Paused reminders leave the widget, even with counts from earlier today.
        val paused = listOf(water.copy(rule = water.rule.copy(enabled = false)), stretch)
        assertTrue(model(listOf(armed), paused, counts).bubbles.isEmpty())
    }

    @Test
    fun widgetKeepsAFewCirclesAndCountsTheRest() {
        val many =
            (1..6).map { BubbleEntry("r$it", BubbleRule(text = "Reminder $it", enabled = true)) }
        val shown = model(emptyList(), many)
        assertEquals(WIDGET_BUBBLES, shown.bubbles.size)
        assertEquals(2, shown.more)
        assertEquals(0, model(emptyList(), many.take(3)).more)
    }

    private fun mode(
        supported: Boolean = true,
        ready: Boolean = true,
        outside: Boolean = true,
        running: Boolean = true,
        entries: List<BubbleEntry> = listOf(water),
        paused: Set<String> = emptySet(),
    ) = bubbleTileMode(supported, ready, outside, running, entries, paused)

    @Test
    fun tileIsActiveOnlyWhileBubblesAreOnAndRunning() {
        assertEquals(BubbleTileMode.ON, mode())
        assertTrue(mode().active)
        assertEquals(BubbleTileMode.WAITING, mode(running = false))
        assertFalse(mode(running = false).active)
    }

    @Test
    fun tileOpensSetupWithoutAReminderOrAccess() {
        assertEquals(BubbleTileMode.SETUP, mode(supported = false))
        assertEquals(BubbleTileMode.SETUP, mode(ready = false))
        assertEquals(BubbleTileMode.SETUP, mode(outside = false))
        assertEquals(BubbleTileMode.SETUP, mode(entries = emptyList()))
        for (state in BubbleTileMode.entries - BubbleTileMode.ON) assertFalse(state.active)
    }

    @Test
    fun tileResumesOnlyWhatPauseTurnedOff() {
        val off = listOf(water.copy(rule = water.rule.copy(enabled = false)), stretch)
        assertEquals(BubbleTileMode.PAUSED, mode(entries = off, paused = setOf("water")))
        // Reminders switched off by hand are the person's choice: the tile opens the app instead.
        assertEquals(BubbleTileMode.OFF, mode(entries = off))
        assertEquals(BubbleTileMode.OFF, mode(entries = off, paused = setOf("deleted")))
    }
}
