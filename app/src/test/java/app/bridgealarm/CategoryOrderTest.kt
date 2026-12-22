package app.bridgealarm

import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class CategoryOrderTest {
    private val art = Category("art", "Art", 0, "paint")
    private val home = Category("home", "Home", 1, "home")
    private val work = Category("work", "Work", 2, "work")
    private val categories = listOf(art, home, work)

    @Test
    fun withoutAChoiceNamesDecideAndNoCategoryIsLast() {
        assertEquals(listOf("art", "home", "work", ""), categoryPlaces(categories, emptyList()))
    }

    @Test
    fun aMovedCategoryKeepsItsPlaceAndNewOnesJoinBeforeNoCategory() {
        val saved = listOf("work", "art", "")
        assertEquals(listOf("work", "art", "home", ""), categoryPlaces(categories, saved))
        // Someone who moved "No category" keeps it there. New categories then go to the end.
        assertEquals(
            listOf("", "work", "art", "home"),
            categoryPlaces(categories, listOf("", "work", "art")),
        )
    }

    @Test
    fun deletedCategoriesLeaveNoGap() {
        assertEquals(
            listOf("work", "art", "home", ""),
            categoryPlaces(categories, listOf("gone", "work", "older", "art", "")),
        )
    }

    @Test
    fun movingPastAHiddenCategoryLeavesItWhereItWas() {
        val all = listOf("art", "home", "work", "")
        // Home has no alarms today, so only three headings are on screen.
        val shown = listOf("art", "work", "")
        assertEquals(listOf("work", "art", "home", ""), moveCategory(all, shown, "work", 0))
        assertEquals(listOf("home", "work", "art", ""), moveCategory(all, shown, "art", 1))
        assertEquals(listOf("home", "work", "", "art"), moveCategory(all, shown, "art", 2))
        assertEquals(all, moveCategory(all, shown, "work", 1))
        assertEquals(all, moveCategory(all, listOf("work"), "work", 0))
    }

    @Test
    fun aHeadingTakesThePlaceItsMiddleHasReached() {
        val others = listOf(100f, 160f, 220f)
        assertEquals(0, placeAt(others, 60f))
        assertEquals(1, placeAt(others, 101f))
        assertEquals(2, placeAt(others, 219f))
        assertEquals(3, placeAt(others, 500f))
        assertEquals(0, placeAt(emptyList(), 500f))
    }

    @Test
    fun headingsCountTheAlarmsOpenAboveThem() {
        val rows = linkedMapOf("work" to 3, "art" to 0, "" to 2)
        assertEquals(7, headingIndex(7, rows, rows.keys.toList(), "work"))
        assertEquals(11, headingIndex(7, rows, rows.keys.toList(), "art"))
        assertEquals(12, headingIndex(7, rows, rows.keys.toList(), ""))
        // Everything folds while a heading is held.
        assertEquals(9, headingIndex(7, emptyMap(), rows.keys.toList(), ""))
    }

    @Test
    fun everyListOfCategoriesFollowsTheSavedOrder() {
        val prefs = MemoryPrefs()
        assertEquals(categories, categories.inChosenOrder(prefs))
        CategoryOrder(prefs).save(listOf("work", "", "art"))
        assertEquals(listOf(work, art, home), categories.inChosenOrder(prefs))
    }

    @Test
    fun theOrderIsSavedForTheNextLaunch() {
        val prefs = MemoryPrefs()
        assertEquals(emptyList<String>(), CategoryOrder(prefs).saved)
        CategoryOrder(prefs).save(listOf("work", "", "art"))
        assertEquals(listOf("work", "", "art"), CategoryOrder(prefs).saved)
    }

    @Test
    fun homeShowsTheSectionsInTheSavedOrder() {
        val now = 1_000_000L
        fun alarm(id: String, category: String) =
            Alarm(
                id,
                id,
                now + 3_600_000L,
                Task.MATH,
                state = State.ARMED,
                clock = "07:00",
                categoryId = category,
            )
        val view =
            ViewData(
                alarms = listOf(alarm("a", "art"), alarm("w", "work"), alarm("n", "")),
                categories = categories,
            )
        fun sections(order: List<String>) =
            presentHome(
                    view,
                    HomeOptions(grouped = true),
                    false,
                    now,
                    Locale.US,
                    ZoneOffset.UTC,
                    order,
                )
                .upcoming
                .map { it.category?.id.orEmpty() }
        assertEquals(listOf("art", "work", ""), sections(emptyList()))
        assertEquals(listOf("", "work", "art"), sections(listOf("", "work", "home", "art")))
    }
}
