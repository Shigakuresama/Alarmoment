package app.bridgealarm

import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** A busy calendar must not push a personal alarm out of the editable list. */
internal fun List<Alarm>.recentAlarms(): List<Alarm> {
    val finished = filter {
        it.state == State.DONE || it.state == State.MISSED
    }
        .filterNot { it.soundTest || it.awakeRecheck }
        .sortedByDescending { it.fire }
    val others = finished.filterNot { it.manual }.take(5).mapTo(mutableSetOf()) { it.id }
    return finished.filter { it.manual || it.id in others }
}

/** Finished alarms, newest first. The whole list folds and stays folded. */
internal fun LazyListScope.recentAlarms(
    a: MainActivity,
    recent: List<Alarm>,
    folds: CategoryFolds,
    edit: (Alarm?) -> Unit,
) {
    if (recent.isEmpty()) return
    val folded = RECENT_FOLD in folds.ids
    item(key = "recent-heading") {
        FoldHeading(
            tr("Recent", "Recientes"),
            recent.size,
            folded,
            action =
                if (folded) tr("Show recent alarms", "Mostrar las recientes")
                else tr("Hide recent alarms", "Ocultar las recientes"),
            toggle = { folds.toggle(RECENT_FOLD) },
            detail = tr("Last: ", "Última: ") + a.stamp(recent.first().fire),
        ) {
            HeadingPicture(Artwork.RECENT)
        }
    }
    if (folded) return
    items(recent, key = { "recent:" + it.id }) { alarm ->
        Box(Modifier.animateItem(tween(180), fadeOutSpec = tween(120))) {
            RecentAlarm(a, alarm) { edit(alarm) }
        }
    }
}

@Composable
private fun RecentAlarm(a: MainActivity, alarm: Alarm, edit: () -> Unit) {
    val reuse = tr("Edit & reuse", "Editar y reutilizar")
    Surface(shape = RoundedCornerShape(19.dp), color = colors.surface) {
        Row(
            Modifier.fillMaxWidth()
                .then(
                    if (alarm.reusable)
                        Modifier.clickable(role = Role.Button, onClickLabel = reuse, onClick = edit)
                    else Modifier,
                )
                .heightIn(min = 60.dp)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Illustration(
                if (alarm.state == State.DONE) Artwork.DONE else Artwork.RECENT,
                Modifier.size(34.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    alarm.title,
                    style = type.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    a.stamp(alarm.fire) +
                        " · " +
                        alarm.statusText(a.engine().options.hourlyWindow()),
                    color = colors.onSurfaceVariant,
                    style = type.bodySmall,
                )
                if (alarm.reusable)
                    Text(
                        reuse,
                        color = colors.primary,
                        style = type.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
            }
            if (alarm.reusable) Illustration(Artwork.PENCIL, Modifier.size(28.dp))
        }
    }
}
