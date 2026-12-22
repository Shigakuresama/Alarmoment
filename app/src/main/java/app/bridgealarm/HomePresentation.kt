package app.bridgealarm

import java.text.Collator
import java.time.ZoneId
import java.util.Locale

/** Home shows the calendar name once. Account names stay in the calendar picker. */
internal fun ViewData.alarmSourceText(row: Alarm, groupedByCategory: Boolean = false): String? {
    val tag = category(row)?.name
    val calendar = calendarLabels[row.source]?.title
    if (groupedByCategory) return calendar?.takeUnless { it == tag }
    return listOfNotNull(tag, calendar).distinct().joinToString(" · ").ifEmpty { null }
}

/** Row style only. Grouping by category is a separate choice; events are grouped in Calendars. */
internal enum class AlarmLayout {
    CARDS,
    COMPACT;

    fun label() =
        when (this) {
            CARDS -> tr("Cards", "Tarjetas")
            COMPACT -> tr("Compact", "Compacta")
        }
}

internal enum class AlarmOrigin {
    ALL,
    PERSONAL,
    CALENDAR,
    SHARED;

    fun label() =
        when (this) {
            ALL -> tr("All alarms", "Todas")
            PERSONAL -> tr("Personal", "Personales")
            CALENDAR -> tr("Calendar", "Calendario")
            SHARED -> tr("Shared", "Compartidas")
        }

    fun accepts(row: Alarm) =
        when (this) {
            ALL -> true
            PERSONAL -> row.manual
            CALENDAR -> !row.manual && !row.shared && !row.soundTest
            SHARED -> row.shared
        }
}

/** Null includes all categories. An empty ID asks for ungrouped alarms. */
internal data class HomeOptions(
    val layout: AlarmLayout = AlarmLayout.CARDS,
    val byName: Boolean = false,
    val origin: AlarmOrigin = AlarmOrigin.ALL,
    val category: String? = null,
    val query: String = "",
    val completedToday: Boolean = false,
    val grouped: Boolean = false,
) {
    val filtered
        get() =
            category != null || origin != AlarmOrigin.ALL || query.isNotBlank() || completedToday

    fun clearFilter() = HomeOptions(layout, byName, grouped = grouped)

    /** An edit should not take the user back to an unrelated alarm at the top of the list. */
    fun afterPersonalEdit(
        row: Alarm,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): HomeOptions =
        copy(
            origin = origin.takeIf { it.accepts(row) } ?: AlarmOrigin.ALL,
            category = category?.takeIf { it == row.categoryId },
            query = query.takeIf { row.matchesTitle(TitleWords.fold(it.trim())) }.orEmpty(),
            completedToday = completedToday && row.completedOn(now.localDay(zone), zone),
        )

    fun forCatalog(categories: List<Category>) =
        if (!category.isNullOrEmpty() && categories.none { it.id == category })
            copy(category = null)
        else this
}

private fun Alarm.matchesTitle(foldedQuery: String) =
    foldedQuery.isEmpty() || foldedQuery in TitleWords.fold(title)

