package app.bridgealarm

import android.content.SharedPreferences
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

private const val LAYOUT = "home.layout"
private const val SORT_NAME = "home.sortName"
private const val GROUPED = "home.groupByCategory"
internal const val EVENTS_MOVED = "home.eventsMovedNotice"
private val stateSaver =
    mapSaver(
        save = { state: HomeOptions ->
            mapOf(
                LAYOUT to state.layout.name,
                SORT_NAME to state.byName,
                GROUPED to state.grouped,
                "origin" to state.origin.name,
                "category" to state.category,
                "query" to state.query,
                "completedToday" to state.completedToday,
            )
        },
        restore = { saved ->
            val byName = saved[SORT_NAME] == true
            val grouped = saved[GROUPED] == true
            val layout = saved[LAYOUT] as? String
            val moved = migrateHomeView(layout, byName, grouped)
            HomeOptions(
                moved?.layout
                    ?: AlarmLayout.entries.firstOrNull { it.name == layout }
                    ?: AlarmLayout.CARDS,
                moved?.byName ?: byName,
                AlarmOrigin.entries.firstOrNull { it.name == saved["origin"] } ?: AlarmOrigin.ALL,
                saved["category"] as? String,
                (saved["query"] as? String).orEmpty(),
                saved["completedToday"] == true,
                moved?.grouped ?: grouped,
            )
        },
    )

/**
 * Rewrites a view saved by an older version in place. Every other view and filter preference is
 * left alone. Safe to call on every launch, including after a restore of old preferences.
 * Returns true when it rewrote something.
 */
internal fun migrateHomeView(prefs: SharedPreferences): Boolean {
    val moved =
        migrateHomeView(
            prefs.getString(LAYOUT, null),
            prefs.getBoolean(SORT_NAME, false),
            prefs.getBoolean(GROUPED, false),
        ) ?: return false
    prefs.edit {
        putString(LAYOUT, moved.layout.name)
        putBoolean(SORT_NAME, moved.byName)
        putBoolean(GROUPED, moved.grouped)
        if (moved.eventsMoved) putBoolean(EVENTS_MOVED, true)
    }
    return true
}

internal fun readHomeView(prefs: SharedPreferences): HomeOptions {
    migrateHomeView(prefs)
    val saved = prefs.getString(LAYOUT, null)
    return HomeOptions(
        AlarmLayout.entries.firstOrNull { it.name == saved } ?: AlarmLayout.CARDS,
        prefs.getBoolean(SORT_NAME, false),
        grouped = prefs.getBoolean(GROUPED, false),
    )
}

/** Keep the view between launches. Filters survive rotation but a fresh launch shows all alarms. */
@Composable
internal fun rememberHomeOptions(
    prefs: SharedPreferences,
    view: ViewData,
): MutableState<HomeOptions> {
    // Migrate the stored view before anything reads or rewrites it, even when the options come
    // back from saved instance state, so an old By event view always leaves its notice behind.
    remember(prefs) { migrateHomeView(prefs) }
    val options = rememberSaveable(stateSaver = stateSaver) { mutableStateOf(readHomeView(prefs)) }
    LaunchedEffect(options.value.layout, options.value.byName, options.value.grouped) {
        prefs.edit {
            putString(LAYOUT, options.value.layout.name)
            putBoolean(SORT_NAME, options.value.byName)
            putBoolean(GROUPED, options.value.grouped)
        }
    }
    LaunchedEffect(view.ready, view.categories) {
        if (view.ready) options.value = options.value.forCatalog(view.categories)
    }
    return options
}

/** Shown once to someone who used By event before it moved to Calendars. */
@Composable
internal fun rememberEventsMovedNotice(prefs: SharedPreferences): MutableState<Boolean> =
    remember(prefs) { mutableStateOf(eventsMovedNotice(prefs)) }

/** Whether to show the one-time By event notice. Migrates first, so call order never matters. */
internal fun eventsMovedNotice(prefs: SharedPreferences): Boolean {
    migrateHomeView(prefs)
    return prefs.getBoolean(EVENTS_MOVED, false)
}

@Composable
internal fun EventsMovedBanner(open: () -> Unit, dismiss: () -> Unit) {
    Surface(color = colors.secondaryContainer, shape = RoundedCornerShape(20.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Illustration(Artwork.EVENT, Modifier.size(34.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    tr(
                        "Event alarms are now grouped in Calendars.",
                        "Las alarmas por evento ahora se agrupan en Calendarios.",
                    ),
                    style = type.bodyMedium,
                    color = colors.onSecondaryContainer,
                )
                PlainButton(open, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(tr("Open Calendars", "Abrir Calendarios"))
                }
            }
            IconButton(dismiss) {
                Icon(Icons.Outlined.Close, tr("Dismiss", "Descartar"))
            }
        }
    }
}

private val AlarmLayout.art
    get() =
        when (this) {
            AlarmLayout.CARDS -> Artwork.COPY
            AlarmLayout.COMPACT -> Artwork.NOTEBOOK
        }

private val HomeOptions.viewLabel
    get() =
        if (grouped) layout.label() + " · " + tr("By category", "Por categoría") else layout.label()

