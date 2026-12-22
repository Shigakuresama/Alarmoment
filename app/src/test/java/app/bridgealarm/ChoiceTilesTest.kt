package app.bridgealarm

import org.junit.Assert.assertEquals
import org.junit.Test

class ChoiceTilesTest {
    @Test
    fun oneLineWhileEveryLabelFits() {
        assertEquals(3, segmentColumns(3, 330f, 100f, 4f))
        assertEquals(2, segmentColumns(2, 330f, 160f, 4f))
        assertEquals(1, segmentColumns(1, 330f, 500f, 4f))
    }

    @Test
    fun threeStackInsteadOfLeavingOneAlone() {
        assertEquals(1, segmentColumns(3, 330f, 140f, 4f))
    }

    @Test
    fun longerListsWrapWithoutALonelyLastCell() {
        // 4 + 3, not 6 + 1 or 5 + 2.
        assertEquals(4, segmentColumns(7, 400f, 60f, 4f))
        assertEquals(3, segmentColumns(6, 330f, 100f, 4f))
        assertEquals(2, segmentColumns(4, 330f, 100f, 4f))
        assertEquals(2, segmentColumns(5, 330f, 140f, 4f))
    }

    @Test
    fun aLabelWiderThanHalfTheRowGetsItsOwn() {
        assertEquals(1, segmentColumns(4, 330f, 200f, 4f))
        assertEquals(1, segmentColumns(2, 330f, 200f, 4f))
    }
}