internal fun Alarm.completedOn(day: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    completedAt > 0 && completedAt.localDay(zone) == day && !soundTest

/** A repeating personal alarm stopped today stays in the list at its next time. */
internal fun Alarm.stoppedToday(now: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    manual && repeats && active && completedOn(now.localDay(zone), zone)

internal data class AlarmSection(val rows: List<Alarm>, val category: Category? = null)

internal data class HomePresentation(
    // A lazy list can be measured again before its parent recomposes. Keep the grouping
    // and its display settings together so item keys always describe these sections.
    val options: HomeOptions,
    val showRepeats: Boolean,
    val schedule: HomeSchedule,
    val upcoming: List<AlarmSection>,
    val paused: List<Alarm>,
    val excluded: List<Alarm>,
    val recent: List<Alarm>,
    val hiddenDates: Int,
    val featured: Boolean,
    val nextOutside: Boolean,
) {
    val upcomingCount = upcoming.sumOf { it.rows.size }
    val noMatches
        get() =
            (nextOutside || schedule.next == null) &&
                upcomingCount == 0 &&
                paused.isEmpty() &&
                excluded.isEmpty() &&
                recent.isEmpty()
}

/** Sorting never changes the real next alarm, pending alerts or the Android schedule. */
internal fun presentHome(
    view: ViewData,
    options: HomeOptions,
    showRepeats: Boolean,
    now: Long,
    locale: Locale = Locale.getDefault(),
    zone: ZoneId = ZoneId.systemDefault(),
): HomePresentation {
    val prefs = options.forCatalog(view.categories)
    val categories = view.categories.associateBy { it.id }
    fun categoryOf(row: Alarm): Category? =
        categories[if (row.manual) row.categoryId else view.links[row.source]]

    val search = TitleWords.fold(prefs.query.trim())
    val today = now.localDay(zone)
    fun accepts(row: Alarm): Boolean =
        prefs.origin.accepts(row) &&
            (!prefs.completedToday || row.completedOn(today, zone)) &&
            row.matchesTitle(search) &&
            (prefs.category == null || categoryOf(row)?.id.orEmpty() == prefs.category)

    val schedule = homeSchedule(view.alarms)
    val next = schedule.next
    val outside = next != null && !accepts(next)
    // Category headings keep the next alarm in its own section, with a strip above the list.
    val featured =
        next == null || (prefs.layout == AlarmLayout.CARDS && !prefs.grouped && !outside)
    val matching = schedule.later.filter(::accepts)
    val collapsed = schedule.summary.filter(::accepts)
    val later = if (showRepeats) matching else collapsed
    val visible = if (next != null && !outside && !featured) listOf(next) + later else later

    val alpha = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
    val chronological = compareBy(Alarm::fire, Alarm::id)
    val order =
        if (prefs.byName) compareBy<Alarm, String>(alpha) { it.title }.then(chronological)
        else chronological

    val sorted = visible.sortedWith(order)
    val sections =
        when {
            prefs.grouped ->
                sorted
                    .groupBy(::categoryOf)
                    .entries
                    .sortedWith { left, right ->
                        val a = left.key
                        val b = right.key
                        when {
                            a == b -> 0
                            a == null -> 1
                            b == null -> -1
                            else -> alpha.compare(a.name, b.name)
                        }
                    }
                    .map { AlarmSection(it.value, category = it.key) }
            else -> if (sorted.isEmpty()) emptyList() else listOf(AlarmSection(sorted))
        }
    return HomePresentation(
        options = prefs,
        showRepeats = showRepeats,
        schedule = schedule,
        upcoming = sections,
        paused = view.alarms.filter { it.state == State.PAUSED && accepts(it) }.sortedWith(order),
        excluded =
            view.alarms
                .filter {
                    it.state == State.SKIP && it.custom && it.start > now && accepts(it)
                }
                .sortedWith(order),
        recent = view.alarms.filter(::accepts).recentAlarms(),
        hiddenDates = matching.size - collapsed.size,
        featured = featured,
        nextOutside = outside,
    )
}

/** The saved Alarms view after an update. [eventsMoved] asks Home to say where By event went. */
internal data class SavedHomeView(
    val layout: AlarmLayout,
    val byName: Boolean,
    val grouped: Boolean,
    val eventsMoved: Boolean = false,
)

/**
 * Until 0.5.9 one layout key held CARDS, COMPACT, CATEGORY or EVENT. Both grouped layouts drew
 * compact rows, so they keep that row style. "By event" sorted by event time when Name was off;
 * that becomes the ring time, and a Name sort is kept. Returns null when nothing needs to change,
 * so running it again is harmless.
 */
internal fun migrateHomeView(layout: String?, byName: Boolean, grouped: Boolean): SavedHomeView? =
    when (layout) {
        "CATEGORY" -> SavedHomeView(AlarmLayout.COMPACT, byName, grouped = true)
        "EVENT" -> SavedHomeView(AlarmLayout.COMPACT, byName, grouped = false, eventsMoved = true)
        else -> null
    }
