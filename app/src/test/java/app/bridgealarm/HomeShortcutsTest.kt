package app.bridgealarm

import java.util.Locale
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** The home-screen widget's text and the Quick Settings tile's state, without Android. */
class HomeShortcutsTest {
    private val previous = Locale.getDefault()

    // tr() follows the default locale; the assertions below are in English.
    @Before fun english() = Locale.setDefault(Locale.US)

    @After fun restore() = Locale.setDefault(previous)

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
    fun widgetKeepsEveryReminderForTheLayoutToFit() {
        val many =
            (1..6).map { BubbleEntry("r$it", BubbleRule(text = "Reminder $it", enabled = true)) }
        assertEquals(6, model(emptyList(), many).bubbles.size)
    }

    @Test
    fun compactWidgetKeepsRoomForTheAlarmBeforeAnyCircle() {
        // 110dp: no room left beside the time and +, so no circles and no "+k".
        assertEquals(WidgetFit(false, 0, 0), widgetFit(110f, 40f, 4, 1f))
        // Narrow but not tiny: only a summary.
        assertEquals(WidgetFit(false, 0, 4), widgetFit(165f, 40f, 4, 1f))
        // The width the review measured: four circles no longer fit, so some become "+k".
        val review = widgetFit(210f, 60f, 4, 1f)
        assertFalse(review.large)
        assertEquals(1, review.circles)
        assertEquals(3, review.more)
        // Whatever is shown always leaves at least 72dp for the alarm.
        for (width in 110..400 step 5) for (count in 0..6) {
            val fit = widgetFit(width.toFloat(), 40f, count, 1f)
            val used = fit.circles * 42f + (if (fit.more > 0) 30f else 0f)
            assertTrue("$width dp, $count", used <= (width - 14f - 44f - 4f - 72f).coerceAtLeast(0f))
            // Nothing is dropped silently: shown circles plus "+k" always add up.
            if (fit.tally) assertEquals(count, fit.circles + fit.more)
        }
        assertEquals(WidgetFit(false, 2, 0), widgetFit(225f, 40f, 2, 1f))
    }

    @Test
    fun largeLayoutOnlyWhenTheTimeKeepsItsHeight() {
        val withTally = widgetLargeHeight(true, 1f)
        assertTrue(withTally > 110f)
        assertTrue(widgetLargeHeight(false, 1f) < withTally)
        assertTrue(widgetLargeHeight(true, 2f) > withTally)
        // The 110dp height from the review stays compact while a reminder shows.
        assertFalse(widgetFit(250f, 110f, 1, 1f).large)
        assertTrue(widgetFit(250f, withTally, 1, 1f).large)
        assertFalse(widgetFit(250f, withTally, 1, 2f).large)
        // The large layout's tally has its own row: up to four circles, then "+k".
        assertEquals(WidgetFit(true, 4, 0), widgetFit(250f, 250f, 4, 1f))
        assertEquals(WidgetFit(true, 4, 2), widgetFit(250f, 250f, 6, 1f))
        assertEquals(WidgetFit(true, 1, 3), widgetFit(110f, 250f, 4, 1f))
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
