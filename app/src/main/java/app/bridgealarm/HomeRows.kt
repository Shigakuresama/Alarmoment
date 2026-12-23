package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The next alarm on the screen it will ring with. Always use the phone's confirmed time here, even
 * in a filtered or alphabetical list.
 */
@Composable
internal fun NextStrip(
    a: MainActivity,
    view: ViewData,
    next: Alarm,
    outside: Boolean,
    clear: () -> Unit,
) {
    val rule = view.sources.firstOrNull { it.id == next.source }
    SceneCard(a.engine().options.scene(next, view), RoundedCornerShape(24.dp)) { ink ->
        Row(
            Modifier.fillMaxWidth()
                .padding(start = 20.dp, top = 15.dp, end = 14.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    tr("Next on this phone", "Próxima en este teléfono"),
                    color = ink.label,
                    style = type.labelLarge,
                )
                Text(
                    a.stamp(next.fire),
                    color = ink.text,
                    style = type.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    next.title,
                    color = ink.soft,
                    style = type.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (outside)
                    PlainButton(
                        clear,
                        colors = ButtonDefaults.textButtonColors(contentColor = ink.text),
                    ) {
                        Illustration(Artwork.EVERYTHING, Modifier.size(22.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(tr("Outside this filter · Show all", "Fuera del filtro · Ver todas"))
                    }
            }
            ChallengeMark(next, aiPhrasing(a, next, rule))
        }
    }
}

@Composable
internal fun CompactAlarm(
    a: MainActivity,
    alarm: Alarm,
    view: ViewData,
    source: String?,
    edit: (Alarm?) -> Unit,
    rehearse: ((String) -> Unit)?,
    isNext: Boolean,
) {
    var expanded by rememberSaveable(alarm.id) { mutableStateOf(false) }
    val title = a.time(alarm.fire) + "  ·  " + alarm.title
    // One line of words here. The full facts, with their pictures, open with the options.
    val facts = alarm.facts(a::time)
    val details =
        listOfNotNull(
            if (isNext) tr("Next", "Próxima") else null,
            alarm.cardDetails(a.engine().options.hourlyWindow(), source),
        ) + facts.filter { it.art != Artwork.EVENT }.map { it.text }
    val rule = view.sources.firstOrNull { it.id == alarm.source }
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
                        details.joinToString(" · "),
                        style = type.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AlarmNotes(a, alarm)
                }
                ChallengeMark(alarm, aiPhrasing(a, alarm, rule), 32.dp)
                EditMark(a, alarm, edit)
                OptionsChevron(expanded)
                Spacer(Modifier.width(2.dp))
            }
            AnimatedVisibility(expanded) {
                Column(
                    Modifier.padding(horizontal = 15.dp).padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AlarmFacts(facts)
                    Options(a, alarm, edit, rehearse, rowEdits = true)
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
        // Paused and excluded alarms are listed after the categories, without a heading.
        val underCategory = options.grouped && row.active
        Box(Modifier.animateItem(fadeInSpec = tween(180), fadeOutSpec = tween(120))) {
            if (options.layout == AlarmLayout.CARDS)
                AlarmRow(a, row, view, edit, rehearse, underCategory)
            else
                CompactAlarm(
                    a,
                    row,
                    view,
                    view.alarmSourceText(row, groupedByCategory = underCategory),
                    edit,
                    rehearse,
                    row.id == nextId,
                )
        }
    }
}
