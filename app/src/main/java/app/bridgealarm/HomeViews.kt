package app.bridgealarm

import android.content.SharedPreferences
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

private const val LAYOUT = "home.layout"
private const val SORT_NAME = "home.sortName"
private val stateSaver =
    mapSaver(
        save = { state: HomeOptions ->
            mapOf(
                LAYOUT to state.layout.name,
                SORT_NAME to state.byName,
                "origin" to state.origin.name,
                "category" to state.category,
            )
        },
        restore = { saved ->
            HomeOptions(
                AlarmLayout.entries.firstOrNull { it.name == saved[LAYOUT] } ?: AlarmLayout.CARDS,
                saved[SORT_NAME] == true,
                AlarmOrigin.entries.firstOrNull { it.name == saved["origin"] } ?: AlarmOrigin.ALL,
                saved["category"] as? String,
            )
        },
    )

/** Keep the view between launches. Filters survive rotation but a fresh launch shows all alarms. */
@Composable
internal fun rememberHomeOptions(
    prefs: SharedPreferences,
    view: ViewData,
): MutableState<HomeOptions> {
    val options =
        rememberSaveable(stateSaver = stateSaver) {
            val saved = prefs.getString(LAYOUT, null)
            mutableStateOf(
                HomeOptions(
                    AlarmLayout.entries.firstOrNull { it.name == saved } ?: AlarmLayout.CARDS,
                    prefs.getBoolean(SORT_NAME, false),
                ),
            )
        }
    LaunchedEffect(options.value.layout, options.value.byName) {
        prefs.edit {
            putString(LAYOUT, options.value.layout.name)
            putBoolean(SORT_NAME, options.value.byName)
        }
    }
    LaunchedEffect(view.ready, view.categories) {
        if (view.ready) options.value = options.value.forCatalog(view.categories)
    }
    return options
}

private val AlarmLayout.icon
    get() =
        when (this) {
            AlarmLayout.CARDS -> Icons.Outlined.ViewAgenda
            AlarmLayout.COMPACT -> Icons.AutoMirrored.Outlined.ViewList
            AlarmLayout.CATEGORY -> Icons.Outlined.Category
            AlarmLayout.EVENT -> Icons.Outlined.Event
        }

@Composable
internal fun HomeControls(
    a: MainActivity,
    view: ViewData,
    options: HomeOptions,
    apply: (HomeOptions) -> Unit,
) {
    var filters by rememberSaveable { mutableStateOf(false) }
    var views by rememberSaveable { mutableStateOf(false) }
    var categories by rememberSaveable { mutableStateOf(false) }
    val category = view.categories.firstOrNull { it.id == options.category }
    val categoryLabel = category?.name ?: tr("No category", "Sin categoría")
    val filterLabel =
        when {
            options.category == null -> options.origin.label()
            options.origin == AlarmOrigin.ALL -> categoryLabel
            else -> options.origin.label() + " · " + categoryLabel
        }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = { filters = true },
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            shape = RoundedCornerShape(16.dp),
            color = if (options.filtered) colors.primaryContainer else colors.surface,
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    Icons.Outlined.FilterList,
                    tr("Filter alarms", "Filtrar alarmas"),
                    Modifier.size(20.dp),
                )
                Text(
                    filterLabel,
                    Modifier.weight(1f),
                    style = type.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!options.filtered) Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
            }
        }
        if (options.filtered)
            IconButton({ apply(options.clearFilter()) }) {
                Icon(Icons.Outlined.Close, tr("Clear filters", "Quitar filtros"))
            }
        Surface(
            onClick = { views = true },
            modifier = Modifier.weight(.9f).heightIn(min = 48.dp),
            shape = RoundedCornerShape(16.dp),
            color = colors.secondaryContainer,
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    options.layout.icon,
                    tr("View and sort", "Vista y orden"),
                    Modifier.size(20.dp),
                )
                Text(
                    options.layout.label(),
                    Modifier.weight(1f),
                    style = type.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
            }
        }
    }
    if (filters)
        FilterDialog(
            view,
            options,
            manage = {
                filters = false
                categories = true
            },
            apply = apply,
            close = { filters = false },
        )
    if (views) ViewDialog(options, apply) { views = false }
    if (categories) CategoryManager(a, view) { categories = false }
}

