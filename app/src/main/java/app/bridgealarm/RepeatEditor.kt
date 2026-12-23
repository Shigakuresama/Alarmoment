package app.bridgealarm

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.material3.*
import androidx.compose.runtime.*
import java.time.LocalDate
import java.time.LocalTime

internal fun minuteLabel(value: Int) = LocalTime.of(value / 60, value % 60).toString()

internal fun MainActivity.pickMinute(value: Int, changed: (Int) -> Unit) {
    TimePickerDialog(this, { _, h, m -> changed(h * 60 + m) }, value / 60, value % 60,
        android.text.format.DateFormat.is24HourFormat(this)).show()
}

@Composable
internal fun HourlySettings(a: MainActivity) {
    var window by remember { mutableStateOf(a.engine().options.hourlyWindow()) }
    var draftFrom by remember(window) { mutableIntStateOf(window?.from ?: 1320) }
    var draftUntil by remember(window) { mutableIntStateOf(window?.until ?: 420) }
    fun update(next: LocalMinuteWindow?) {
        window = next
        draftFrom = next?.from ?: 1320
        draftUntil = next?.until ?: 420
        a.engine().quietHours(next)
    }
    Toggle(tr("Quiet hours for hourly alarms", "Horas de silencio para alarmas por hora"), window != null) {
        update(if (it) LocalMinuteWindow(1320, 420) else null)
    }
    Hint(tr("Only pauses hourly repeating alarms. Regular, daily, and calendar alarms still ring.",
        "Solo pausa alarmas cada hora. Las alarmas normales, diarias y de calendario siguen sonando."))
    window?.let { w ->
        val valid = (draftFrom - draftUntil + 1440) % 1440 >= 60
        val dirty = draftFrom != w.from || draftUntil != w.until
        PlainButton({ a.pickMinute(draftFrom) { draftFrom = it } }) {
            Text(tr("From ", "Desde ") + minuteLabel(draftFrom))
        }
        PlainButton({ a.pickMinute(draftUntil) { draftUntil = it } }) {
            Text(tr("Until ", "Hasta ") + minuteLabel(draftUntil))
        }
        if (!valid) Hint(tr("Leave at least one hour awake.", "Deja al menos una hora activa."))
        if (dirty && valid) {
            MainButton({ update(LocalMinuteWindow(draftFrom, draftUntil)) }) {
                Text(tr("Apply", "Aplicar"))
            }
        }
    }
}

@Composable
internal fun RepeatEditor(a: MainActivity, value: RepeatOptions, event: Alarm? = null,
                          change: (RepeatOptions) -> Unit) {
    val hourly = value.hours > 0
    if (event != null) {
        Toggle(tr("Every day", "Cada día"), value.daily) { change(RepeatOptions(daily = it)) }
        val start = (event.anchor.takeIf { it > 0 } ?: event.start).localDay()
        if (event.spanEnd > start) {
            val dates = "${LocalDate.ofEpochDay(start)} – ${LocalDate.ofEpochDay(event.spanEnd)}"
            PlainButton({ change(RepeatOptions(daily = true, span = true)) }) {
                Text(tr("Every day of this event", "Cada día de este evento") + " ($dates)")
            }
        }
    }
    Toggle(tr("Repeat hourly", "Repetir por hora"), hourly) {
        change(RepeatOptions(hours = if (it) 1 else 0))
    }
    if (hourly) {
        Choices(listOf(1, 2, 3, 4, 6, 8, 12), value.hours, { "$it h" }) { change(value.copy(hours = it)) }
        var edit by remember { mutableStateOf(false) }
        val window = a.engine().options.hourlyWindow()
        PlainButton({ edit = !edit }) {
            Text(tr("Edit hourly quiet hours", "Editar horas de silencio") + " · " +
                (window?.let { minuteLabel(it.from) + "–" + minuteLabel(it.until) } ?: tr("Off", "No")))
        }
        if (edit) HourlySettings(a)
        Toggle(tr("Ring during hourly quiet hours", "Sonar durante las horas de silencio"), value.bypass) {
            change(value.copy(bypass = it))
        }
    }
    if (event == null || hourly || value.daily) {
        if (value.span) Hint(tr("Ends with the event", "Termina con el evento"))
        else if (value.endDay != 0L) Hint(tr("Through ", "Hasta ") + LocalDate.ofEpochDay(value.endDay))
        else if (value.ticks == 0) Hint(tr("No end date", "Sin fecha de fin"))
        if (hourly) Hint(tr("Skipped and quiet hours count toward the limit.",
            "Las horas omitidas y de silencio cuentan para el límite."))
        OutlinedTextField(value.ticks.takeIf { it > 0 }?.toString().orEmpty(), { input ->
            if (input.isEmpty() || input.toIntOrNull() in 1..999999)
                change(value.copy(ticks = input.toIntOrNull() ?: 0, endDay = 0, span = false))
        }, singleLine = true, label = { Text(tr("Scheduled occurrences", "Repeticiones programadas")) })
        PlainButton({
            val d = LocalDate.now()
            DatePickerDialog(a, { _, y, m, day ->
                change(value.copy(endDay = LocalDate.of(y, m + 1, day).toEpochDay(), ticks = 0, span = false))
            }, d.year, d.monthValue - 1, d.dayOfMonth).apply {
                datePicker.minDate = System.currentTimeMillis()
            }.show()
        }) { Text(tr("Choose last date", "Elegir última fecha")) }
        if (value.endDay > 0 || value.span || value.ticks > 0)
            PlainButton({ change(value.copy(ticks = 0, endDay = 0, span = false)) }) {
                Text(tr("Repeat indefinitely", "Repetir sin límite"))
            }
    }
}
