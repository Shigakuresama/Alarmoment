package app.bridgealarm

import android.content.SharedPreferences
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.core.content.edit
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val ORDER = "home.categoryOrder"
private const val HEADING = "category:"

internal fun categoryKey(id: String) = HEADING + id

/**
 * Every category's place on Home, where the empty ID is "No category". Saved places come first.
 * A category without one joins in the given order, before "No category" while that is last.
 */
internal fun categoryPlaces(categories: List<Category>, saved: List<String>): List<String> {
    val known = categories.map { it.id }
    val placed = saved.distinct().filter { it.isEmpty() || it in known }
    val added = known - placed.toSet()
    return if ("" in placed && placed.last().isNotEmpty()) placed + added
    else placed.filter { it.isNotEmpty() } + added + ""
}

/** Moves [id] to a new place among the [shown] headings. Categories not on screen stay put. */
internal fun moveCategory(
    all: List<String>,
    shown: List<String>,
    id: String,
    to: Int,
): List<String> {
    val others = shown - id
    if (others.isEmpty() || to == shown.indexOf(id)) return all
    val rest = all - id
    val at = if (to <= 0) rest.indexOf(others.first()) else rest.indexOf(others[to - 1]) + 1
    return rest.take(at) + id + rest.drop(at)
}

/** The place of a heading whose [middle] has passed some of the other headings' [centers]. */
internal fun placeAt(centers: List<Float>, middle: Float): Int = centers.count { it < middle }

private fun savedPlaces(prefs: SharedPreferences) =
    prefs.getString(ORDER, null)?.split('\n').orEmpty()

/** Every list of categories follows the order chosen on Home. */
internal fun List<Category>.inChosenOrder(prefs: SharedPreferences): List<Category> {
    val saved = savedPlaces(prefs)
    if (saved.isEmpty()) return this
    val places = categoryPlaces(this, saved)
    return sortedBy { places.indexOf(it.id) }
}

/** The order chosen by hand. It changes only the lists, never the alarms. */
@Stable
internal class CategoryOrder(private val prefs: SharedPreferences) {
    var saved by mutableStateOf(savedPlaces(prefs))
        private set

    fun save(ids: List<String>) {
        if (ids == saved) return
        saved = ids
        prefs.edit { putString(ORDER, ids.joinToString("\n")) }
    }
}

/** A heading's index in the list. [rows] holds how many alarms show under each heading. */
internal fun headingIndex(first: Int, rows: Map<String, Int>, order: List<String>, id: String) =
    first + order.takeWhile { it != id }.sumOf { 1 + (rows[it] ?: 0) }

/**
 * Holding a heading picks it up. Every category folds while it moves, so the whole order fits on
 * the screen, and opens again afterwards as it was.
 */
@Stable
internal class CategoryDrag(prefs: SharedPreferences) {
    private val order = CategoryOrder(prefs)

    /** The heading in the air. */
    var id by mutableStateOf<String?>(null)
        private set

    private var moving by mutableStateOf<List<String>?>(null)

    /** The order to show now. Empty while names decide. */
    val places
        get() = moving ?: order.saved

    /** Whether someone has already found out that headings move. */
    val used
        get() = order.saved.isNotEmpty()

    /**
     * Pixels to leave empty above and below the list while a heading is held. Without them a short
     * list can't scroll far enough to fold around the finger, and the heading would lose its place.
     */
    var room by mutableIntStateOf(0)
        private set

    /** Where the finger holds the heading's top edge, from the top of the list. */
    private var top by mutableFloatStateOf(0f)
    private var from = 0f
    private var list: LazyListState? = null
    private var padding = 0
    private var rows = emptyMap<String, Int>()
    private var shown = emptyList<String>()
    private var first = 0

    private fun find(id: String) =
        list?.layoutInfo?.visibleItemsInfo?.firstOrNull { it.key == categoryKey(id) }

    /** An item's distance from the top of the list, whatever its padding is now. */
    private fun y(item: LazyListItemInfo) =
        item.offset + (list?.layoutInfo?.beforeContentPadding ?: 0)

