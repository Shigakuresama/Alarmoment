package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class CategoryFoldsTest {
    private val work = Category("work", "Work", 2, "work")

    @Test
    fun recentStartsOpenAndStaysFoldedAfterARestart() {
        val prefs = MemoryPrefs()
        val folds = CategoryFolds(prefs, filtering = false)
        assertFalse(RECENT_FOLD in folds.ids)
        folds.toggle(RECENT_FOLD)
        folds.retain(listOf(work))
        assertTrue(RECENT_FOLD in CategoryFolds(prefs, filtering = false).ids)
    }

    @Test
    fun aSearchOpensRecentWithoutChangingTheSavedChoice() {
        val prefs = MemoryPrefs()
        CategoryFolds(prefs, filtering = false).toggle(RECENT_FOLD)
        val search = CategoryFolds(prefs, filtering = true)
        assertFalse(RECENT_FOLD in search.ids)
        search.toggle(RECENT_FOLD)
        search.toggle(RECENT_FOLD)
        assertTrue(RECENT_FOLD in CategoryFolds(prefs, filtering = false).ids)
    }

    @Test
    fun collapsingEveryCategoryLeavesRecentAlone() {
        val folds = CategoryFolds(MemoryPrefs(), filtering = false)
        folds.toggleAll(setOf("work", ""))
        assertFalse(RECENT_FOLD in folds.ids)
        folds.toggle(RECENT_FOLD)
        folds.toggleAll(setOf("work", ""))
        assertEquals(setOf(RECENT_FOLD), folds.ids)
    }

    @Test
    fun aDeletedCategoryIsForgotten() {
        val folds = CategoryFolds(MemoryPrefs(), filtering = false)
        folds.toggleAll(setOf("work", "gone"))
        folds.retain(listOf(work))
        assertEquals(setOf("work"), folds.ids)
    }
}
