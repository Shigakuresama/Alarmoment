package app.bridgealarm

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A time of day the way this phone shows the clock: "10:00 PM" or "22:00". */
internal fun MainActivity.readableMinute(value: Int) =
    time(
        LocalDate.now()
            .atTime(value / 60, value % 60)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli(),
    )

internal fun MainActivity.windowLabel(from: Int, until: Int) =
    if (from == until) tr("All day", "Todo el día")
    else "${readableMinute(from)} – ${readableMinute(until)}"

@Composable
fun BubbleSettings(a: MainActivity) {
    val store = a.bubbles
    val items by store.reminders.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    var sample by remember { mutableStateOf(false) }
    var guide by rememberSaveable { mutableStateOf(false) }
    // The tab shows its own guide card until it is skipped or finished. Follow that preference so
    // the replay button appears as soon as the card closes, not on the next visit.
    val prefs = a.engine().prefs
    val lessonKey = Destination.BUBBLES.lesson().key
    var seen by remember(prefs, lessonKey) { mutableStateOf(prefs.getBoolean(lessonKey, false)) }
    DisposableEffect(prefs, lessonKey) {
        // SharedPreferences holds listeners weakly; this effect keeps the strong reference.
        val listener =
            android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
                if (key == lessonKey) seen = p.getBoolean(lessonKey, false)
            }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    // A replayed guide belongs to the empty state only. Creating a reminder closes it.
    LaunchedEffect(items.isNotEmpty()) { if (items.isNotEmpty()) guide = false }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (items.isEmpty() && guide) GuideCard(a, Destination.BUBBLES.lesson()) { guide = false }
        if (items.isEmpty())
            Panel {
                Illustration(
                    Artwork.BUBBLES,
                    Modifier.size(64.dp).align(Alignment.CenterHorizontally),
                )
                WholeWords(
                    tr("Repeat a short floating note", "Repite una nota breve en pantalla"),
                    style = type.titleLarge,
                )
                Hint(
                    if (BubbleAccess.supported)
                        tr(
                            "Create a message that floats across your phone screen while you use other apps.",
                            "Crea un mensaje que flote en la pantalla del teléfono mientras usas otras apps.",
                        )
                    else
                        tr(
                            "Create a message that floats across the screen while you use Alarmoment.",
                            "Crea un mensaje que flote en la pantalla mientras usas Alarmoment.",
                        ),
                )
                Action(tr("Create reminder", "Crear recordatorio"), Artwork.BUBBLES) {
                    adding = java.util.UUID.randomUUID().toString()
                }
                SoftButton({ sample = true }, Modifier.fillMaxWidth()) {
                    WholeWords(tr("Test bubble", "Probar burbuja"))
                }
                if (!guide && seen)
                    PlainButton({ guide = true }, Modifier.fillMaxWidth()) {
                        WholeWords(tr("Quick guide", "Guía rápida"))
                    }
            }
        else {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val count = items.count { it.active }
                Text(
                    tr("$count active", "$count en uso"),
                    Modifier.align(Alignment.CenterVertically).padding(end = 10.dp),
                    style = type.titleMedium,
                )
                MainButton({ adding = java.util.UUID.randomUUID().toString() }) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    WholeWords(tr("Add reminder", "Añadir recordatorio"))
                }
            }
            ReminderCards(a, items)
            Panel {
                BubbleAccessSettings(a, (items.firstOrNull { it.active } ?: items.first()).rule)
            }
        }
    }
    adding?.let { id -> key(id) { BubbleEditor(a, id, newBubbleRule()) { adding = null } } }
    if (sample) BubblePreview(newBubbleRule().withSample()) { sample = false }
}

