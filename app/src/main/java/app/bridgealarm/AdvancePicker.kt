package app.bridgealarm

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** The editor has other "Custom" choices, such as the repeat pattern. */
internal const val ADVANCE_CUSTOM = "advance-custom"

/** The quick choice, in minutes, that matches these seconds exactly. */
internal fun Int.advancePreset(): Int? = sharedLeadMinutes.firstOrNull { it * 60 == this }

@Composable
internal fun MainActivity.eventPreview(start: Long, seconds: Int): String {
    val at = CalendarTiming.alertAt(start, seconds, wallTime)
    RefreshDraftAt(at)
    val label =
        if (seconds > 0 && at == start) tr("At start", "Al empezar")
        else tr("Preview", "Vista previa")
    return "$label · " + stamp(at)
}

/** One control for every alarm: quick presets, or an exact amount through Custom. */
@Composable
internal fun AdvancePicker(
    seconds: Int,
    preview: (@Composable (Int) -> String)? = null,
    change: (Int) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val stopTyping = stopTyping()
    val custom = seconds.advancePreset() == null
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Illustration(Artwork.HOURGLASS, Modifier.size(28.dp))
            Text(tr("Ring early", "Aviso previo"), style = type.titleSmall)
        }
        ChoiceRows(
            sharedLeadMinutes,
            seconds.advancePreset() ?: -1,
            { change(it * 60) },
            preferredColumns = 3,
        ) { minutes, _ ->
            ChoiceText(if (minutes == 0) tr("On time", "A la hora") else "$minutes min")
        }
        Surface(
            onClick = {
                stopTyping()
                open = true
            },
            modifier =
                Modifier.fillMaxWidth().testTag(ADVANCE_CUSTOM).semantics {
                    role = Role.Button
                    selected = custom
                },
            shape = RoundedCornerShape(16.dp),
            color = if (custom) colors.secondaryContainer else colors.surfaceContainer,
            contentColor = if (custom) colors.onSecondaryContainer else colors.onSurface,
            border = if (custom) BorderStroke(1.5.dp, colors.primary) else null,
        ) {
            Row(
                Modifier.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Custom", "Personalizado"), style = type.labelLarge)
                    Text(
                        if (custom) earlyLabel(seconds)
                        else tr("Hours, minutes and seconds", "Horas, minutos y segundos"),
                        style = type.bodySmall,
                    )
                }
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp))
            }
        }
    }
    if (open)
        AdvanceDialog(seconds, preview, { open = false }) {
            change(it)
            open = false
        }
}

@Composable
private fun AdvanceDialog(
    initial: Int,
    preview: (@Composable (Int) -> String)?,
    close: () -> Unit,
    choose: (Int) -> Unit,
) {
    fun initialField(value: Int) = if (value == 0) "" else value.toString()
    var hours by rememberSaveable { mutableStateOf(initialField(initial / 3600)) }
    var minutes by rememberSaveable { mutableStateOf(initialField(initial / 60 % 60)) }
    var seconds by rememberSaveable { mutableStateOf(initialField(initial % 60)) }
    val value = advanceSeconds(hours, minutes, seconds)
    AlertDialog(
        modifier = Modifier.safeDrawingPadding().imePadding(),
        properties = androidx.compose.ui.window.DialogProperties(decorFitsSystemWindows = false),
        onDismissRequest = close,
        title = { Text(tr("Ring early", "Aviso previo")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (preview != null && value != null)
                    Text(
                        preview(value),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = type.titleMedium,
                        color = colors.primary,
                    )
                else
                    Text(
                        tr(
                            "Move the alarm earlier and keep its repeat schedule.",
                            "Adelanta la alarma sin cambiar la repetición.",
                        ),
                    )
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stacked = maxWidth < 230.dp || LocalDensity.current.fontScale > 1.15f
                    val field = Modifier.width(if (stacked) maxWidth else (maxWidth - 18.dp) / 3)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        maxItemsInEachRow = if (stacked) 1 else 3,
                    ) {
                        AmountField(tr("Hours", "Horas"), hours, field, highest = 23) { hours = it }
                        AmountField(tr("Minutes", "Minutos"), minutes, field) { minutes = it }
                        AmountField(tr("Seconds", "Segundos"), seconds, field, last = true) {
                            seconds = it
                        }
                    }
                }
                if (value == null)
                    Text(
                        tr(
                            "Enter 0–23 hours, 0–59 minutes and 0–59 seconds.",
                            "Usa de 0 a 23 horas, de 0 a 59 minutos y de 0 a 59 segundos.",
                        ),
                        color = colors.error,
                    )
                else
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                    ) {
                        Text(
                            if (value == 0) tr("On time", "A la hora indicada")
                            else earlyLabel(value),
                            Modifier.fillMaxWidth().padding(14.dp),
                            style = type.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                if (value != 0)
                    PlainButton({
                        hours = ""
                        minutes = ""
                        seconds = ""
                    }) {
                        Text(tr("Reset to zero", "Restablecer a cero"))
                    }
            }
        },
        confirmButton = {
            MainButton({ value?.let(choose) }, enabled = value != null) {
                Text(tr("Apply", "Aplicar"))
            }
        },
        dismissButton = { PlainButton(close) { Text(tr("Cancel", "Cancelar")) } },
    )
}

@Composable
private fun AmountField(
    name: String,
    text: String,
    modifier: Modifier,
    highest: Int = 59,
    last: Boolean = false,
    change: (String) -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(name, style = type.labelMedium)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { edited ->
                if (edited.length <= 2 && edited.all { it in '0'..'9' }) change(edited)
            },
            modifier =
                Modifier.fillMaxWidth().revealEditorInput().semantics { contentDescription = name },
            placeholder = { Text("00", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
            isError = (text.toIntOrNull() ?: 0) > highest,
            singleLine = true,
            shape = MaterialTheme.shapes.large,
            textStyle = type.titleLarge.copy(textAlign = TextAlign.Center),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = if (last) ImeAction.Done else ImeAction.Next,
                ),
        )
    }
}
