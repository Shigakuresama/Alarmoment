package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun AlarmFilterDialog(
    view: ViewData,
    current: HomeOptions,
    manage: () -> Unit,
    apply: (HomeOptions) -> Unit,
    close: () -> Unit,
) {
    var origin by rememberSaveable { mutableStateOf(current.origin) }
    var category by rememberSaveable { mutableStateOf(current.category) }
    var query by rememberSaveable { mutableStateOf(current.query) }
    var completed by rememberSaveable { mutableStateOf(current.completedToday) }
    AlertDialog(
        modifier = Modifier.safeDrawingPadding().imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        onDismissRequest = close,
        title = { Text(tr("Filter alarms", "Filtrar alarmas")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val focus = LocalFocusManager.current
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(100) },
                    modifier = Modifier.fillMaxWidth().revealEditorInput(),
                    singleLine = true,
                    label = { Text(tr("Alarm name", "Nombre de la alarma")) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon =
                        if (query.isNotEmpty())
                            ({
                                IconButton({ query = "" }) {
                                    Icon(Icons.Outlined.Close, tr("Clear name", "Borrar nombre"))
                                }
                            })
                        else null,
                    keyboardOptions =
                        KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                )
                OptionChip(completed, tr("Completed today", "Completadas hoy")) {
                    focus.clearFocus()
                    completed = !completed
                }
                HorizontalDivider()
                Text(tr("Source", "Origen"), style = type.titleSmall)
                Choices(AlarmOrigin.entries, origin, { it.label() }) { origin = it }
                HorizontalDivider()
                Text(tr("Category", "Categoría"), style = type.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OptionChip(category == null, tr("All categories", "Todas las categorías")) {
                        category = null
                    }
                    for (entry in view.categories) OptionChip(
                        category == entry.id,
                        entry.name,
                        leading = { Illustration(entry.icon.art, Modifier.size(26.dp)) },
                    ) {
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
                    current
                        .copy(
                            origin = origin,
                            category = category,
                            query = query.trim(),
                            completedToday = completed,
                        )
                        .forCatalog(view.categories),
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