/** Saved reminders, with the editor, the preview and the question before deleting one. */
@Composable
internal fun ReminderCards(a: MainActivity, items: List<BubbleEntry>) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<BubbleRule?>(null) }
    for (entry in items) key(entry.id) {
        ReminderCard(
            a,
            entry,
            { editing = entry.id },
            { preview = entry.rule },
            { deleting = entry.id },
        )
    }
    items.find { it.id == editing }?.let {
        key(it.id) { BubbleEditor(a, it.id, it.rule) { editing = null } }
    }
    preview?.let { BubblePreview(it) { preview = null } }
    deleting?.let { id ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(tr("Delete reminder?", "¿Eliminar recordatorio?")) },
            text = { Text(items.find { it.id == id }?.rule?.text.orEmpty()) },
            dismissButton = { PlainButton({ deleting = null }) { Text(tr("Cancel", "Cancelar")) } },
            confirmButton = {
                PlainButton({
                    a.bubbles.delete(id)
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
        rule.changedLook()?.let { Hint(it) }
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
                WholeWords(tr("Show reminders", "Mostrar recordatorios"))
                if (!rule.enabled) Hint(tr("Paused", "En pausa"))
                else if (next > 0) {
                    val date =
                        Instant.ofEpochMilli(next).atZone(ZoneId.systemDefault()).toLocalDate()
                    val today =
                        Instant.ofEpochMilli(a.wallTime)
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                    val label =
                        when (date) {
                            today -> tr("Next", "Siguiente")
                            today.plusDays(1) -> tr("Tomorrow", "Mañana")
                            else -> date.short()
                        }
                    Hint("$label · ${a.time(next.wholeMinute())}")
                }
            }
            Switch(rule.enabled, null)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SoftButton(edit) { WholeWords(tr("Edit reminder", "Editar recordatorio")) }
            PlainButton(test) { WholeWords(tr("Test bubble", "Probar burbuja")) }
            IconButton(remove) {
                val label = tr("Remove ", "Eliminar ") + rule.text
                Illustration(
                    Artwork.TRASH,
                    Modifier.size(26.dp).semantics { contentDescription = label },
                )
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
internal fun BubbleEditor(a: MainActivity, id: String, rule: BubbleRule, close: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(rule.text) }
    var from by rememberSaveable { mutableIntStateOf(rule.from) }
    var until by rememberSaveable { mutableIntStateOf(rule.until) }
    var allDay by rememberSaveable { mutableStateOf(rule.from == rule.until) }
    var font by rememberSaveable { mutableStateOf(rule.font) }
    var color by rememberSaveable { mutableStateOf(rule.color) }
    var size by rememberSaveable { mutableStateOf(rule.size) }
    var shape by rememberSaveable { mutableStateOf(rule.shape) }
    var light by rememberSaveable { mutableStateOf(rule.light) }
    var intervalMs by rememberSaveable { mutableIntStateOf(rule.intervalMs) }
    var effect by rememberSaveable { mutableStateOf(rule.effect) }
    var opacity by rememberSaveable { mutableIntStateOf(rule.opacity) }
    var previousSurface by rememberSaveable { mutableIntStateOf(rule.opacity) }
    var previousText by rememberSaveable { mutableIntStateOf(rule.textOpacity) }
    var textOpacity by rememberSaveable { mutableIntStateOf(rule.textOpacity) }
    var speedPercent by rememberSaveable { mutableIntStateOf(rule.speedPercent) }
    var direction by rememberSaveable { mutableStateOf(rule.direction) }
    var frequency by rememberSaveable { mutableStateOf(rule.frequency) }
    var every by rememberSaveable { mutableStateOf(rule.every.toString()) }
    var minimum by rememberSaveable { mutableStateOf(rule.minimum.toString()) }
    var maximum by rememberSaveable { mutableStateOf(rule.maximum.toString()) }
    var persistent by rememberSaveable { mutableStateOf(rule.persistent) }
    var dock by rememberSaveable { mutableStateOf(rule.dock) }
    var test by remember { mutableStateOf(false) }
    // The detailed look controls stay folded away until the person asks for them.
    var customize by rememberSaveable { mutableStateOf(false) }
    val fixed = frequency == BubbleFrequency.FIXED
    val draft =
        BubbleRule(
            text = text,
            from = from,
            until = if (allDay) from else until,
            font = font,
            size = size,
            color = color,
            shape = shape,
            light = light,
            intervalMs = intervalMs,
            effect = effect,
            opacity = opacity,
            textOpacity = textOpacity,
            speedPercent = speedPercent,
            direction = direction,
            frequency = frequency,
            every = every.toIntOrNull() ?: 0,
            minimum = minimum.toIntOrNull() ?: 0,
            maximum = maximum.toIntOrNull() ?: 0,
            persistent = persistent,
            dock = dock,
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
                    WholeWords(
                        tr("Bubble reminder", "Recordatorio flotante"),
                        Modifier.weight(1f),
                        style = type.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    val startTest = {
                        focus.clearFocus()
                        test = true
                    }
                    // With large text the title needs the row, so Test becomes an icon.
                    if (LocalDensity.current.fontScale > 1.3f)
                        IconButton(startTest) {
                            val label = tr("Test", "Probar")
                            Illustration(
                                Artwork.PLAY,
                                Modifier.size(28.dp).semantics { contentDescription = label },
                            )
                        }
                    else
                        PlainButton(startTest) {
                            Illustration(Artwork.PLAY, Modifier.size(24.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Test", "Probar"))
                        }
                    HelpButton(bubbleEditorHelp)
                }
                BubbleEditorFields(draft.withSample(), Modifier.weight(1f)) { pinned ->
                    Panel {
                        OutlinedTextField(
                            text,
                            { text = it.take(80) },
                            Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions =
                                KeyboardOptions(
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Done,
                                ),
                            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                            label = { Text(tr("Reminder phrase", "Frase de aviso")) },
                            placeholder = {
                                Text(tr("Take a stretch", "Estírate un poco"))
                            },
                        )
                        if (text.isNotBlank() && !validText(text.trim(), 80))
                            Text(
                                tr(
                                    "Use one line of up to 80 characters.",
                                    "Usa una línea de hasta 80 caracteres.",
                                ),
                                color = colors.error,
                            )
                    }
                    BubbleAppearance(draft, customize, { customize = it }) { preset ->
                        focus.clearFocus()
                        val look = preset.applyTo(draft)
                        color = look.color
                        size = look.size
                        font = look.font
                        shape = look.shape
                        light = look.light
                        effect = look.effect
                        opacity = look.opacity
                        textOpacity = look.textOpacity
                        direction = look.direction
                        speedPercent = look.speedPercent
                    }
                    if (customize) {
                        Panel {
                            WholeWords(tr("Style", "Estilo"), style = type.titleLarge)
                            ShapePicker(draft) { shape = it }
                            ColorChoices(color) {
                                focus.clearFocus()
                                color = it
                            }
                            Text(tr("Size", "Tamaño"), style = type.titleMedium)
                            ChoiceRows(
                                BubbleSize.entries,
                                size,
                                { size = it },
                                preferredColumns = 2,
                            ) { item, _ ->
                                ChoiceText(item.label())
                            }
                            Text(
                                tr("Text effect", "Efecto del texto"),
                                style = type.titleMedium,
                            )
                            ChoiceRows(
                                BubbleEffect.entries,
                                effect,
                                { effect = it },
                                preferredColumns = 2,
                            ) { item, _ ->
                                ChoiceText(item.label())
                            }
                            Text(tr("Font", "Tipo de letra"), style = type.titleMedium)
                            ChoiceRows(
                                BubbleFont.entries,
                                font,
                                { font = it },
                                preferredColumns = 3,
                            ) { item, _ ->
                                ChoiceText(item.label())
                            }
                        }
                        if (!pinned)
                            BubbleSwatch(draft.withSample(), animated = true, compact = true)
                        BubbleControls(
                            draft,
                            background = { opacity = it },
                            letters = { textOpacity = it },
                            speed = { speedPercent = it },
                            direction = { direction = it },
                            lighting = {
                                if (it.surface && !light.surface) {
                                    previousSurface = opacity
                                    opacity = minOf(opacity, 40)
                                } else if (!it.surface && light.surface) opacity = previousSurface
                                if (it.letters && !light.letters) {
                                    previousText = textOpacity
                                    textOpacity = textOpacity.coerceIn(25, 40)
                                } else if (!it.letters && light.letters) textOpacity = previousText
                                light = it
                            },
                            interval = { intervalMs = it },
                        )
                    }
                    Panel {
                        Text(tr("Frequency", "Frecuencia"), style = type.titleMedium)
                        ChoiceRows(
                            BubbleFrequency.entries,
                            frequency,
                            {
                                focus.clearFocus()
                                frequency = it
                            },
                            preferredColumns = 2,
                        ) { item, _ ->
                            ChoiceText(item.label())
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
                                    tr(
                                        "Choose 1–1440 minutes.",
                                        "Elige de 1 a 1440 minutos.",
                                    )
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
                                    everyLabel(draft.every) +
                                        tr(" during active hours.", " durante el horario.")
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
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SoftButton({ clock(from) { from = it } }) {
                                    Text(tr("From ", "Desde ") + a.readableMinute(from))
                                }
                                SoftButton({ clock(until) { until = it } }) {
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
                    // Only bubbles drawn over other apps can stay on the phone screen.
                    if (BubbleAccess.supported)
                        PersistentChoice(draft.withSample(), persistent, { persistent = it }) {
                            dock = it
                        }
                }
                MainButton(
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
                    WholeWords(tr("Save and enable", "Guardar y activar"), style = type.titleMedium)
                }
            }
        }
        if (test) BubblePreview(draft.withSample()) { test = false }
    }
}

// Keep the styled example in sight while scrolling. A short window needs the room for inputs.
@Composable
private fun BubbleEditorFields(
    example: BubbleRule,
    modifier: Modifier,
    fields: @Composable (pinned: Boolean) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val pinned = maxHeight >= 225.dp
        val compact = maxHeight < 410.dp
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (pinned) BubbleSwatch(example, animated = true, compact = compact)
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                fields(pinned)
            }
        }
    }
}

@Composable
private fun PersistentChoice(
    rule: BubbleRule,
    on: Boolean,
    turn: (Boolean) -> Unit,
    place: (BubbleDock) -> Unit,
) {
    Panel {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch) {
                turn(it)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                WholeWords(tr("Persistent bubble", "Burbuja persistente"), style = type.titleMedium)
                Hint(
                    tr(
                        "After it floats by, a small circle stays on your screen. Tap it to read the reminder, drag it anywhere, or close it.",
                        "Después de pasar, queda un pequeño círculo en la pantalla. Tócalo para leer el aviso, arrástralo a donde quieras o ciérralo.",
                    ),
                )
            }
            Switch(on, null)
        }
        if (on) {
            Text(tr("Position", "Posición"), style = type.titleMedium)
            DockPicker(rule, place)
            Hint(
                tr(
                    "${rule.dock.label()} · Hidden while typing, in calls and in full-screen apps you paused.",
                    "${rule.dock.label()} · Se oculta al escribir, en llamadas y en apps a pantalla completa en pausa.",
                ),
            )
        }
    }
}

/** A miniature phone with the nine places a persistent bubble can rest. */
@Composable
private fun DockPicker(rule: BubbleRule, choose: (BubbleDock) -> Unit) {
    val tint = rule.color.tint()
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(176.dp)
                .border(2.dp, colors.outline, RoundedCornerShape(26.dp))
                .padding(horizontal = 10.dp, vertical = 14.dp)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BubbleDock.entries.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    row.forEach { option ->
                        val selected = option == rule.dock
                        Box(
                            Modifier.size(48.dp)
                                .clip(CircleShape)
                                .selectable(selected, role = Role.RadioButton) { choose(option) }
                                .semantics { contentDescription = option.label() },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected)
                                Box(
                                    Modifier.size(38.dp)
                                        .background(
                                            tint.copy(alpha = rule.opacity / 100f),
                                            CircleShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        bubbleLetter(rule.text),
                                        color = Color.White.copy(alpha = rule.circleTextAlpha),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp,
                                    )
                                }
                            else
                                Box(
                                    Modifier.size(14.dp)
                                        .border(2.dp, colors.outlineVariant, CircleShape),
                                )
                        }
                    }
                }
            }
        }
    }
}
