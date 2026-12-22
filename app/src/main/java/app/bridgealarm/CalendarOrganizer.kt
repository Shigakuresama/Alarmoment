package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.DialogProperties
import java.util.UUID

@Composable
internal fun CategorySheet(
    a: MainActivity,
    v: ViewData,
    original: Category?,
    onCreated: ((Category) -> Unit)? = null,
    close: () -> Unit,
) {
    val id = rememberSaveable { original?.id ?: UUID.randomUUID().toString() }
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var tone by rememberSaveable { mutableIntStateOf(original?.tone ?: 0) }
    var glyph by rememberSaveable {
        mutableStateOf(original?.glyph ?: if (onCreated == null) "calendar" else "clock")
    }
    var invalidEmoji by rememberSaveable { mutableStateOf(false) }
    var sources by rememberSaveable {
        mutableStateOf<List<String>>(v.links.filterValues { it == id }.keys.toList())
    }
    var remove by rememberSaveable { mutableStateOf(false) }
    val entry = Category(id, name.trim(), tone, glyph)
    val unique = !v.categories.any { it.id != id && it.name.equals(name.trim(), true) }
    val engine = a.engine()
    if (remove) {
        AlertDialog(
            onDismissRequest = { remove = false },
            title = { Text(tr("Remove category?", "¿Quitar categoría?")) },
            text = {
                Text(
                    tr(
                        "Its alarms and calendars will keep their times and use the default background. Saved photos and GIFs stay in your library.",
                        "Sus alarmas y calendarios conservarán sus horas y usarán el fondo general. Las fotos y los GIF se conservarán en tu biblioteca.",
                    ),
                )
            },
            confirmButton = {
                TextButton({
                    engine.removeCategory(id)
                    close()
                }) {
                    Text(tr("Remove", "Quitar"))
                }
            },
            dismissButton = { TextButton({ remove = false }) { Text(tr("Cancel", "Cancelar")) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 446.dp).fillMaxWidth(),
        title = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CategoryBadge(entry)
                BoxWithConstraints(Modifier.weight(1f)) {
                    val compact = maxWidth / LocalDensity.current.fontScale < 133.dp
                    Text(
                        name.trim().ifBlank { tr("New category", "Nueva categoría") },
                        style = if (compact) type.titleMedium else type.titleLarge,
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    name,
                    { if (it.length <= 28) name = it },
                    Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = !unique,
                    label = { Text(tr("Category name", "Nombre de categoría")) },
                )
                if (!unique)
                    Text(tr("Choose a different name", "Elige otro nombre"), color = colors.error)
                CategoryStylePicker(entry, { tone = it }, { glyph = it }) { invalidEmoji = it }
                if (onCreated == null) {
                    HorizontalDivider()
                    Text(tr("Calendars", "Calendarios"), style = type.titleMedium)
                    Hint(
                        tr(
                            "Choose calendars for this category. Times and alarm rules stay the same.",
                            "Elige calendarios para esta categoría. Se mantienen horas y reglas.",
                        ),
                    )
                    if (v.choices.isEmpty())
                        Hint(
                            tr(
                                "You can assign calendars later.",
                                "Puedes asignar calendarios más tarde.",
                            ),
                        )
                    v.choices.forEach { choice ->
                        val old = v.category(choice.id)
                        val label = v.labelFor(choice)
                        ToggleLine(
                            label.title + if (old != null && old.id != id) " · " + old.name else "",
                            choice.id in sources,
                            detail = label.account,
                            leading = { CalendarMark(choice, old) },
                        ) { on ->
                            sources = if (on) sources + choice.id else sources - choice.id
                        }
                    }
                }
                if (original != null)
                    TextButton({ remove = true }) {
                        Text(tr("Remove category", "Quitar categoría"), color = colors.error)
                    }
            }
        },
        confirmButton = {
            TextButton(
                {
                    engine.saveCategory(entry, sources.toSet())
                    onCreated?.invoke(entry)
                    close()
                },
                enabled = !invalidEmoji && unique && validText(entry.name, 28),
            ) {
                Text(tr("Save category", "Guardar categoría"))
            }
        },
        dismissButton = { TextButton(close) { Text(tr("Cancel", "Cancelar")) } },
    )
}

@Composable
fun ToggleLine(
    label: String,
    on: Boolean,
    enabled: Boolean = true,
    detail: String? = null,
    leading: (@Composable () -> Unit)? = null,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(
                Modifier.toggleable(
                    on,
                    enabled = enabled,
                    role = Role.Checkbox,
                    onValueChange = change,
                ),
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(on, null, enabled = enabled)
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(label, color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
            if (detail != null)
                Text(detail, style = type.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun CalendarHeading(
    a: MainActivity,
    mode: CalendarView,
    select: (CalendarView) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PageHeading(a, Destination.CALENDARS)
        ViewTabs(CalendarView.entries.map { it.label() }, mode.ordinal) {
            select(CalendarView.entries[it])
        }
    }
}

@Composable
fun AddCategory(a: MainActivity, v: ViewData) {
    var adding by rememberSaveable { mutableStateOf(false) }
    if (adding) CategorySheet(a, v, null) { adding = false }
    TextButton({ adding = true }) {
        Icon(Icons.Outlined.Palette, tr("Add category", "Añadir categoría"))
        Spacer(Modifier.width(8.dp))
        Text(tr("Create a category", "Crear una categoría"))
    }
}

fun LazyListScope.calendarAgenda(a: MainActivity, v: ViewData, browse: (String) -> Unit) {
    val alarms = v.alarms.comingUp().filter { !it.manual && !it.shared }
    if (alarms.isEmpty())
        item {
            Panel {
                Info(
                    Icons.Outlined.EventAvailable,
                    tr("No upcoming calendar alarms", "No hay alarmas de calendario"),
                    tr(
                        "Connect a calendar or check its rule under Categories.",
                        "Conecta un calendario o revisa su regla en Categorías.",
                    ),
                )
            }
        }
    val names = v.calendarLabels
    val zone = java.time.ZoneId.systemDefault()
    for ((date, events) in
        alarms.groupBy { java.time.Instant.ofEpochMilli(it.fire).atZone(zone).toLocalDate() }) {
        item(key = "date-$date") { Section(day(events.first().fire)) }
        items(events, key = { "agenda-" + it.id }) { alarm ->
            val category = v.category(alarm.source)
            val source =
                listOfNotNull(category?.name, names[alarm.source]?.full).joinToString(" · ")
            Panel(
                Modifier.animateItem().clickable(enabled = names.containsKey(alarm.source)) {
                    browse(alarm.source)
                },
            ) {
                Info(
                    Icons.Outlined.Event,
                    a.time(alarm.fire) + " · " + alarm.title,
                    source + " · " + alarm.statusText(a.engine().options.hourlyWindow()),
                    category = category,
                )
                if (alarm.leadSeconds > 0) Hint(alarm.leadSummary(a))
            }
        }
    }
}

fun LazyListScope.groupedCalendars(a: MainActivity, v: ViewData, browse: (String) -> Unit) {
    val grouped = v.choices.groupBy { v.category(it.id)?.id }
    for (category in v.categories + listOf<Category?>(null)) {
        val entries = grouped[category?.id].orEmpty()
        if (category != null) {
            item(key = "category-" + category.id) {
                var editing by rememberSaveable { mutableStateOf(false) }
                if (editing) CategorySheet(a, v, category) { editing = false }
                val active = v.alarms.comingUp().filter { v.links[it.source] == category.id }
                val summary =
                    if (active.isEmpty()) tr("No upcoming alarms", "Sin alarmas próximas")
                    else
                        day(active.first().fire) +
                            " · " +
                            a.time(active.first().fire) +
                            " · " +
                            active.size +
                            " " +
                            tr("upcoming", if (active.size == 1) "próxima" else "próximas")
                Row(
                    Modifier.fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { editing = true }
                        .padding(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CategoryBadge(category)
                    Column(Modifier.weight(1f)) {
                        Text(category.name, style = type.titleMedium, fontWeight = FontWeight.Bold)
                        Hint(summary)
                    }
                    Icon(
                        Icons.Outlined.Edit,
                        tr("Edit category", "Editar categoría"),
                        tint = colors.primary,
                    )
                }
            }
        } else if (entries.isNotEmpty() && v.categories.isNotEmpty())
            item { Section(tr("Uncategorized", "Sin categoría")) }
        items(entries, key = { it.id }) { calendar -> CalendarSettings(a, v, calendar, browse) }
    }
}

// The black and white WCAG contrast ratios intersect at sqrt(.0525) - .05.
internal fun useBlackInk(argb: Int) = Color(argb).luminance() >= .179129f

@Composable
internal fun CalendarMark(choice: CalendarChoice, category: Category?, connected: Boolean = false) {
    val icon = if (connected) Icons.Outlined.CheckCircle else Icons.Outlined.CalendarMonth
    val color = choice.calendarColor?.let { Color(it).copy(alpha = 1f) }
    if (category != null) {
        Box {
            CategoryBadge(category)
            if (color != null)
                Spacer(Modifier.align(Alignment.BottomEnd).size(17.dp)
                    .border(1.dp, colors.outline, CircleShape)
                    .padding(1.dp).border(2.dp, colors.surface, CircleShape)
                    .background(color, CircleShape))
        }
    } else if (color == null) Badge(icon)
    else Box(
        Modifier.size(46.dp).background(color, CircleShape).border(1.dp, colors.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (useBlackInk(choice.calendarColor)) Color.Black else Color.White)
    }
}

@Composable
internal fun CalendarHeader(
    choice: CalendarChoice,
    connected: Boolean,
    title: String,
    description: String,
    category: Category?,
    end: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CalendarMark(choice, category, connected)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Hint(description)
        }
        end()
    }
}
