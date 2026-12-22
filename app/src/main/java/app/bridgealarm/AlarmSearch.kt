package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

private val AlarmOrigin.art
    get() =
        when (this) {
            AlarmOrigin.ALL -> Artwork.EVERYTHING
            AlarmOrigin.PERSONAL -> Artwork.CLOCK
            AlarmOrigin.CALENDAR -> Artwork.CALENDAR
            AlarmOrigin.SHARED -> Artwork.PEOPLE
        }

@Composable
private fun FilterTitle(text: String) =
    Text(
        text,
        Modifier.padding(top = 4.dp).semantics { heading() },
        style = type.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )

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
        modifier =
            Modifier.safeDrawingPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth(),
        properties =
            DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        onDismissRequest = close,
        title = { Text(tr("Filter alarms", "Filtrar alarmas")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val focus = LocalFocusManager.current
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(100) },
                    modifier = Modifier.fillMaxWidth().revealEditorInput(),
                    singleLine = true,
                    label = { Text(tr("Alarm name", "Nombre de la alarma")) },
                    shape = RoundedCornerShape(16.dp),
                    leadingIcon = { Illustration(Artwork.SEARCH, Modifier.size(28.dp)) },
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
                SwitchCell(
                    tr("Completed today", "Completadas hoy"),
                    completed,
                    Artwork.DONE,
                ) {
                    focus.clearFocus()
                    completed = it
                }
                FilterTitle(tr("Source", "Origen"))
                EqualCells(8.dp, wrapWords = true, Modifier.fillMaxWidth().selectableGroup()) {
                    for (choice in AlarmOrigin.entries)
                        ChoiceCell(choice.label(), origin == choice, choose = { origin = choice }) {
                            Illustration(choice.art, Modifier.size(30.dp))
                        }
                }
                FilterTitle(tr("Category", "Categoría"))
                EqualCells(8.dp, wrapWords = true, Modifier.fillMaxWidth().selectableGroup()) {
                    ChoiceCell(
                        tr("All categories", "Todas las categorías"),
                        category == null,
                        choose = { category = null },
                    ) {
                        Illustration(Artwork.EVERYTHING, Modifier.size(30.dp))
                    }
                    for (entry in view.categories)
                        ChoiceCell(
                            entry.name,
                            category == entry.id,
                            choose = { category = entry.id },
                        ) {
                            CategoryMark(entry, Modifier.size(30.dp))
                        }
                    ChoiceCell(
                        tr("No category", "Sin categoría"),
                        category == "",
                        choose = { category = "" },
                    ) {
                        Illustration(Artwork.TAG, Modifier.size(30.dp))
                    }
                }
                PlainButton(manage) {
                    Illustration(Artwork.PENCIL, Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Manage categories", "Gestionar categorías"))
                }
                Hint(
                    tr("Filters only change what you see.", "Los filtros solo cambian lo que ves."),
                )
            }
        },
        confirmButton = {
            MainButton({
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
            PlainButton({
                apply(current.clearFilter())
                close()
            }) {
                Text(tr("Show all", "Ver todas"))
            }
        },
    )
}
