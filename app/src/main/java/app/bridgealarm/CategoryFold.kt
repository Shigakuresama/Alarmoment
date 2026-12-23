package app.bridgealarm

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.edit

private const val FOLDED = "home.foldedCategoryIds"

/** The Recent list folds like a category. No category can have this ID. */
internal const val RECENT_FOLD = "recent:"

/** Only the presentation changes. The empty ID is the "No category" section. */
@Stable
internal class CategoryFolds(
    private val prefs: SharedPreferences,
    private val filtering: Boolean,
    initialMatches: Set<String> = emptySet(),
) {
    private var saved by mutableStateOf(prefs.getStringSet(FOLDED, null).orEmpty().toSet())
    var matches by mutableStateOf(initialMatches)
        private set

    val ids
        get() = if (filtering) matches else saved

    private fun persist(value: Set<String>) {
        if (saved == value) return
        saved = value
        prefs.edit { putStringSet(FOLDED, value) }
    }

    private fun update(value: Set<String>) {
        if (filtering) matches = value else persist(value)
    }

    fun toggle(id: String) = update(if (id in ids) ids - id else ids + id)

    fun toggleAll(visible: Set<String>) =
        update(if (ids.containsAll(visible)) ids - visible else ids + visible)

    fun reveal(id: String) {
        persist(saved - id)
        matches = matches - id
    }

    fun retain(categories: List<Category>) {
        val valid = categories.mapTo(mutableSetOf("", RECENT_FOLD)) { it.id }
        persist(saved.intersect(valid))
        matches = matches.intersect(valid)
    }
}

/** A new search opens matching sections without overwriting the normal view. */
@Composable
internal fun rememberCategoryFolds(
    prefs: SharedPreferences,
    view: ViewData,
    options: HomeOptions,
): CategoryFolds {
    val folds =
        rememberSaveable(
            options.category,
            options.origin,
            options.query,
            options.completedToday,
            saver =
                Saver(
                    save = { state: CategoryFolds -> ArrayList(state.matches) },
                    restore = { CategoryFolds(prefs, options.filtered, it.toSet()) },
                ),
        ) {
            CategoryFolds(prefs, options.filtered)
        }
    LaunchedEffect(folds, view.ready, view.categories) {
        if (view.ready) folds.retain(view.categories)
    }
    return folds
}
