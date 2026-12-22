package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.LabelOff
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp

@Composable
internal fun AlarmCategoryPicker(
    a: MainActivity,
    view: ViewData,
    selected: String,
    label: String = tr("Category", "Categoría"),
    none: String = tr("No category", "Sin categoría"),
    enabled: Boolean = true,
    change: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    val current = view.categories.firstOrNull { it.id == selected }
    var expanded by remember { mutableStateOf(false) }
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) CategorySheet(a, view, null, onCreated = { change(it.id) }) { creating = false }

    Box {
        OutlinedButton(
            onClick = {
                focus.clearFocus()
                expanded = true
            },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
        ) {
            if (current != null) CategoryBadge(current)
            else Icon(Icons.AutoMirrored.Outlined.Label, null)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(label, style = type.labelMedium)
                Text(current?.name ?: none, style = type.titleSmall)
            }
            Icon(Icons.Outlined.ExpandMore, null)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(tr("New category", "Nueva categoría")) },
                leadingIcon = { Icon(Icons.Outlined.Add, null) },
                onClick = {
                    expanded = false
                    creating = true
                },
            )
            DropdownMenuItem(
                text = { Text(none) },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.LabelOff, null) },
                onClick = {
                    expanded = false
                    change("")
                },
            )
            for (entry in view.categories) {
                DropdownMenuItem(
                    text = { Text(entry.name) },
                    leadingIcon = { CategoryBadge(entry) },
                    trailingIcon = {
                        if (current?.id == entry.id) Icon(Icons.Outlined.Check, null)
                    },
                    onClick = {
                        expanded = false
                        change(entry.id)
                    },
                )
            }
        }
    }
}

@Composable
internal fun CompletionNote(a: MainActivity, alarm: Alarm) {
    if (!alarm.completedOn(a.wallTime.localDay())) return
    val text =
        if (alarm.stoppedToday(a.wallTime))
            tr("Stopped today · Next: ", "Detenida hoy · Próxima: ") +
                day(alarm.fire) +
                " " +
                a.time(alarm.fire)
        else tr("Completed today at ", "Completada hoy a las ") + a.time(alarm.completedAt)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(17.dp), tint = colors.primary)
        Text(
            text,
            style = type.labelLarge,
            color = colors.primary,
        )
    }
}

/** The exact minute a repeating alarm locks again after it was answered. */
@Composable
internal fun EditGraceNote(a: MainActivity, alarm: Alarm) {
    val until = alarm.editGraceUntil(LocalLockNow.current) ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(Icons.Outlined.LockOpen, null, Modifier.size(17.dp), tint = colors.primary)
        Text(
            tr(
                "You can edit until ${a.time(until)}",
                "Puedes editarla hasta ${a.spanishAt(until).removePrefix("a ")}",
            ),
            style = type.labelLarge,
            color = colors.primary,
        )
    }
}