@Composable
private fun FilterDialog(
    view: ViewData,
    current: HomeOptions,
    manage: () -> Unit,
    apply: (HomeOptions) -> Unit,
    close: () -> Unit,
) {
    var origin by rememberSaveable { mutableStateOf(current.origin) }
    var category by rememberSaveable { mutableStateOf(current.category) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Filter alarms", "Filtrar alarmas")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(tr("Source", "Origen"), style = type.titleSmall)
                Choices(AlarmOrigin.entries, origin, { it.label() }) { origin = it }
                HorizontalDivider()
                Text(tr("Category", "Categoría"), style = type.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OptionChip(category == null, tr("All categories", "Todas las categorías")) {
                        category = null
                    }
                    for (entry in view.categories) OptionChip(category == entry.id, entry.name) {
                        category = entry.id
                    }
                    OptionChip(category == "", tr("No category", "Sin categoría")) { category = "" }
                }
                TextButton(manage) {
                    Icon(Icons.AutoMirrored.Outlined.Label, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Manage categories", "Gestionar categorías"))
                }
                Hint(
                    tr("Filters only change what you see.", "Los filtros solo cambian lo que ves."),
                )
            }
        },
        confirmButton = {
            Button({
                apply(
                    current.copy(origin = origin, category = category).forCatalog(view.categories),
                )
                close()
            }) {
                Text(tr("Apply filters", "Aplicar filtros"))
            }
        },
        dismissButton = {
            TextButton({
                apply(current.clearFilter())
                close()
            }) {
                Text(tr("Show all", "Ver todas"))
            }
        },
    )
}

@Composable
private fun ViewDialog(current: HomeOptions, apply: (HomeOptions) -> Unit, close: () -> Unit) {
    var layout by rememberSaveable { mutableStateOf(current.layout) }
    var byName by rememberSaveable { mutableStateOf(current.byName) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("View and sort", "Vista y orden")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (mode in AlarmLayout.entries) {
                    val selected = layout == mode
                    Surface(
                        { layout = mode },
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics {
                            this.selected = selected
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) colors.secondaryContainer else Color.Transparent,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(mode.icon, null)
                            Text(mode.label(), Modifier.weight(1f))
                            if (selected) Icon(Icons.Outlined.Check, null)
                        }
                    }
                }
                AnimatedVisibility(layout == AlarmLayout.EVENT) {
                    Hint(
                        tr(
                            "Grouped by event date. Each row still shows the alarm time.",
                            "Se agrupan por fecha del evento. Cada fila indica cuándo suena la alarma.",
                        ),
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(
                    tr("Sort within each section", "Orden de cada sección"),
                    style = type.titleSmall,
                )
                Choices(
                    listOf(false, true),
                    byName,
                    {
                        if (it) tr("Name", "Nombre")
                        else if (layout == AlarmLayout.EVENT) tr("Event time", "Hora del evento")
                        else tr("Ring time", "Hora de la alarma")
                    },
                ) {
                    byName = it
                }
            }
        },
        confirmButton = {
            Button({
                apply(current.copy(layout = layout, byName = byName))
                close()
            }) {
                Text(tr("Apply view", "Aplicar vista"))
            }
        },
        dismissButton = { TextButton(close) { Text(tr("Cancel", "Cancelar")) } },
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
                        Icon(Icons.Outlined.Edit, null)
                    }
                }
                OutlinedButton({ editing = "" }) { Text(tr("New category", "Nueva categoría")) }
            }
        },
        confirmButton = { TextButton(close) { Text(tr("Done", "Listo")) } },
    )
}
