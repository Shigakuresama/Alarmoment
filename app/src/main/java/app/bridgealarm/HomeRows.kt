package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Always use the phone's confirmed time here, even in a filtered or alphabetical list. */
@Composable
internal fun NextStrip(a: MainActivity, next: Alarm, outside: Boolean, clear: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ink)) {
        Image(
            painterResource(R.drawable.sunrise),
            null,
            Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
            alignment = Alignment.CenterEnd,
        )
        Box(
            Modifier.matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(Ink, Ink.copy(alpha = .85f), Ink.copy(alpha = .36f)),
                    ),
                ),
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 15.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                tr("Next on this phone", "Próxima en este teléfono"),
                color = Peach,
                style = type.labelLarge,
            )
            Text(
                a.stamp(next.fire),
                color = Color.White,
                style = type.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            if (outside)
                TextButton(
                    clear,
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                ) {
                    Icon(Icons.Outlined.FilterAltOff, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Outside this filter · Show all", "Fuera del filtro · Ver todas"))
                }
        }
    }
}

@Composable
internal fun EventHeading(section: AlarmSection) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            day(section.rows.first().start),
            Modifier.weight(1f).semantics { heading() },
            style = type.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(section.rows.size.toString(), color = colors.primary, style = type.labelLarge)
    }
}

@Composable
internal fun CategoryControls(count: Int, allCollapsed: Boolean, toggle: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth / LocalDensity.current.fontScale < 276.dp
        val summary = tr("$count categories", "$count categorías")
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (compact) Arrangement.Center else Arrangement.SpaceBetween,
        ) {
            if (!compact)
                Text(
                    summary,
                    Modifier.weight(1f),
                    style = type.labelLarge,
                    color = colors.onSurfaceVariant,
                )
            TextButton(
                onClick = toggle,
                modifier = Modifier.semantics { if (compact) stateDescription = summary },
            ) {
                Icon(
                    if (allCollapsed) Icons.Outlined.UnfoldMore else Icons.Outlined.UnfoldLess,
                    null,
                    Modifier.size(19.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (allCollapsed) tr("Expand all", "Desplegar todas")
                    else tr("Collapse all", "Plegar todas"),
                )
            }
        }
    }
}

@Composable
internal fun CategoryHeading(
    a: MainActivity,
    section: AlarmSection,
    collapsed: Boolean,
    toggle: () -> Unit,
) {
    val category = section.category
    val state = if (collapsed) tr("Collapsed", "Plegada") else tr("Expanded", "Desplegada")
    val action =
        if (collapsed) tr("Expand category", "Desplegar categoría")
        else tr("Collapse category", "Plegar categoría")
    val angle by
        animateFloatAsState(if (collapsed) -90f else 0f, tween(180), label = "Category disclosure")
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .background(colors.background)
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClickLabel = action, onClick = toggle)
            .semantics {
                heading()
                stateDescription = state
            }
            .heightIn(min = 56.dp)
            .padding(vertical = 5.dp, horizontal = 2.dp),
    ) {
        // A sticky header must leave room for the count and still show the next time.
        val stacked = maxWidth / LocalDensity.current.fontScale < 268.dp
        val next =
            if (collapsed) a.stamp(remember(section.rows) { section.rows.minOf { it.fire } })
            else null
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (category != null) CategoryBadge(category)
                else
                    Box(
                        Modifier.size(46.dp).background(colors.surface, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Illustration(Artwork.CLOCK, Modifier.size(38.dp))
                    }
                Column(Modifier.weight(1f)) {
                    Text(
                        category?.name ?: tr("No category", "Sin categoría"),
                        style = type.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!stacked && next != null) CategoryTime(next)
                }
                Text(
                    section.rows.size.toString(),
                    Modifier.background(colors.secondaryContainer, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    color = colors.onSecondaryContainer,
                    style = type.labelLarge,
                )
                Icon(
                    Icons.Outlined.ExpandMore,
                    null,
                    Modifier.graphicsLayer { rotationZ = angle },
                    tint = colors.primary,
                )
            }
            if (stacked && next != null) CategoryTime(next)
        }
    }
}

@Composable
private fun CategoryTime(stamp: String) {
    Text(stamp, color = colors.onSurfaceVariant, style = type.bodySmall)
}

@Composable
internal fun CompactAlarm(
    a: MainActivity,
    alarm: Alarm,
    source: String?,
    edit: (Alarm?) -> Unit,
    rehearse: ((String) -> Unit)?,
    eventView: Boolean,
    isNext: Boolean,
) {
    var expanded by rememberSaveable(alarm.id) { mutableStateOf(false) }
    val status =
        when {
            isNext -> tr("Next", "Próxima")
            alarm.state != State.ARMED -> alarm.statusText()
            alarm.snoozes > 0 -> tr("Snoozed", "Pospuesta")
            alarm.manual -> alarm.repeatLabel()
            alarm.shared -> tr("Shared", "Compartida")
            else -> null
        }
    val time = a.time(alarm.fire)
    val title = if (eventView) alarm.title else "$time  ·  ${alarm.title}"
    val whenText =
        when {
            eventView -> {
                val at =
                    if (alarm.fire.localDay() == alarm.start.localDay()) time
                    else a.stamp(alarm.fire)
                if (alarm.start == alarm.fire) tr("Rings at ", "Suena a las ") + at
                else
                    tr("Alarm ", "Alarma ") +
                        at +
                        tr(" · Starts ", " · Empieza ") +
                        a.time(alarm.start)
            }
            else -> day(alarm.fire)
        }
    val color = if (isNext) colors.primary else colors.onSurface
    Surface(
        shape = RoundedCornerShape(19.dp),
        color = colors.surface,
        border = if (isNext) BorderStroke(1.dp, colors.primary.copy(alpha = .36f)) else null,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 68.dp)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = tr("Alarm options", "Opciones de alarma"),
                    ) {
                        expanded = !expanded
                    }
                    .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        title,
                        style = type.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = color,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(whenText, status, source).distinct().joinToString(" · "),
                        style = type.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (alarm.canUndoSkip(a.wallTime))
                        Text(
                            tr("Next occurrence skipped", "Omitida la próxima repetición"),
                            style = type.labelMedium,
                        )
                    CompletionNote(a, alarm)
                }
                if (alarm.editableFor(null))
                    IconButton({ edit(alarm) }) {
                        Icon(
                            Icons.Outlined.Edit,
                            tr("Edit ${alarm.title}", "Editar ${alarm.title}"),
                            tint = colors.primary,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    tr("Options", "Opciones"),
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(horizontal = 15.dp).padding(bottom = 12.dp)) {
                    Options(a, alarm, edit, rehearse)
                }
            }
        }
    }
}

internal fun LazyListScope.homeRows(
    a: MainActivity,
    rows: List<Alarm>,
    options: HomeOptions,
    view: ViewData,
    edit: (Alarm?) -> Unit,
    rehearse: ((String) -> Unit)? = null,
    nextId: String? = null,
) {
    items(rows, key = { it.id }) { row ->
        Box(Modifier.animateItem(fadeInSpec = tween(180), fadeOutSpec = tween(120))) {
            if (options.layout == AlarmLayout.CARDS) AlarmRow(a, row, view, edit, rehearse)
            else
                CompactAlarm(
                    a,
                    row,
                    view.alarmSourceText(
                        row,
                        groupedByCategory = options.layout == AlarmLayout.CATEGORY && row.active,
                    ),
                    edit,
                    rehearse,
                    options.layout == AlarmLayout.EVENT,
                    row.id == nextId,
                )
        }
    }
}
