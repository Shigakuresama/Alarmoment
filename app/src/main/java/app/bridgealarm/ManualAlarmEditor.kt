package app.bridgealarm

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ManualSave(
    val request: String,
    val pending: Boolean = true,
    val stored: Boolean = false,
)

// Only a phrase from the name needs to wait for the model. Key its result to the draft
// so the previous title's answer cannot be saved while a new one is generated.
@Composable
private fun ManualPhrase.editorAnswer(
    title: String,
    fixed: String,
    previous: Alarm?,
    model: TitleGenerator,
): String? {
    val spanish = BridgeLanguage.spanish
    if (this != ManualPhrase.SMART) return resolve(title, fixed, previous, model, spanish)
    val content by
        key(title, spanish, previous?.title, previous?.phrase, previous?.phraseMode) {
            produceState<String?>(null) {
                value =
                    withContext(Dispatchers.Default) {
                        resolve(title, fixed, previous, model, spanish)
                    }
            }
        }
    return content
}

@Composable
internal fun ManualAlarmEditor(
    a: MainActivity,
    alarm: Alarm?,
    idea: AlarmIdea? = null,
    copy: DuplicateDraft? = null,
    onSaved: (String) -> Unit = {},
    close: () -> Unit,
) {
    val catalog by a.engine().data.collectAsStateWithLifecycle()
    // A copy fills in the editor like a saved alarm, but stays a new alarm with no ID to edit.
    val seed = alarm ?: remember(copy) { copy?.template() }
    val blank = alarm == null && idea == null && copy == null
    var categoryId by rememberSaveable { mutableStateOf(seed?.categoryId.orEmpty()) }
    var title by rememberSaveable { mutableStateOf(seed?.title ?: idea?.title.orEmpty()) }
    // True only while the title came from "Describe it" and the person hasn't typed over it.
    var titleFromDescription by rememberSaveable { mutableStateOf(false) }
    var clock by rememberSaveable { mutableStateOf(seed?.clock ?: idea?.clock ?: "07:00") }
    val plan = idea?.let { p -> Pattern.entries.find { it.days == p.days } ?: Pattern.CUSTOM }
    var repeat by rememberSaveable { mutableStateOf(seed?.pattern() ?: plan ?: Pattern.ONCE) }
    val reuseFire = alarm?.takeIf { it.reusable }?.fire
    var selectedDay by rememberSaveable {
        mutableLongStateOf(
            if (reuseFire != null) 0L else seed?.scheduledDay ?: idea?.scheduledDay ?: 0L,
        )
    }
    val scheduledDay = if (repeat == Pattern.ONCE) selectedDay else 0L
    var custom by rememberSaveable { mutableIntStateOf(seed?.days ?: idea?.days ?: 0) }
    val days = if (repeat == Pattern.CUSTOM) custom else repeat.days
    var options by rememberSaveable { mutableStateOf(seed?.repeatOptions() ?: RepeatOptions()) }
    val recurrence = if (days == 127) options.copy(daily = options.hours == 0 &&
        (options.ticks > 0 || options.endDay > 0)) else RepeatOptions()
    var task by rememberSaveable {
        mutableStateOf(seed?.task ?: idea?.task ?: a.engine().defaultTask)
    }
    // True while strict ringing, not the person, chose the phrase.
    var swapped by rememberSaveable { mutableStateOf(false) }
    fun choose(next: StrictSwap) {
        task = next.task
        swapped = next.swapped
    }
    var awakeCheck by rememberSaveable { mutableStateOf(seed?.awakeCheck ?: false) }
    var lockMinutes by rememberSaveable { mutableIntStateOf(alarm?.lockEditsMinutes ?: 0) }
    var strict by rememberSaveable { mutableStateOf(alarm?.strictAccountability ?: false) }
    // An alarm already inside its lock can't be changed here, even by an editor opened earlier.
    val lockNow = rememberLockNow(a.wallTime, listOfNotNull(alarm))
    val locked = alarm?.editsLocked(lockNow) == true
    var leadSeconds by rememberSaveable {
        mutableIntStateOf(seed?.leadSeconds ?: idea?.leadSeconds ?: 0)
    }
    // The last quick reminder's exact instant, while its clock and date are still shown.
    var quickClock by rememberSaveable { mutableStateOf("") }
    var quickDay by rememberSaveable { mutableLongStateOf(0L) }
    var quickAt by rememberSaveable { mutableLongStateOf(0L) }
    val notBefore = QuickTime(quickClock, quickDay, quickAt).floorFor(clock, scheduledDay)
    fun timingFor(advance: Int) =
        manualTiming(
            alarm,
            clock,
            days,
            a.wallTime,
            scheduledDay = scheduledDay,
            leadSeconds = advance,
            notBefore = notBefore,
        )
    val timing = timingFor(leadSeconds)
    a.RefreshDraftAt(timing.at)
    fun isPast(at: Long) = scheduledDay != 0L && at <= a.wallTime
    val passed = isPast(timing.at)
    var sound by rememberSaveable { mutableStateOf(seed?.sound.orEmpty()) }
    var after by rememberSaveable { mutableStateOf(seed?.after.orEmpty()) }
    // An AI draft arrives with its own phrase. Everything else starts with a local suggestion.
    val written = idea?.phrase?.ifBlank { null }
    val newPhrases = newPhrases(a)
    val premium = premiumAi(a)
    var mode by rememberSaveable {
        mutableStateOf(
            seed?.phraseMode
                ?: if (written == null || newPhrases) ManualPhrase.SMART else ManualPhrase.FIXED,
        )
    }
    var fixed by rememberSaveable {
        mutableStateOf(seed?.phrase ?: written ?: a.engine().phrase)
    }
    var trying by rememberSaveable { mutableStateOf<String?>(null) }
    val usesPhrase = task == Task.PHRASE || task == Task.RANDOM
    val request = rememberSaveable { copy?.request ?: UUID.randomUUID().toString() }
    val result by a.engine().manualSave.collectAsStateWithLifecycle()
    val current = result?.takeIf { it.request == request }
    val saving = current?.pending == true
    if (current?.stored == true)
        LaunchedEffect(request) {
            onSaved(alarm?.id ?: request)
            close()
        }
    val answer =
        if (usesPhrase) mode.editorAnswer(title, fixed, seed, a.engine().smart)
        else seed?.phrase ?: a.engine().phrase
    val phrasing = newPhrases && mode == ManualPhrase.SMART
    val pickPhrasing = pickAiPhrasing(a) { mode = ManualPhrase.SMART }
    // With AI phrasing, the draft's own phrase is the first, unless it gets another title.
    val opening = written?.takeIf { phrasing && title.trim() == idea.title.trim() }
    trying?.let { text ->
        ChallengePreview(a, text, categoryId = categoryId, name = givenName(title)) { trying = null }
    }
    val needsDays = repeat == Pattern.CUSTOM && days == 0
    val prefix =
        if (alarm?.state == State.PAUSED) tr("Off · If resumed", "En pausa · Si se reactiva")
        else tr("Next", "Próxima")
    fun timingLabel(label: String, at: Long, advance: Int) =
        when {
            needsDays -> tr("Select at least one day.", "Elige al menos un día.")
            isPast(at) && advance > 0 ->
                tr(
                    "The early alarm is in the past. Shorten the advance or choose a later time.",
                    "El aviso previo ya pasó. Redúcelo o elige una hora posterior.",
                )
            isPast(at) -> tr("Choose a future time or date", "Elige una hora o fecha futura")
            else -> "$label · " + a.stamp(at)
        }
    val preview = if (recurrence.hours > 0 || recurrence.daily) {
        val origin = alarm?.takeIf { reuseFire == null && it.anchor > 0 && it.clock == clock && it.hours == recurrence.hours }?.anchor
            ?: (timing.at + leadSeconds * 1000L)
        RepeatRule(
            origin,
            127,
            recurrence.hours,
            recurrence.endDay,
            recurrence.ticks,
            leadSeconds,
        ).next(
            a.wallTime,
            quiet = a.engine().options.hourlyWindow().takeUnless { recurrence.bypass },
            wallTime = java.time.LocalTime.parse(clock).takeIf { recurrence.hours == 0 },
        )
    } else timing.at
    val next = if (preview == null) tr("No rings before the end. Check quiet hours or the end date.",
        "No quedan alarmas. Revisa el horario de silencio o la fecha final.")
        else timingLabel(prefix, preview, leadSeconds)
    AlarmEditorLayout(
        saving = saving,
        valid = preview != null && !(strict && !task.allowedWithStrictLock) && recurrence.allowsLock(lockMinutes) && !passed && !needsDays && answer != null && !locked,
        error = current != null && !saving && !current.stored,
        saveLabel =
            if (reuseFire != null) tr("Schedule again", "Volver a programar")
            else if (copy != null) tr("Save copy", "Guardar copia")
            else tr("Save", "Guardar"),
        confirm = save@{
                val resolved = answer ?: return@save
                a.engine()
                    .manual(
                        request,
                        title,
                        clock,
                        days,
                        task,
                        alarm?.id,
                        sound,
                        if (usesPhrase) mode else seed?.phraseMode ?: ManualPhrase.FIXED,
                        resolved,
                        scheduledDay,
                        reuseFire = reuseFire,
                        categoryId = categoryId,
                        leadSeconds = leadSeconds,
                        recurrence = recurrence,
                        awakeCheck = awakeCheck && recurrence.hours != 1,
                        notBefore = notBefore,
                        lockEditsMinutes = lockMinutes,
                        strictAccountability = strict,
                        after = after,
                        copiedPhrase = copy?.phrase.orEmpty(),
                        opening = opening.takeIf { usesPhrase },
                    )
            },
        close = close,
    ) {
        if (saving) {
            Text(title.ifBlank { "Alarmoment" })
            Text(a.time(timing.at), style = type.titleLarge)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            if (locked) Hint(checkNotNull(alarm).lockNote(a.wallTime))
            if (copy != null)
                Hint(
                    if (copy.originalPaused)
                        tr(
                            "The original stays paused. Saving turns this copy on.",
                            "La original sigue en pausa. Al guardar, esta copia se activa.",
                        )
                    else
                        tr(
                            "This copy isn’t saved yet. The original won’t change.",
                            "Esta copia aún no está guardada. La original no cambiará.",
                        ),
                )
            else if (alarm == null) GuideCard(a, manualLesson())
            // Only a blank new alarm: a one-time reminder counted from now, saved like any other.
            if (blank)
                QuickReminders { minutes ->
                    val quick = quickTime(minutes, System.currentTimeMillis())
                    clock = quick.clock
                    repeat = Pattern.ONCE
                    selectedDay = quick.day
                    quickClock = quick.clock
                    quickDay = quick.day
                    quickAt = quick.notBefore
                    leadSeconds = 0
                    if (title.isBlank()) {
                        title = tr("Quick reminder", "Recordatorio rápido")
                        titleFromDescription = true
                    }
                }
            // Only a blank new personal alarm. Assistant drafts and edits keep their own values.
            if (blank)
                DescribeAlarm(a, catalog) { draft ->
                    // A second description replaces the first one's title, never a typed one.
                    if (title.isBlank() || titleFromDescription) {
                        title = draft.title
                        titleFromDescription = draft.title.isNotBlank()
                    }
                    clock = draft.clock
                    repeat = Pattern.entries.find { it.days == draft.days } ?: Pattern.CUSTOM
                    custom = draft.days
                    selectedDay = draft.scheduledDay
                    leadSeconds = draft.leadSeconds
                    if (draft.explicitTask) choose(StrictSwap(draft.task))
                }
            if (reuseFire != null)
                Hint(
                    tr(
                        "Review the next time. This alarm stays off until you schedule it again.",
                        "Revisa la próxima hora. La alarma seguirá apagada hasta que vuelvas a programarla.",
                    ),
                )

            EditorClock(a, clock, next, needsDays || passed) { clock = it }
            if (!needsDays) {
                if (!passed) PersonalOverlapNote(catalog.alarms, preview ?: timing.at, alarm?.id)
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

            Panel {
                EditorRepeat(
                    a,
                    repeat,
                    custom,
                    selectedDay,
                    timing.at + leadSeconds * 1000L,
                    selectRepeat = { repeat = it; options = RepeatOptions() },
                    selectCustom = { custom = it },
                    selectDay = { selectedDay = it },
                )
                if (days == 127) RepeatEditor(a, options) { options = it }
                else PlainButton({
                    repeat = Pattern.EVERY_DAY
                    options = RepeatOptions(hours = 1)
                }) { Text(tr("Repeat hourly", "Repetir por hora")) }
                if (recurrence.hours > 0 && !catalog.alarms.hourlyRoom(alarm?.id.orEmpty()))
                    Hint(tr("Only 10 hourly alarms can be active.", "Solo puedes activar 10 alarmas por hora."))
                AdvancePicker(
                    leadSeconds,
                    preview = { advance ->
                        val at = timingFor(advance).at
                        a.RefreshDraftAt(at)
                        timingLabel(tr("Preview", "Vista previa"), at, advance)
                    },
                ) {
                    leadSeconds = it
                }
            }
            Panel {
                EditorSection(tr("Details", "Detalles"))
                val focus = LocalFocusManager.current
                OutlinedTextField(
                    title,
                    {
                        title = it.take(70)
                        titleFromDescription = false
                    },
                    Modifier.fillMaxWidth().revealEditorInput(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    label = { Text(tr("Label", "Nombre")) },
                )
                AlarmCategoryPicker(a, catalog, categoryId) { categoryId = it }
            }
            Panel {
                EditorSection(tr("Challenge", "Reto"))
                TaskPicker(task) { choose(StrictSwap(it)) }
                AnimatedVisibility(usesPhrase) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ManualPhraseEditor(
                            mode,
                            fixed,
                            answer,
                            { if (premium && it == ManualPhrase.SMART) pickPhrasing() else mode = it },
                            { fixed = it },
                            { trying = it },
                            premium,
                            phrasing,
                        ) {
                            AlarmAiPhrasing(
                                a,
                                title,
                                opening,
                                known = alarm?.smartTitle(null) == title.trim(),
                                pickPhrasing,
                            ) {
                                trying = it
                            }
                        }
                        if (mode == ManualPhrase.FIXED) AiPhrases(a, title) { fixed = it }
                    }
                }
                if (strict && !task.allowedWithStrictLock)
                    Hint(tr("Strict accountability requires a challenge", "La responsabilidad estricta requiere un reto"))
                if (recurrence.hours == 1) Hint(tr("Hourly alarms skip awake checks.", "Las alarmas cada hora omiten la comprobación."))
                else AwakeCheckSwitch(awakeCheck) { awakeCheck = it }
            }
            Panel {
                EditorSection(tr("Alarm sound", "Sonido de alarma"))
                SoundChoice(a, sound) { sound = it }
                AfterRow(a, after, title) { after = it }
            }
            Panel {
                EditorSection(tr("Accountability", "Responsabilidad"))
                if (copy?.accountabilityOff == true)
                    Hint(
                        tr(
                            "Edit lock and strict accountability start off on copies. Turn them back on here if you want them.",
                            "El bloqueo de cambios y la responsabilidad estricta empiezan desactivados en las copias. Actívalos aquí si los quieres.",
                        ),
                    )
                Text(
                    tr("Prevent last-minute edits", "Impedir cambios de último minuto"),
                    style = type.titleSmall,
                )
                // "Lock immediately until it rings" is too long for a segment.
                Choices(
                    editLockPresets.filter(recurrence::allowsLock),
                    lockMinutes,
                    ::editLockLabel,
                    tiles = true,
                ) {
                    lockMinutes = it
                }
                Hint(
                    if (lockMinutes == 0)
                        tr(
                            "You can change, pause or delete this alarm at any time.",
                            "Puedes cambiar, pausar o eliminar esta alarma cuando quieras.",
                        )
                    else
                        tr(
                            "Once locked, you can't edit, pause, skip or delete it until it rings.",
                            "Una vez bloqueada, no podrás editarla, pausarla, omitirla ni eliminarla hasta que suene.",
                        ),
                )
                // Only a repeating alarm reopens: a one-time alarm is finished once it rings.
                if (!recurrence.allowsLock(lockMinutes)) Hint(tr("Choose a shorter edit lock.", "Elige un bloqueo más corto."))
                if (lockMinutes == LOCK_UNTIL_RINGS && repeat != Pattern.ONCE)
                    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        Hint(
                            tr(
                                "When another ring remains, you have 15 minutes to edit it. Then it locks again until the next ring.",
                                "Si queda otra repetición, tendrás 15 minutos para cambiarla. Luego se bloquea otra vez hasta que vuelva a sonar.",
                            ),
                        )
                    }
                ToggleLine(
                    tr("Strict accountability lock", "Bloqueo estricto de responsabilidad"),
                    strict,
                    detail =
                        tr(
                            "No snooze. Restarting the phone, force-stopping the app or changing the clock while it rings counts as cheating.",
                            "Sin posponer. Reiniciar el teléfono, forzar la detención o cambiar la hora mientras suena cuenta como trampa.",
                        ),
                ) {
                    strict = it
                    choose(StrictSwap(task, swapped).turn(it))
                }
                if (swapped)
                    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        Hint(
                            tr(
                                "A strict alarm needs a challenge, so this one now asks for a phrase. You can pick another one above.",
                                "Una alarma estricta necesita un reto, así que ahora pide una frase. Puedes elegir otro más arriba.",
                            ),
                        )
                    }
            }
        }
    }
}
