package app.bridgealarm

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class BubbleFeaturesTest {
    @Test
    fun mixCoversEightPathsAndNeverStops() {
        val random = Random(8)
        val paths = List(500) { BubbleDirection.MIX.pick(false, random) }.toSet()
        assertFalse(BubbleDirection.STILL in paths)
        assertEquals(8, paths.size)
    }

    @Test
    fun newLooksSurviveAndKeepLegacyDirections() {
        for (shape in BubbleShape.entries) {
            val rule =
                BubbleRule(
                    text = "Agua",
                    direction = BubbleDirection.UP_LEFT,
                    shape = shape,
                    light = BubbleLight.BOTH,
                    intervalMs = 800,
                )
            val json = BubbleCodec.encode(rule)
            assertEquals("UP", json.getString("direction"))
            assertEquals(rule, BubbleCodec.decode(json))
            for (key in listOf("diagonal", "shape", "light", "intervalMs")) json.remove(key)
            assertEquals(
                BubbleRule(text = "Agua", direction = BubbleDirection.UP),
                BubbleCodec.decode(json),
            )
            assertTrue(shape.side < .25f && shape.top + shape.bottom < .5f)
        }
    }

    @Test
    fun diagonalsKeepTheLongAxisSpeed() {
        for (direction in BubbleDirection.entries.filter { it.diagonal }) {
            val (x, y) = direction.travel(300f, 400f)
            assertEquals(400f, kotlin.math.hypot(x, y), .01f)
            assertTrue(x * direction.x > 0 && y * direction.y > 0)
        }
    }

    @Test
    fun lightPeaksOncePerIntervalAndRespectsReducedMotion() {
        val rule =
            BubbleRule(
                light = BubbleLight.TEXT,
                intervalMs = 800,
                opacity = 30,
                textOpacity = 70,
            )
        assertEquals(rule, rule.lit(0, true))
        assertEquals(80, rule.lit(400, true).textOpacity)
        assertEquals(30, rule.lit(400, true).opacity)
        // Battery Saver can turn animations off. The lit part then stays lit instead of dim.
        for (time in listOf(0L, 400L, 799L))
            assertEquals(rule.copy(textOpacity = 80), rule.lit(time, false))
        val still = rule.copy(light = BubbleLight.BACKGROUND, textOpacity = 95)
        assertEquals(80, still.lit(0, false).opacity)
        assertEquals(95, still.lit(0, false).textOpacity)
        assertEquals(95, still.copy(light = BubbleLight.OFF).lit(0, false).textOpacity)
        assertEquals(rule, rule.lit(800, true))
        assertEquals(75, rule.lit(1000, true).textOpacity)
        val slow = rule.copy(light = BubbleLight.BOTH, intervalMs = 5000, textOpacity = 25)
        assertEquals(.25f, slow.textAlpha, .001f)
        assertEquals(.8f, slow.lit(600, true).textAlpha, .001f)
        assertEquals(80, slow.lit(5600, true).opacity)
        for (time in listOf(1200L, 2500L, 4999L)) assertEquals(slow, slow.lit(time, true))
        assertEquals(.7f, slow.copy(light = BubbleLight.OFF).textAlpha, .001f)
        // The circle that stays afterwards never pulses, so its letter stays readable.
        assertEquals(.7f, slow.circleTextAlpha, .001f)
        assertEquals(.95f, still.circleTextAlpha, .001f)
        assertFalse(rule.copy(text = "A", intervalMs = 399).valid)
    }

    @Test
    fun widgetReservesSpaceForOverflow() {
        assertEquals(WidgetFit(false, 1, 6), bubbleWidgetFit(110f, 40f, 7))
        assertEquals(WidgetFit(true, 2, 5), bubbleWidgetFit(240f, 144f, 7))
        assertEquals(WidgetFit(true, 3, 0), bubbleWidgetFit(240f, 144f, 3))
        // A list needs its heading and two rows. Below that, circles say more.
        assertEquals(WidgetFit(false, 4, 0), bubbleWidgetFit(240f, 111f, 4))
        assertEquals(WidgetFit(true, 2, 0), bubbleWidgetFit(240f, 112f, 2))
        assertEquals(WidgetFit(true, 1, 3), bubbleWidgetFit(240f, 112f, 4))
    }

    @Test
    fun dailyWidgetKeepsShownRemindersAfterPauseAndDropsThemTomorrow() {
        val entries =
            listOf(
                BubbleEntry("tea", BubbleRule(text = "Tea")),
                BubbleEntry("water", BubbleRule(text = "Water", enabled = true)),
            )
        val today = widgetBubbles(entries, mapOf("tea" to 4)) { it.ordinal }
        assertEquals(listOf("Tea", "Water"), today.map { it.text })
        assertEquals(4, today.sumOf { it.count })
        val tomorrow = widgetBubbles(entries, emptyMap()) { it.ordinal }
        assertEquals("Water", tomorrow.single().text)
        assertEquals(0, tomorrow.single().count)
    }
}
