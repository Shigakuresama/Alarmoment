package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class CategoryIconTest {
    @Test
    fun savedIconsStillHaveDistinctPictures() {
        val previous =
            setOf(
                "work",
                "sun",
                "home",
                "heart",
                "plane",
                "book",
                "leaf",
                "music",
                "friends",
                "sport",
                "clock",
                "calendar",
            )
        for (id in previous) assertEquals(id, CategoryIcon.from(id).id)
        val icons = CategoryIcon.entries
        assertEquals(icons.size, icons.distinctBy { it.id }.size)
        assertEquals(icons.size, icons.distinctBy { it.art }.size)
        assertSame(Artwork.WRITE, CategoryIcon.from("capybara").art)
        assertSame(Artwork.CAMERA, CategoryIcon.from("panda").art)
        assertEquals(CategoryIcon.CALENDAR, CategoryIcon.from("unknown"))
    }

    @Test
    fun newPicturesStayInsideTheSampledSheetAndDoNotReplaceMemoryCards() {
        val cells = Artwork.entries.filter { it.sheet == ArtSheet.CATEGORIES }
        assertEquals((0..15).toList(), cells.map { it.cell })
        for (art in cells) {
            assertTrue(art.origin.x >= 0 && art.origin.y >= 0)
            assertTrue(art.origin.x + art.size.width <= 1254 / art.sheet.sample)
            assertTrue(art.origin.y + art.size.height <= 1254 / art.sheet.sample)
        }
        val deck = Artwork.entries.filter { it.sheet == ArtSheet.CHARACTERS }
        assertEquals((0..8).toList(), deck.map { it.cell })
        assertSame(Artwork.PAIRS, deck[7])
    }
}
