package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.util.UUID

private data class CalendarTone(val name: String, val ink: Color, val surface: Color)

private fun tones() =
    listOf(
        CalendarTone(tr("Mint", "Menta"), Color(0xff07584b), Color(0xffc9f1e0)),
        CalendarTone(tr("Sky", "Cielo"), Color(0xff1d4b82), Color(0xffdceaff)),
        CalendarTone(tr("Coral", "Coral"), Color(0xff84342f), Color(0xffffded4)),
        CalendarTone(tr("Lilac", "Lila"), Color(0xff5c348c), Color(0xffecdeff)),
        CalendarTone(tr("Amber", "Ámbar"), Color(0xff724207), Color(0xffffe6b9)),
        CalendarTone(tr("Rose", "Rosa"), Color(0xff812859), Color(0xffffd7ea)),
    )

private data class Glyph(val id: String, val name: String, val image: ImageVector)

private fun glyphs() =
    listOf(
        Glyph("work", tr("Work", "Trabajo"), Icons.Outlined.WorkOutline),
        Glyph("sun", tr("Routine", "Rutina"), Icons.Outlined.WbSunny),
        Glyph("home", tr("Home", "Casa"), Icons.Outlined.Home),
        Glyph("heart", tr("Health", "Salud"), Icons.Outlined.FavoriteBorder),
        Glyph("plane", tr("Travel", "Viajes"), Icons.Outlined.Flight),
        Glyph("book", tr("Study", "Estudio"), Icons.AutoMirrored.Outlined.MenuBook),
        Glyph("leaf", tr("Leaf", "Hoja"), Icons.Outlined.Eco),
        Glyph("music", tr("Music", "Música"), Icons.Outlined.MusicNote),
        Glyph("friends", tr("Family", "Familia"), Icons.Outlined.Group),
        Glyph("sport", tr("Activity", "Ejercicio"), Icons.AutoMirrored.Outlined.DirectionsRun),
        Glyph("clock", tr("Alarm", "Alarma"), Icons.Outlined.Alarm),
        Glyph("calendar", tr("Calendar", "Calendario"), Icons.Outlined.CalendarToday),
    )

@Composable
fun CategoryBadge(entry: Category) {
    val tone = tones().getOrElse(entry.tone) { tones().first() }
    val glyph = glyphs().firstOrNull { it.id == entry.glyph } ?: glyphs().last()
    val night = isSystemInDarkTheme()
    val ink = if (night) tone.surface else tone.ink
    val background = if (night) tone.ink else tone.surface
    Surface(
        color = background,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.size(46.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Crossfade(entry.glyph, animationSpec = tween(150), label = "Calendar icon") { id ->
                Icon(glyphs().firstOrNull { it.id == id }?.image ?: glyph.image, null, tint = ink)
            }
        }
    }
}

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
                        "Its alarms and calendars will keep their times and use the default background. This category’s private background copy will be deleted.",
                        "Sus alarmas y calendarios conservarán sus horas y usarán el fondo general. Se borrará la copia privada del fondo de esta categoría.",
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
        title = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CategoryBadge(entry)
                Text(
                    name.trim().ifBlank { tr("New category", "Nueva categoría") },
                    style = type.titleLarge,
                )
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
                val palette = tones()
                Text(tr("Color", "Color") + " · " + palette[tone].name, style = type.labelLarge)
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        maxItemsInEachRow = if (maxWidth >= 288.dp) 6 else 3,
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        palette.forEachIndexed { i, color ->
                            FilledIconToggleButton(
                                tone == i,
                                { tone = i },
                                Modifier.size(48.dp).semantics { contentDescription = color.name },
                                colors =
                                    IconButtonDefaults.filledIconToggleButtonColors(
                                        containerColor = color.surface,
                                        contentColor = color.ink,
                                        checkedContainerColor = color.ink,
                                        checkedContentColor = color.surface,
                                    ),
                            ) {
                                Icon(
                                    if (tone == i) Icons.Outlined.Check else Icons.Outlined.Circle,
                                    null,
                                    Modifier.size(if (tone == i) 24.dp else 14.dp),
                                )
                            }
                        }
                    }
                }
                Text(
                    tr("Icon", "Icono") + " · " + glyphs().first { it.id == glyph }.name,
                    style = type.labelLarge,
                )
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        maxItemsInEachRow =
                            if (maxWidth >= 288.dp) 6 else if (maxWidth >= 192.dp) 4 else 3,
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        glyphs().forEach { shape ->
                            FilledTonalIconToggleButton(
                                glyph == shape.id,
                                { glyph = shape.id },
                                Modifier.size(48.dp),
                            ) {
                                Icon(shape.image, shape.name)
                            }
                        }
                    }
                }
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
                enabled = unique && validText(entry.name, 28),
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
        Column(Modifier.weight(1f)) {
            Text(label, color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
            if (detail != null)
                Text(detail, style = type.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
fun CalendarHeading(agenda: Boolean, select: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Heading(tr("Calendars", "Calendarios"))
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(colors.surfaceVariant)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(tr("Categories", "Categorías"), tr("Agenda", "Agenda")).forEachIndexed { i, title
                ->
                val selected = (i == 1) == agenda
                val bg by
                    animateColorAsState(
                        if (selected) colors.surface else Color.Transparent,
                        tween(160),
                        label = "View",
                    )
                Surface(
                    onClick = { select(i == 1) },
                    modifier = Modifier.weight(1f).semantics { this.selected = selected },
                    color = Color.Transparent,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Box(
                        Modifier.drawBehind { drawRect(bg) }.heightIn(min = 48.dp).padding(6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            title,
                            color = if (selected) colors.primary else colors.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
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
                    source + " · " + alarm.statusText(),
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
