package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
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
        mutableStateOf(original?.glyph ?: if (onCreated == null) "stars" else "clock")
    }
    var invalidEmoji by rememberSaveable { mutableStateOf(false) }
    var sources by rememberSaveable {
        mutableStateOf<List<String>>(v.links.filterValues { it == id }.keys.toList())
    }
    // A finished alarm is not on offer, and keeps the category it had.
    val personal =
        v.alarms
            .filter { it.manual && (it.active || it.state == State.PAUSED) }
            .sortedWith(compareBy({ it.state == State.PAUSED }, Alarm::fire, Alarm::id))
    var alarms by rememberSaveable {
        mutableStateOf<List<String>>(v.alarms.filter { it.manual && it.categoryId == id }.map { it.id })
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
                PlainButton({
                    engine.removeCategory(id)
                    close()
                }) {
                    Text(tr("Remove", "Quitar"))
                }
            },
            dismissButton = { PlainButton({ remove = false }) { Text(tr("Cancel", "Cancelar")) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = close,
        // Save stays above the keyboard while the name is typed.
        properties =
            DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        modifier =
            Modifier.safeDrawingPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .widthIn(max = 446.dp)
                .fillMaxWidth(),
        title = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CategoryBadge(entry)
                BoxWithConstraints(Modifier.weight(1f)) {
                    val compact = maxWidth / LocalDensity.current.fontScale < 133.dp
                    WholeWords(
                        name.trim().ifBlank { tr("New category", "Nueva categoría") },
                        style = if (compact) type.titleMedium else type.titleLarge,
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
                if (onCreated == null) {
                    if (personal.isEmpty())
                        Hint(
                            tr(
                                "A category works with or without a calendar. Choose it when you create an alarm.",
                                "Una categoría funciona con o sin calendario. Elígela al crear una alarma.",
                            ),
                        )
                    else
                        MemberFold(
                            tr("Your alarms", "Tus alarmas"),
                            Artwork.CLOCK,
                            personal.filter { it.id in alarms }.map { it.title },
                            tr("None chosen", "Ninguna elegida"),
                            tr(
                                "Optional. Times and alarm rules stay the same.",
                                "Opcional. Se mantienen horas y reglas.",
                            ),
                        ) {
                            personal.forEach { alarm ->
                                val old = v.category(alarm)
                                ToggleLine(
                                    alarm.title +
                                        if (old != null && old.id != id) " · " + old.name else "",
                                    alarm.id in alarms,
                                    detail = a.time(alarm.fire) + " · " + alarm.repeatLabel(),
                                    leading = {
                                        if (old != null) CategoryBadge(old)
                                        else Illustration(Artwork.CLOCK, Modifier.size(46.dp))
                                    },
                                ) { on ->
                                    alarms = if (on) alarms + alarm.id else alarms - alarm.id
                                }
                            }
                        }
                    if (v.choices.isNotEmpty())
                        MemberFold(
                            tr("Calendars", "Calendarios"),
                            Artwork.CALENDAR,
                            v.choices.filter { it.id in sources }.map { v.labelFor(it).title },
                            tr("None chosen", "Ninguno elegido"),
                            tr(
                                "Optional. Their events keep their times and alarm rules.",
                                "Opcional. Sus eventos mantienen horas y reglas.",
                            ),
                        ) {
                            v.choices.forEach { choice ->
                                val old = v.category(choice.id)
                                val label = v.labelFor(choice)
                                ToggleLine(
                                    label.title +
                                        if (old != null && old.id != id) " · " + old.name else "",
                                    choice.id in sources,
                                    detail = label.account,
                                    leading = { CalendarMark(choice, old) },
                                ) { on ->
                                    sources = if (on) sources + choice.id else sources - choice.id
                                }
                            }
                        }
                    HorizontalDivider()
                }
                CategoryStylePicker(entry, { tone = it }, { glyph = it }) { invalidEmoji = it }
                if (original != null)
                    PlainButton({ remove = true }) {
                        Text(tr("Remove category", "Quitar categoría"), color = colors.error)
                    }
            }
        },
        confirmButton = {
            PlainButton(
                {
                    val chosen = if (onCreated == null) personal else emptyList()
                    engine.saveCategory(
                        entry,
                        sources.toSet(),
                        chosen.associate { it.id to (it.id in alarms) },
                    )
                    onCreated?.invoke(entry)
                    close()
                },
                enabled = !invalidEmoji && unique && validText(entry.name, 28),
            ) {
                Text(tr("Save category", "Guardar categoría"))
            }
        },
        dismissButton = { PlainButton(close) { Text(tr("Cancel", "Cancelar")) } },
    )
}

