package app.bridgealarm

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.DayOfWeek
import java.time.LocalTime
import java.util.UUID

internal data class ManualSave(
    val request: String,
    val pending: Boolean = true,
    val stored: Boolean = false,
)

@Composable
fun ManualAlarmEditor(a: MainActivity, alarm: Alarm?, close: () -> Unit) {
    val access by a.engine().access.collectAsStateWithLifecycle()
    var title by rememberSaveable { mutableStateOf(alarm?.title.orEmpty()) }
    var clock by rememberSaveable { mutableStateOf(alarm?.clock ?: "07:00") }
    var repeat by rememberSaveable { mutableStateOf(alarm?.pattern() ?: Pattern.ONCE) }
    var custom by rememberSaveable { mutableIntStateOf(alarm?.days ?: 0) }
    val days = if (repeat == Pattern.CUSTOM) custom else repeat.days
    var task by rememberSaveable { mutableStateOf(alarm?.task ?: a.engine().defaultTask) }
    var sound by rememberSaveable { mutableStateOf(alarm?.sound.orEmpty()) }
    var mode by rememberSaveable { mutableStateOf(alarm?.phraseMode ?: ManualPhrase.SMART) }
    var fixed by rememberSaveable { mutableStateOf(alarm?.phrase ?: a.engine().phrase) }
    var trying by rememberSaveable { mutableStateOf<String?>(null) }
    val usesPhrase = task == Task.PHRASE || task == Task.RANDOM
    val request = rememberSaveable { UUID.randomUUID().toString() }
    val result by a.engine().manualSave.collectAsStateWithLifecycle()
    val current = result?.takeIf { it.request == request }
    val saving = current?.pending == true
    if (current?.stored == true) LaunchedEffect(request) { close() }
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
    trying?.let { text -> ChallengePreview(a, text) { trying = null } }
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
                        a.time(nextDayTime(clock, System.currentTimeMillis())),
                        style = type.titleLarge,
                    )
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            } else
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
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
                        val timing = manualTiming(alarm, clock, days, a.wallTime)
                        val prefix =
                            if (alarm?.state == State.PAUSED)
                                tr("Off · If resumed", "En pausa · Si se reactiva")
                            else tr("Next", "Próxima")
                        Text(
                            "$prefix · " + day(timing.at) + " · " + a.time(timing.at),
                            style = type.titleSmall,
                            color = colors.primary,
                        )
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
                    OutlinedTextField(
                        title,
                        { title = it.take(70) },
                        Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(tr("Label", "Nombre")) },
                    )
                    Text(tr("Repeat", "Repetir"), fontWeight = FontWeight.Medium)
                    Choices(Pattern.entries, repeat, { it.label() }) { repeat = it }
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
                    Choices(availableTasks(access), task, { it.label() }) { task = it }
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
                        )
                },
                enabled = !saving && (repeat != Pattern.CUSTOM || days != 0) && answer != null,
            ) {
                Text(
                    if (saving) tr("Saving…", "Guardando…") else tr("Save", "Guardar"),
                )
            }
        },
        dismissButton = { TextButton(close, enabled = !saving) { Text(tr("Cancel", "Cancelar")) } },
    )
}
