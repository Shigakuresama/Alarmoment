package app.bridgealarm

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

internal data class ManualSave(
    val request: String,
    val pending: Boolean = true,
    val stored: Boolean = false,
)

@Composable
fun ManualAlarmEditor(
    a: MainActivity,
    alarm: Alarm?,
    idea: AlarmIdea? = null,
    onSaved: () -> Unit = {},
    close: () -> Unit,
) {
    val catalog by a.engine().data.collectAsStateWithLifecycle()
    var categoryId by rememberSaveable { mutableStateOf(alarm?.categoryId.orEmpty()) }
    var title by rememberSaveable { mutableStateOf(alarm?.title ?: idea?.title.orEmpty()) }
    var clock by rememberSaveable { mutableStateOf(alarm?.clock ?: idea?.clock ?: "07:00") }
    val plan = idea?.let { p -> Pattern.entries.find { it.days == p.days } ?: Pattern.CUSTOM }
    var repeat by rememberSaveable { mutableStateOf(alarm?.pattern() ?: plan ?: Pattern.ONCE) }
    val reuseFire = alarm?.takeIf { it.reusable }?.fire
    var selectedDay by rememberSaveable {
        mutableLongStateOf(
            if (reuseFire != null) 0L else alarm?.scheduledDay ?: idea?.scheduledDay ?: 0L,
        )
    }
    val scheduledDay = if (repeat == Pattern.ONCE) selectedDay else 0L
    var custom by rememberSaveable { mutableIntStateOf(alarm?.days ?: idea?.days ?: 0) }
    val days = if (repeat == Pattern.CUSTOM) custom else repeat.days
    var task by rememberSaveable {
        mutableStateOf(alarm?.task ?: idea?.task ?: a.engine().defaultTask)
    }
    var leadSeconds by rememberSaveable {
        mutableIntStateOf(alarm?.leadSeconds ?: idea?.leadSeconds ?: 0)
    }
    val timing =
        manualTiming(
            alarm,
            clock,
            days,
            a.wallTime,
            scheduledDay = scheduledDay,
            leadSeconds = leadSeconds,
        )
    val passed = scheduledDay != 0L && timing.at <= a.wallTime
    var sound by rememberSaveable { mutableStateOf(alarm?.sound.orEmpty()) }
    var mode by rememberSaveable { mutableStateOf(alarm?.phraseMode ?: ManualPhrase.SMART) }
    var fixed by rememberSaveable { mutableStateOf(alarm?.phrase ?: a.engine().phrase) }
    var trying by rememberSaveable { mutableStateOf<String?>(null) }
    val usesPhrase = task == Task.PHRASE || task == Task.RANDOM
    val request = rememberSaveable { UUID.randomUUID().toString() }
    val result by a.engine().manualSave.collectAsStateWithLifecycle()
    val current = result?.takeIf { it.request == request }
    val saving = current?.pending == true
    if (current?.stored == true)
        LaunchedEffect(request) {
            onSaved()
            close()
        }
    val spanish = BridgeLanguage.spanish
    val answer by
        key(title, mode, fixed, spanish, usesPhrase) {
            produceState<String?>(null) {
                value =
                    if (!usesPhrase) alarm?.phrase ?: a.engine().phrase
                    else
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            mode.resolve(title, fixed, alarm, a.engine().smart, spanish)
                        }
            }
        }
    trying?.let { text -> ChallengePreview(a, text, categoryId = categoryId) { trying = null } }
    AlertDialog(
        modifier = Modifier.safeDrawingPadding().imePadding(),
        properties = androidx.compose.ui.window.DialogProperties(decorFitsSystemWindows = false),
        onDismissRequest = { if (!saving) close() },
        title = { Text(tr("Manual alarm", "Alarma manual")) },
        text = {
            if (saving) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(title.ifBlank { "Alarmoment" })
                    Text(
                        a.time(timing.at),
                        style = type.titleLarge,
                    )
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            } else
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (alarm == null) GuideCard(a, manualLesson())
                    if (reuseFire != null)
                        Hint(
                            tr(
                                "Review the next time. This alarm stays off until you schedule it again.",
                                "Revisa la próxima hora. La alarma seguirá apagada hasta que vuelvas a programarla.",
                            ),
                        )
                    Action(
                        a.time(nextDayTime(clock, System.currentTimeMillis())),
                        Icons.Outlined.Schedule,
                    ) {
                        val t = LocalTime.parse(clock)
                        TimePickerDialog(
                                a,
                                { _, h, m -> clock = LocalTime.of(h, m).toString() },
                                t.hour,
                                t.minute,
                                DateFormat.is24HourFormat(a),
                            )
                            .show()
                    }
                    if (repeat != Pattern.CUSTOM || days != 0) {
                        val prefix =
                            if (alarm?.state == State.PAUSED)
                                tr("Off · If resumed", "En pausa · Si se reactiva")
                            else tr("Next", "Próxima")
                        Text(
                            if (passed && leadSeconds > 0)
                                tr(
                                    "The early alarm is in the past. Shorten the advance or choose a later time.",
                                    "El aviso previo ya pasó. Redúcelo o elige una hora posterior.",
                                )
                            else if (passed)
                                tr("Choose a future time or date", "Elige una hora o fecha futura")
                            else "$prefix · " + day(timing.at) + " · " + a.time(timing.at),
                            style = type.titleSmall,
                            color = if (passed) colors.error else colors.primary,
                        )
                        if (!passed) PersonalOverlapNote(catalog.alarms, timing.at, alarm?.id)
                        if (
                            alarm != null &&
                                alarm.skippedDay > 0 &&
                                alarm.skippedDay >= a.wallTime.localDay()
                        )
                            Hint(
                                if (timing.skippedDay == 0L)
                                    tr(
                                        "Changing the time or repeat clears your skipped date.",
                                        "Cambiar la hora o la repetición quita la fecha omitida.",
                                    )
                                else tr("Skipped date kept", "Se conserva la fecha omitida"),
                            )
                    }
                    AdvancePicker(leadSeconds) { leadSeconds = it }
                    val focus = LocalFocusManager.current
                    OutlinedTextField(
                        title,
                        { title = it.take(70) },
                        Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                        label = { Text(tr("Label", "Nombre")) },
                    )
                    AlarmCategoryPicker(a, catalog, categoryId) { categoryId = it }
                    Text(tr("Repeat", "Repetir"), fontWeight = FontWeight.Medium)
                    Choices(Pattern.entries, repeat, { it.label() }) { repeat = it }
                    if (repeat == Pattern.ONCE) {
                        val date =
                            if (selectedDay == 0L)
                                LocalDate.ofEpochDay((timing.at + leadSeconds * 1_000L).localDay())
                            else LocalDate.ofEpochDay(selectedDay)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({
                                DatePickerDialog(
                                        a,
                                        { _, y, m, d ->
                                            selectedDay = LocalDate.of(y, m + 1, d).toEpochDay()
                                        },
                                        date.year,
                                        date.monthValue - 1,
                                        date.dayOfMonth,
                                    )
                                    .apply {
                                        datePicker.minDate = System.currentTimeMillis()
                                    }
                                    .show()
                            }) {
                                Text(
                                    if (selectedDay == 0L) tr("Choose date", "Elegir fecha")
                                    else
                                        date.format(
                                            java.time.format.DateTimeFormatter.ofLocalizedDate(
                                                    java.time.format.FormatStyle.MEDIUM,
                                                )
                                                .withLocale(BridgeLanguage.locale),
                                        ),
                                )
                            }
                            if (selectedDay != 0L)
                                TextButton({ selectedDay = 0L }) {
                                    Text(tr("Next occurrence", "Próxima vez"))
                                }
                        }
                    }
                    AnimatedVisibility(repeat == Pattern.CUSTOM) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DayOfWeek.entries.forEach { day ->
                                OptionChip(
                                    custom and day.bit() != 0,
                                    day.shortName(),
                                    Modifier.widthIn(min = 83.dp),
                                ) {
                                    custom = custom xor day.bit()
                                }
                            }
                        }
                    }
                    Text(tr("Challenge", "Reto"), fontWeight = FontWeight.Medium)
                    TaskPicker(task) { task = it }
                    AnimatedVisibility(usesPhrase) {
                        ManualPhraseEditor(
                            mode,
                            fixed,
                            answer,
                            { mode = it },
                            { fixed = it },
                            { trying = it },
                        )
                    }
                    SoundChoice(a, sound) { sound = it }
                }
        },
        confirmButton = {
            if (current != null && !saving && !current.stored)
                Text(
                    tr(
                        "Couldn’t save. Your edits are here. Try again.",
                        "No se guardó. Tus cambios siguen aquí. Reintenta.",
                    ),
                    color = colors.error,
                )
            Button(
                {
                    val resolved = answer ?: return@Button
                    a.engine()
                        .manual(
                            request,
                            title,
                            clock,
                            days,
                            task,
                            alarm?.id,
                            sound,
                            if (usesPhrase) mode else alarm?.phraseMode ?: ManualPhrase.FIXED,
                            resolved,
                            scheduledDay,
                            reuseFire = reuseFire,
                            categoryId = categoryId,
                            leadSeconds = leadSeconds,
                        )
                },
                enabled =
                    !saving && !passed && (repeat != Pattern.CUSTOM || days != 0) && answer != null,
            ) {
                Text(
                    when {
                        saving -> tr("Saving…", "Guardando…")
                        reuseFire != null -> tr("Schedule again", "Volver a programar")
                        else -> tr("Save", "Guardar")
                    },
                )
            }
        },
        dismissButton = { TextButton(close, enabled = !saving) { Text(tr("Cancel", "Cancelar")) } },
    )
}