/** One kind of thing a category can hold. Closed, it names the ones already in it. */
@Composable
private fun MemberFold(
    title: String,
    picture: Artwork,
    chosen: List<String>,
    none: String,
    hint: String,
    choices: @Composable () -> Unit,
) {
    val focus = LocalFocusManager.current
    var open by rememberSaveable { mutableStateOf(false) }
    FoldButton(
        title,
        if (chosen.isEmpty()) none
        else
            chosen.take(2).joinToString(", ") +
                if (chosen.size > 2) " +" + (chosen.size - 2) else "",
        picture,
        open,
    ) {
        // The keyboard would cover the list that opens.
        focus.clearFocus()
        open = !open
    }
    if (open) {
        Hint(hint)
        choices()
    }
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
            WholeWords(label, color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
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
    SoftButton({ adding = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Illustration(Artwork.PAINT, Modifier.size(28.dp))
        Spacer(Modifier.width(8.dp))
        Text(tr("Create a category", "Crear una categoría"), Modifier.weight(1f, fill = false))
    }
}

fun LazyListScope.calendarAgenda(a: MainActivity, v: ViewData, browse: (String) -> Unit) {
    val alarms = v.alarms.comingUp().filter { !it.manual && !it.shared }
    if (alarms.isEmpty())
        item {
            Panel {
                Info(
                    Artwork.EVENT,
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
                    Artwork.CALENDAR,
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
                val active = v.alarms.comingUp().filter { v.category(it)?.id == category.id }
                val own = active.filter { it.manual }.map { it.title }.distinct()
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
                        WholeWords(
                            category.name,
                            style = type.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Hint(summary)
                        if (own.isNotEmpty())
                            Hint(
                                tr("Your alarms: ", "Tus alarmas: ") +
                                    own.take(3).joinToString(", ") +
                                    if (own.size > 3) " +" + (own.size - 3) else "",
                            )
                    }
                    val edit = tr("Edit category", "Editar categoría")
                    Illustration(
                        Artwork.PENCIL,
                        Modifier.size(28.dp).semantics { contentDescription = edit },
                    )
                }
            }
        } else if (entries.isNotEmpty() && v.categories.isNotEmpty())
            item { Section(tr("No category", "Sin categoría")) }
        items(entries, key = { it.id }) { calendar -> CalendarSettings(a, v, calendar, browse) }
    }
}

private val pageOutline = Color(0xFF3C2447)
private val pagePaper = Color(0xFFFFF6E3)

/** The app's calendar page, with its cover in the calendar's own color. */
@Composable
private fun CalendarPage(cover: Color, connected: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 46f
        val line = Stroke(2.2f * u, join = StrokeJoin.Round, cap = StrokeCap.Round)
        val page = Rect(6f * u, 8f * u, 40f * u, 41f * u)
        val corner = CornerRadius(6f * u)
        drawRoundRect(pagePaper, page.topLeft, page.size, corner)
        clipRect(bottom = 19f * u) { drawRoundRect(cover, page.topLeft, page.size, corner) }
        drawLine(pageOutline, Offset(page.left, 19f * u), Offset(page.right, 19f * u), line.width)
        drawRoundRect(pageOutline, page.topLeft, page.size, corner, line)
        for (x in listOf(15f, 31f)) {
            drawLine(pageOutline, Offset(x * u, 5f * u), Offset(x * u, 12f * u), 5f * u, StrokeCap.Round)
            drawLine(pagePaper, Offset(x * u, 5f * u), Offset(x * u, 12f * u), 1.6f * u, StrokeCap.Round)
        }
        if (connected) {
            val check =
                Path().apply {
                    moveTo(15.5f * u, 30f * u)
                    lineTo(21f * u, 35f * u)
                    lineTo(31f * u, 25f * u)
                }
            drawPath(check, pageOutline, style = Stroke(6f * u, join = StrokeJoin.Round, cap = StrokeCap.Round))
            drawPath(check, cover, style = Stroke(3f * u, join = StrokeJoin.Round, cap = StrokeCap.Round))
        } else
            for (row in 0..1) for (col in 0..2) {
                val day = Offset((14f + col * 9f) * u, (26f + row * 8f) * u)
                drawCircle(pageOutline, 3.4f * u, day)
                drawCircle(cover, 2.2f * u, day)
            }
    }
}

@Composable
internal fun CalendarMark(choice: CalendarChoice, category: Category?, connected: Boolean = false) {
    val color = choice.calendarColor?.let { Color(it).copy(alpha = 1f) }
    if (category != null)
        Box {
            CategoryBadge(category)
            if (color != null)
                Spacer(
                    Modifier.align(Alignment.BottomEnd)
                        .size(17.dp)
                        .border(1.dp, colors.outline, CircleShape)
                        .padding(1.dp)
                        .border(2.dp, colors.surface, CircleShape)
                        .background(color, CircleShape),
                )
        }
    else CalendarPage(color ?: colors.primary, connected, Modifier.size(46.dp))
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
            WholeWords(title, fontWeight = FontWeight.SemiBold)
            Hint(description)
        }
        end()
    }
}