    /**
     * [all] holds every category's place, and [rows] the headings on Home with the alarms open under
     * each. Returns false when there is nothing to move.
     */
    fun start(
        picked: String,
        list: LazyListState,
        all: List<String>,
        rows: Map<String, Int>,
    ): Boolean {
        if (id != null || rows.size < 2) return false
        this.list = list
        val item = find(picked) ?: return false
        this.rows = rows
        shown = rows.keys.toList()
        first = item.index - headingIndex(0, rows, shown, picked)
        val at = y(item)
        padding = list.layoutInfo.beforeContentPadding
        room = list.layoutInfo.viewportSize.height
        top = at.toFloat()
        from = top
        moving = all
        id = picked
        // The others fold away around the finger.
        list.requestScrollToItem(
            headingIndex(first, emptyMap(), shown, picked),
            padding + room - at,
        )
        return true
    }

    /** Returns true when the heading took another place. */
    fun move(by: Float): Boolean {
        top += by
        return settle()
    }

    private fun settle(): Boolean {
        val picked = id ?: return false
        val height = find(picked)?.size ?: return false
        val others = shown - picked
        val centers = others.map { other -> find(other)?.let { y(it) + it.size / 2f } }
        // Headings scrolled off the top come before every heading on the screen.
        val above = centers.indexOfFirst { it != null }
        if (above < 0) return false
        val to = above + placeAt(centers.filterNotNull(), top + height / 2f)
        if (to == shown.indexOf(picked)) return false
        moving = moving?.let { moveCategory(it, shown, picked, to) }
        shown = others.take(to) + picked + others.drop(to)
        return true
    }

    /** How far from its place in the list this heading is drawn. */
    fun lift(heading: String): Float =
        if (heading != id) 0f else find(heading)?.let { top - y(it) } ?: 0f

    /**
     * How far past an edge the heading is held, while there are places left that way. Picked up
     * near an edge, it waits until the finger moves towards it.
     */
    private fun pull(edge: Float): Float {
        val picked = id ?: return 0f
        val height = find(picked)?.size ?: return 0f
        val bottom = (list ?: return 0f).layoutInfo.viewportSize.height - height - edge
        val up = top - minOf(edge, from)
        val down = top - maxOf(bottom, from)
        return when {
            up < 0f && shown.first() != picked -> up
            down > 0f && shown.last() != picked -> down
            else -> 0f
        }
    }

    /** Scroll while the heading is held near an edge. */
    suspend fun follow(edge: Float) {
        snapshotFlow { pull(edge) != 0f }
            .collectLatest { near ->
                while (near) {
                    withFrameNanos {}
                    val step = pull(edge).coerceIn(-edge, edge) * .2f
                    if (step == 0f || list?.scrollBy(step) == 0f) break
                    settle()
                }
            }
    }

    /** The heading slides into its place. The alarms then open again around it. */
    suspend fun drop() {
        val picked = id ?: return
        // Saved first, so leaving the page during the short slide can't lose it.
        order.save(places)
        try {
            animate(lift(picked), 0f, animationSpec = tween(130)) { left, _ ->
                find(picked)?.let { top = y(it) + left }
            }
        } finally {
            open(shown)
        }
    }

    fun cancel() = open(rows.keys.toList())

    /** The alarms open again around the heading, in this [order]. */
    private fun open(order: List<String>) {
        val picked = id ?: return
        val at = find(picked)?.let(::y)
        id = null
        moving = null
        room = 0
        if (at != null)
            list?.requestScrollToItem(headingIndex(first, rows, order, picked), padding - at)
    }

    /** One place up or down, for a screen reader. */
    fun step(id: String, all: List<String>, shown: List<String>, by: Int) =
        order.save(moveCategory(all, shown, id, shown.indexOf(id) + by))
}

/** Hold and drag. Letting go of a held heading doesn't also tap it. */
@Composable
internal fun Modifier.movableCategory(
    drag: CategoryDrag,
    id: String,
    start: () -> Boolean,
    dropped: () -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val pick by rememberUpdatedState(start)
    val done by rememberUpdatedState(dropped)
    return pointerInput(drag, id) {
        detectDragGesturesAfterLongPress(
            onDragStart = {
                if (pick()) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            },
            onDragEnd = {
                if (drag.id == id)
                    scope.launch {
                        drag.drop()
                        done()
                    }
            },
            onDragCancel = { if (drag.id == id) drag.cancel() },
        ) { _, by ->
            if (drag.id == id && drag.move(by.y))
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }
}
