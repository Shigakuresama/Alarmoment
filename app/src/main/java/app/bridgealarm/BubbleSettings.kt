package app.bridgealarm

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private fun MainActivity.readableMinute(value: Int) =
    time(
        LocalDate.now()
            .atTime(value / 60, value % 60)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli(),
    )

private fun MainActivity.windowLabel(from: Int, until: Int) =
    if (from == until) tr("All day", "Todo el día")
    else "${readableMinute(from)} – ${readableMinute(until)}"

@Composable
fun BubbleSettings(a: MainActivity) {
    val store = a.bubbles
    val items by store.reminders.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<BubbleRule?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (items.isEmpty())
            Panel {
                Illustration(Artwork.BUBBLES, Modifier.size(64.dp))
                Text(tr("A little nudge", "Un pequeño impulso"), style = type.titleLarge)
                Hint(
                    tr(
                        "Create a message that floats across the screen while you use Alarmoment.",
                        "Crea un mensaje que flote en la pantalla mientras usas Alarmoment.",
                    ),
                )
                Action(tr("Create reminder", "Crear recordatorio"), Icons.Outlined.Add) {
                    editing = java.util.UUID.randomUUID().toString()
                }
                OutlinedButton({ preview = BubbleRule().withSample() }, Modifier.fillMaxWidth()) {
                    Text(tr("Test bubble", "Probar burbuja"))
                }
            }
        else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val count = items.count { it.active }
                Text(
                    tr("$count active", "$count en uso"),
                    Modifier.weight(1f),
                    style = type.titleMedium,
                )
                Button({ editing = java.util.UUID.randomUUID().toString() }) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Text(tr("Add reminder", "Añadir recordatorio"))
                }
            }
            items.forEach { entry ->
                key(entry.id) {
                    ReminderCard(
                        a,
                        entry,
                        { editing = entry.id },
                        { preview = entry.rule },
                        { deleting = entry.id },
                    )
                }
            }
            if (BuildConfig.EXTERNAL_BUBBLES)
                Panel {
                    BubbleAccessSettings(a, (items.firstOrNull { it.active } ?: items.first()).rule)
                }
            else
                Hint(
                    tr(
                        "Reminders appear inside Alarmoment. Missed reminders are skipped.",
                        "Los avisos se muestran en Alarmoment. Se omiten los avisos perdidos.",
                    ),
                )
        }
    }
    editing?.let { id ->
        key(id) {
            BubbleEditor(a, id, items.find { it.id == id }?.rule ?: BubbleRule()) { editing = null }
        }
    }
    preview?.let { BubblePreview(it) { preview = null } }
    deleting?.let { id ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(tr("Delete reminder?", "¿Eliminar recordatorio?")) },
            text = { Text(items.find { it.id == id }?.rule?.text.orEmpty()) },
            dismissButton = { TextButton({ deleting = null }) { Text(tr("Cancel", "Cancelar")) } },
            confirmButton = {
                TextButton({
                    store.delete(id)
                    deleting = null
                }) {
                    Text(tr("Delete", "Eliminar"), color = colors.error)
                }
            },
        )
    }
}

@Composable
private fun ReminderCard(
    a: MainActivity,
    entry: BubbleEntry,
    edit: () -> Unit,
    test: () -> Unit,
    remove: () -> Unit,
) {
    val rule = entry.rule
    val next = entry.history.next
    Panel {
        BubbleSwatch(rule)
        Hint(rule.cadence() + " · " + a.windowLabel(rule.from, rule.until))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                rule.enabled,
                role = Role.Switch,
            ) {
                a.bubbles.update(entry.id, rule.copy(enabled = it))
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(tr("Show reminders", "Mostrar recordatorios"))
                if (!rule.enabled) Hint(tr("Paused", "En pausa"))
                else if (next > 0) {
                    val day =
                        Instant.ofEpochMilli(next).atZone(ZoneId.systemDefault()).toLocalDate()
                    val today =
                        Instant.ofEpochMilli(a.wallTime)
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                    val label =
                        when (day) {
                            today -> tr("Next", "Siguiente")
                            today.plusDays(1) -> tr("Tomorrow", "Mañana")
                            else -> day.toString()
                        }
                    Hint("$label · ${a.time(next)}")
                }
            }
            Switch(rule.enabled, null)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedButton(edit) { Text(tr("Edit reminder", "Editar recordatorio")) }
            TextButton(test) { Text(tr("Test bubble", "Probar burbuja")) }
            IconButton(remove) {
                Icon(Icons.Outlined.DeleteOutline, tr("Remove ", "Eliminar ") + rule.text)
            }
        }
    }
}

