package app.bridgealarm

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BubbleDotTest {
    private val area = DotArea(0, 100, 1000, 2100)
    private val size = 100
    private val gap = 20

    @Test
    fun remindersSavedBeforePersistentBubblesLoadWithItOff() {
        val rule = BubbleRule(text = "Bring the water", enabled = true)
        val old = BubbleCodec.encode(rule).apply {
            remove("persistent")
            remove("dock")
        }
        val loaded = BubbleCodec.decode(old, enabled = true)
        assertFalse(loaded.persistent)
        assertEquals(BubbleDock.BOTTOM_RIGHT, loaded.dock)
        assertEquals(rule, loaded)
    }

    @Test
    fun persistentChoiceAndPositionSurviveSavingAndUnknownPositionsFallBack() {
        val rule = BubbleRule(text = "Stretch", persistent = true, dock = BubbleDock.CENTER_LEFT)
        val entries = listOf(BubbleEntry("a", rule.copy(enabled = true)))
        assertEquals(entries, BubbleCodec.read(BubbleCodec.write(entries)))
        val future = BubbleCodec.encode(rule).put("dock", "SOMEWHERE_NEW")
        assertEquals(BubbleDock.BOTTOM_RIGHT, BubbleCodec.decode(future).dock)
    }

    @Test
    fun pinsRoundTripAndIgnoreDamagedValues() {
        val pins = mapOf("a" to null, "b" to DotSpot(.25f, 1f))
        assertEquals(pins, BubblePins.read(BubblePins.write(pins)))
        assertEquals(emptyMap<String, DotSpot?>(), BubblePins.read("not json"))
        val damaged = JSONObject().put("c", JSONObject().put("x", 7.0).put("y", .5)).toString()
        assertEquals(mapOf("c" to null), BubblePins.read(damaged))
    }

    @Test
    fun everyPositionStartsInsideTheFreeAreaAtItsCornerOrEdge() {
        for (dock in BubbleDock.entries) {
            val p = DotLayout.origin(dock, 0, area, size, gap)
            assertTrue(dock.name, p.x in area.left..area.right - size)
            assertTrue(dock.name, p.y in area.top..area.bottom - size)
            val expectedX = listOf(area.left, (area.left + area.right - size) / 2, area.right - size)
            val expectedY = listOf(area.top, area.top + (area.height - size) / 2, area.bottom - size)
            assertEquals(dock.name, expectedX[dock.column], p.x)
            assertEquals(dock.name, expectedY[dock.row], p.y)
        }
    }

    @Test
    fun bubblesAtOnePositionNeverOverlap() {
        for (dock in BubbleDock.entries) {
            val points = (0 until 24).map { DotLayout.origin(dock, it, area, size, gap) }
            assertEquals(dock.name, points.size, points.toSet().size)
            for (i in points.indices) for (j in i + 1 until points.size) {
                val a = points[i]
                val b = points[j]
                val apart = kotlin.math.abs(a.x - b.x) >= size || kotlin.math.abs(a.y - b.y) >= size
                assertTrue("${dock.name} $i overlaps $j", apart)
            }
        }
    }

    @Test
    fun aDraggedSpotFollowsTheScreenWhenItRotates() {
        val dragged = DotPoint(area.right - size, area.top)
        val spot = DotLayout.spot(dragged, area, size)
        assertEquals(dragged, DotLayout.origin(spot, area, size))
        val landscape = DotArea(0, 0, 2000, 1000)
        assertEquals(DotPoint(landscape.right - size, landscape.top), DotLayout.origin(spot, landscape, size))
    }

    @Test
    fun theOpenCardGrowsTowardTheMiddleAndStaysOnScreen() {
        val right = DotLayout.origin(BubbleDock.BOTTOM_RIGHT, 0, area, size, gap)
        val card = DotLayout.card(right, size, 700, 300, area)
        assertEquals(right.x + size - 700, card.x)
        assertEquals(right.y + size - 300, card.y)
        val left = DotLayout.origin(BubbleDock.TOP_LEFT, 0, area, size, gap)
        assertEquals(left, DotLayout.card(left, size, 700, 300, area))
        val wide = DotLayout.card(DotLayout.origin(BubbleDock.CENTER, 0, area, size, gap), size, 1400, 300, area)
        assertEquals(area.left, wide.x)
    }

    @Test
    fun theLetterSkipsLeadingSymbols() {
        assertEquals("B", bubbleLetter("  ¡bring the water!"))
        assertEquals("•", bubbleLetter("!!!"))
        // A letter outside the basic range is two UTF-16 units but one character.
        assertEquals("\uD801\uDC00", bubbleLetter("\uD801\uDC28 stretch"))
    }
}
