package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class ArtworkTest {
    @Test
    fun everyCellOfTheNewSheetsHasItsOwnPicture() {
        val sheets =
            listOf(
                ArtSheet.ACTIONS,
                ArtSheet.PHRASES,
                ArtSheet.EXTRAS,
                ArtSheet.SETTINGS,
                ArtSheet.ALARMS,
            )
        for (sheet in sheets) {
            val pictures = Artwork.entries.filter { it.sheet == sheet }
            assertEquals("$sheet", (0..8).toList(), pictures.map { it.cell })
            for (art in pictures) {
                assertEquals("$art", 320 / sheet.sample, art.size.width)
                assertEquals("$art", 320 / sheet.sample, art.size.height)
                assertTrue("$art", art.origin.x + art.size.width <= 960 / sheet.sample)
                assertTrue("$art", art.origin.y + art.size.height <= 960 / sheet.sample)
            }
        }
    }

    @Test
    fun noTwoNamesShareAPicture() {
        val pictures = Artwork.entries
        assertEquals(pictures.size, pictures.distinctBy { it.sheet to it.cell }.size)
    }
}
