package app.bridgealarm

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class BubbleDayTest {
    private val zone = ZoneId.of("America/Mexico_City")

    private fun at(hour: Int, minute: Int = 0, day: Int = 17) =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun countsEachBubbleSeparatelyAndStartsOverAtLocalMidnight() {
        var day = BubbleDay()
        repeat(3) { day = day.plus("water", at(9 + it), zone) }
        day = day.plus("stretch", at(13), zone)
        assertEquals(mapOf("water" to 3, "stretch" to 1), day.on(at(23, 59), zone))
        assertEquals(emptyMap<String, Int>(), day.on(at(0, 1, day = 18), zone))
        day = day.plus("water", at(0, 1, day = 18), zone)
        assertEquals(mapOf("water" to 1), day.on(at(8, day = 18), zone))
    }

    @Test
    fun survivesSavingAndIgnoresDamagedLines() {
        val saved = BubbleDay().plus("a", at(9), zone).plus("a", at(10), zone).plus("b", at(11), zone)
        assertEquals(saved, BubbleDay.read(saved.write()))
        val damaged = BubbleDay.read("2026-12-17\na\t2\n\tx\nb\tnope\nc\t-1")
        assertEquals(mapOf("a" to 2), damaged.counts)
        assertEquals(BubbleDay(), BubbleDay.read(null))
    }

    @Test
    fun tallyShowsActiveBubblesAndAnyThatAppearedToday() {
        fun entry(id: String, text: String, enabled: Boolean, color: BubbleColor = BubbleColor.OCEAN) =
            BubbleEntry(id, BubbleRule(text = text, enabled = enabled, color = color))
        val items =
            bubbleTally(
                listOf(
                    entry("water", "  bring the water", true, BubbleColor.BERRY),
                    entry("paused", "Paused today", false),
                    entry("quiet", "Never shown", false),
                    entry("emoji", "💧 7 sips", true),
                ),
                mapOf("water" to 12, "paused" to 2),
            )
        assertEquals(listOf("water", "paused", "emoji"), items.map { it.id })
        assertEquals(BubbleTallyItem("water", "B", BubbleColor.BERRY, 12, "bring the water"), items[0])
        assertEquals("7", items[2].letter)
        assertEquals(0, items[2].count)
    }

    @Test
    fun deletingABubbleRemovesOnlyItsCountToday() {
        val now = 1_766_000_000_000L
        val day = BubbleDay().plus("water", now, zone).plus("stretch", now, zone)
        assertEquals(mapOf("stretch" to 1), day.without("water").on(now, zone))
        assertEquals(day, day.without("missing"))
    }
}