@Composable
internal fun HomeControls(
    a: MainActivity,
    view: ViewData,
    options: HomeOptions,
    apply: (HomeOptions) -> Unit,
    events: () -> Unit,
) {
    var filters by rememberSaveable { mutableStateOf(false) }
    var views by rememberSaveable { mutableStateOf(false) }
    var categories by rememberSaveable { mutableStateOf(false) }
    val category = view.categories.firstOrNull { it.id == options.category }
    val categoryLabel = category?.name ?: tr("No category", "Sin categoría")
    val filterLabel = buildList {
        if (options.query.isNotBlank()) add(options.query)
        if (options.completedToday) add(tr("Completed today", "Completadas hoy"))
        if (options.origin != AlarmOrigin.ALL) add(options.origin.label())
        if (options.category != null) add(categoryLabel)
    }
        .joinToString(" · ")
        .ifEmpty { AlarmOrigin.ALL.label() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stack =
            maxWidth / LocalDensity.current.fontScale < if (options.filtered) 520.dp else 284.dp
        FlowRow(
            Modifier.fillMaxWidth(),
            maxItemsInEachRow = if (stack) 1 else 2,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                ListAction(
                    Modifier.weight(1f),
                    Artwork.SEARCH,
                    tr("Filter alarms", "Filtrar alarmas"),
                    filterLabel,
                    if (options.filtered) colors.primary else colors.surface,
                ) {
                    filters = true
                }
                if (options.filtered)
                    IconButton({ apply(options.clearFilter()) }) {
                        Icon(Icons.Outlined.Close, tr("Clear filters", "Quitar filtros"))
                    }
            }
            ListAction(
                Modifier.weight(1f),
                if (options.grouped) Artwork.TAG else options.layout.art,
                tr("View and sort", "Vista y orden"),
                options.viewLabel,
                colors.secondaryContainer,
            ) {
                views = true
            }
        }
    }
    if (filters)
        AlarmFilterDialog(
            view,
            options,
            manage = {
                filters = false
                categories = true
            },
            apply = apply,
            close = { filters = false },
        )
    if (views)
        ViewDialog(
            options,
            apply,
            events =
                if (view.sources.isEmpty()) null
                else {
                    {
                        views = false
                        events()
                    }
                },
        ) {
            views = false
        }
    if (categories) CategoryManager(a, view) { categories = false }
}

@Composable
private fun ListAction(
    modifier: Modifier,
    art: Artwork,
    label: String,
    choice: String,
    background: Color,
    action: () -> Unit,
) {
    Surface(
        onClick = action,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(16.dp),
        color = background,
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Illustration(art, Modifier.size(28.dp).semantics { contentDescription = label })
            Text(
                choice,
                Modifier.weight(1f),
                style = type.labelLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ViewDialog(
    current: HomeOptions,
    apply: (HomeOptions) -> Unit,
    events: (() -> Unit)?,
    close: () -> Unit,
) {
    var layout by rememberSaveable { mutableStateOf(current.layout) }
    var grouped by rememberSaveable { mutableStateOf(current.grouped) }
    var byName by rememberSaveable { mutableStateOf(current.byName) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("View and sort", "Vista y orden")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(tr("Layout", "Diseño"), style = type.titleSmall)
                Choices(AlarmLayout.entries, layout, AlarmLayout::label, art = { it.art }) {
                    layout = it
                }
                SwitchCell(tr("Group by category", "Agrupar por categoría"), grouped, Artwork.TAG) {
                    grouped = it
                }
                AnimatedVisibility(grouped) {
                    Hint(
                        tr(
                            "Tap a category to collapse or expand it. Hold it to move it up or down. Your alarms still ring.",
                            "Toca una categoría para plegarla o desplegarla. Mantenla pulsada para moverla. Las alarmas seguirán sonando.",
                        ),
                    )
                }
                HorizontalDivider()
                Text(tr("Sort by", "Ordenar por"), style = type.titleSmall)
                Choices(
                    listOf(false, true),
                    byName,
                    {
                        if (it) tr("Name (A–Z)", "Nombre (A–Z)")
                        else tr("Next ring time", "Próximo aviso")
                    },
                    art = { if (it) Artwork.NAME_TAG else Artwork.CLOCK },
                ) {
                    byName = it
                }
                if (events != null) {
                    HorizontalDivider()
                    // The whole row opens Calendars, so the text keeps the full width at any size.
                    Surface(
                        onClick = events,
                        color = colors.surfaceVariant,
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Illustration(Artwork.CALENDAR, Modifier.size(32.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tr("Event alarms", "Alarmas por evento"))
                                Text(
                                    tr(
                                        "Grouped by event in Calendars",
                                        "Agrupadas por evento en Calendarios",
                                    ),
                                    style = type.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Icon(
                                Icons.Outlined.ChevronRight,
                                null,
                                tint = colors.primary,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            MainButton({
                apply(current.copy(layout = layout, byName = byName, grouped = grouped))
                close()
            }) {
                Text(tr("Apply view", "Aplicar vista"))
            }
        },
        dismissButton = { PlainButton(close) { Text(tr("Cancel", "Cancelar")) } },
    )
}

@Composable
private fun CategoryManager(a: MainActivity, view: ViewData, close: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val id = editing
    if (id != null) {
        val original = view.categories.find { it.id == id }
        if (id.isEmpty() || original != null) {
            CategorySheet(a, view, original) { editing = null }
            return
        }
        LaunchedEffect(id) { editing = null }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Categories", "Categorías")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (category in view.categories) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable {
                            editing = category.id
                        },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CategoryBadge(category)
                        Text(category.name, Modifier.weight(1f))
                        Illustration(Artwork.PENCIL, Modifier.size(28.dp))
                    }
                }
                SoftButton({ editing = "" }) { Text(tr("New category", "Nueva categoría")) }
            }
        },
        confirmButton = { PlainButton(close) { Text(tr("Done", "Listo")) } },
    )
}