private fun BubbleRule.withSample() =
    if (validText(text.trim(), 80)) copy(text = text.trim())
    else copy(text = tr("Take a stretch", "Estírate un poco"))

@Composable
private fun MinuteField(
    label: String,
    value: String,
    update: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value,
        {
            if (it.length <= 4 && it.all(Char::isDigit)) update(it)
        },
        modifier,
        singleLine = true,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        suffix = { Text("min") },
        isError = value.toIntOrNull() !in 1..1440,
    )
}

@Composable
private fun BubbleEditor(a: MainActivity, id: String, rule: BubbleRule, close: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(rule.text) }
    var from by rememberSaveable { mutableIntStateOf(rule.from) }
    var until by rememberSaveable { mutableIntStateOf(rule.until) }
    var allDay by rememberSaveable { mutableStateOf(rule.from == rule.until) }
    var font by rememberSaveable { mutableStateOf(rule.font) }
    var color by rememberSaveable { mutableStateOf(rule.color) }
    var size by rememberSaveable { mutableStateOf(rule.size) }
    var effect by rememberSaveable { mutableStateOf(rule.effect) }
    var opacity by rememberSaveable { mutableIntStateOf(rule.opacity) }
    var direction by rememberSaveable { mutableStateOf(rule.direction) }
    var frequency by rememberSaveable { mutableStateOf(rule.frequency) }
    var every by rememberSaveable { mutableStateOf(rule.every.toString()) }
    var minimum by rememberSaveable { mutableStateOf(rule.minimum.toString()) }
    var maximum by rememberSaveable { mutableStateOf(rule.maximum.toString()) }
    var test by remember { mutableStateOf(false) }
    val fixed = frequency == BubbleFrequency.FIXED
    val draft =
        BubbleRule(
            text = text,
            from = from,
            until = if (allDay) from else until,
            font = font,
            size = size,
            color = color,
            effect = effect,
            opacity = opacity,
            direction = direction,
            frequency = frequency,
            every = every.toIntOrNull() ?: 0,
            minimum = minimum.toIntOrNull() ?: 0,
            maximum = maximum.toIntOrNull() ?: 0,
            enabled = true,
        )
    fun clock(at: Int, set: (Int) -> Unit) {
        TimePickerDialog(
                a,
                { _, h, m -> set(h * 60 + m) },
                at / 60,
                at % 60,
                DateFormat.is24HourFormat(a),
            )
            .show()
    }
    // A full-height editor keeps Test and Save reachable even when the keyboard is up.
    Dialog(
        onDismissRequest = close,
        properties =
            DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        MatchSystemBars()
        val focus = LocalFocusManager.current
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(
                Modifier.safeDrawingPadding()
                    .imePadding()
                    .wrapContentWidth(Alignment.CenterHorizontally)
                    .widthIn(max = 620.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(close) { Icon(Icons.Outlined.Close, tr("Cancel", "Cancelar")) }
                    Text(
                        tr("Bubble reminder", "Recordatorio flotante"),
                        Modifier.weight(1f),
                        style = type.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton({
                        focus.clearFocus()
                        test = true
                    }) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                        Text(tr("Test", "Probar"))
                    }
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Panel {
                        OutlinedTextField(
                            text,
                            { text = it.take(80) },
                            Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                            label = { Text(tr("Reminder phrase", "Frase de aviso")) },
                            placeholder = { Text(tr("Take a stretch", "Estírate un poco")) },
                        )
                        if (text.isNotBlank() && !validText(text.trim(), 80))
                            Text(
                                tr(
                                    "Use one line of up to 80 characters.",
                                    "Usa una línea de hasta 80 caracteres.",
                                ),
                                color = colors.error,
                            )
                        BubbleSwatch(draft.withSample(), animated = true)
                    }
                    Panel {
                        Text(tr("Frequency", "Frecuencia"), style = type.titleMedium)
                        Choices(BubbleFrequency.entries, frequency, { it.label() }) {
                            focus.clearFocus()
                            frequency = it
                        }
                        if (fixed) {
                            MinuteField(
                                tr("Every", "Cada"),
                                every,
                                { every = it },
                                Modifier.fillMaxWidth(),
                            )
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                MinuteField(
                                    tr("Minimum", "Mínimo"),
                                    minimum,
                                    { minimum = it },
                                    Modifier.weight(1f),
                                )
                                MinuteField(
                                    tr("Maximum", "Máximo"),
                                    maximum,
                                    { maximum = it },
                                    Modifier.weight(1f),
                                )
                            }
                        }
                        if (!draft.validTiming)
                            Text(
                                if (fixed)
                                    tr("Choose 1–1440 minutes.", "Elige de 1 a 1440 minutos.")
                                else
                                    tr(
                                        "Use 1–1440 minutes. Maximum must be greater than minimum.",
                                        "Usa entre 1 y 1440 minutos. El máximo debe superar al mínimo.",
                                    ),
                                color = colors.error,
                                style = type.bodyMedium,
                            )
                        else
                            Hint(
                                if (fixed)
                                    tr(
                                        "Repeats every $every min during active hours.",
                                        "Se repite cada $every min durante el horario.",
                                    )
                                else
                                    tr(
                                        "Each new wait is between $minimum and $maximum min.",
                                        "Cada nueva espera dura entre $minimum y $maximum min.",
                                    ),
                            )
                    }
                    Panel {
                        Text(tr("Active hours", "Horario"), style = type.titleMedium)
                        Row(
                            Modifier.fillMaxWidth().toggleable(allDay, role = Role.Switch) {
                                allDay = it
                                if (!allDay && from == until) until = (from + 9 * 60) % 1440
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(tr("All day", "Todo el día"), Modifier.weight(1f))
                            Switch(allDay, null)
                        }
                        if (!allDay) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton({ clock(from) { from = it } }) {
                                    Text(tr("From ", "Desde ") + a.readableMinute(from))
                                }
                                OutlinedButton({ clock(until) { until = it } }) {
                                    Text(tr("Until ", "Hasta ") + a.readableMinute(until))
                                }
                            }
                            if (from == until)
                                Hint(
                                    tr(
                                        "Matching times mean all day.",
                                        "Horas iguales indican todo el día.",
                                    ),
                                )
                            if (from > until)
                                Hint(tr("Ends the next day", "Termina al día siguiente"))
                        }
                        Hint(
                            tr(
                                "Missed reminders are skipped. The phone stays asleep.",
                                "Se omiten los avisos perdidos. El teléfono no se enciende.",
                            ),
                        )
                    }
                    Panel {
                        Text(tr("Style", "Estilo"), style = type.titleLarge)
                        ColorChoices(color) {
                            focus.clearFocus()
                            color = it
                        }
                        Text(tr("Size", "Tamaño"), style = type.titleMedium)
                        Choices(BubbleSize.entries, size, { it.label() }) { size = it }
                        Text(tr("Text effect", "Efecto del texto"), style = type.titleMedium)
                        Choices(BubbleEffect.entries, effect, { it.label() }) { effect = it }
                        Text(tr("Font", "Tipo de letra"), style = type.titleMedium)
                        Choices(BubbleFont.entries, font, { it.label() }) { font = it }
                        BubbleSwatch(draft.withSample(), animated = true)
                        Text(
                            tr("Background opacity", "Opacidad del fondo") + " · $opacity%",
                            style = type.titleMedium,
                        )
                        Slider(
                            opacity.toFloat(),
                            {
                                focus.clearFocus()
                                opacity = kotlin.math.round(it).toInt()
                            },
                            valueRange = 25f..100f,
                            steps = 14,
                            modifier =
                                Modifier.semantics {
                                    contentDescription =
                                        tr("Bubble opacity", "Opacidad de la burbuja")
                                },
                        )
                        if (
                            BuildConfig.EXTERNAL_BUBBLES &&
                                android.os.Build.VERSION.SDK_INT >= 30 &&
                                opacity > 80
                        )
                            Hint(
                                tr(
                                    "Over other apps, opacity stops at 80% so taps pass through.",
                                    "Sobre otras apps, la opacidad máxima es del 80 % para dejar pasar los toques.",
                                ),
                            )
                        Text(tr("Direction", "Dirección"), style = type.titleMedium)
                        Choices(BubbleDirection.entries, direction, { it.label() }) {
                            direction = it
                        }
                    }
                }
                Button(
                    {
                        val saved =
                            if (fixed) draft.copy(minimum = rule.minimum, maximum = rule.maximum)
                            else draft.copy(every = rule.every)
                        a.bubbles.update(id, saved)
                        close()
                    },
                    enabled = draft.valid,
                    modifier =
                        Modifier.fillMaxWidth().padding(vertical = 9.dp).heightIn(min = 50.dp),
                ) {
                    Text(tr("Save and enable", "Guardar y activar"), style = type.titleMedium)
                }
            }
        }
        if (test) BubblePreview(draft.withSample()) { test = false }
    }
}
