package app.bridgealarm

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

internal val strictDraftSaver =
    androidx.compose.runtime.saveable.listSaver<StrictCheckDraft, Long>(
        save = {
            listOf(
                if (it.strict) 1L else 0L,
                it.intervalMinutes,
                it.windowMinutes,
                it.lockMinutes,
                if (it.lockInvalid) 1L else 0L,
            )
        },
        restore = {
            StrictCheckDraft(
                it[0] == 1L,
                it[1],
                it[2],
                it[3],
                it.getOrNull(4) == 1L,
            )
        },
    )

/** Strict accountability for a friend check-in, with presets and any custom duration. */
@Composable
internal fun StrictCheckOptions(draft: StrictCheckDraft, change: (StrictCheckDraft) -> Unit) {
    ToggleLine(
        tr("Strict accountability", "Responsabilidad estricta"),
        draft.strict,
        detail =
            tr(
                "No backup phrase or safety stop. Your friend checks in regularly; if they stop, it unlocks fairly. Leaving early counts as cheating.",
                "Sin frase alternativa ni parada segura. Tu amigo confirma cada cierto tiempo; si deja de hacerlo, se desbloquea sin penalización. Salir antes cuenta como trampa.",
            ),
    ) {
        change(draft.copy(strict = it))
    }
    AnimatedVisibility(draft.strict) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DurationChoice(
                tr("Partner check-in interval", "Intervalo de aviso al amigo"),
                checkinIntervalPresets,
                draft.intervalMinutes,
                allowHours = true,
                tag = "strict-interval",
            ) { minutes, _ ->
                change(draft.copy(intervalMinutes = minutes))
            }
            DurationChoice(
                tr("Response window", "Margen de respuesta"),
                responseWindowPresets,
                draft.windowMinutes,
                allowHours = false,
                tag = "strict-window",
            ) { minutes, _ ->
                change(draft.copy(windowMinutes = minutes))
            }
            DurationChoice(
                tr("Lock changes before the alarm", "Bloquear cambios antes de la alarma"),
                checkinLockPresets,
                draft.lockMinutes,
                allowHours = true,
                tag = "strict-lock",
                allowOff = true,
            ) { minutes, invalid ->
                change(draft.copy(lockMinutes = minutes, lockInvalid = invalid))
            }
            val problem = draft.problem()
            if (problem != null)
                Text(
                    problem,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.error,
                )
            else
                Hint(
                    tr(
                        "Your friend confirms every ${durationLabel(draft.intervalMinutes)} and has ${durationLabel(draft.windowMinutes)} to answer.",
                        "Tu amigo confirma cada ${durationLabel(draft.intervalMinutes)} y tiene ${durationLabel(draft.windowMinutes)} para responder.",
                    ),
                )
        }
    }
}

@Composable
private fun DurationChoice(
    title: String,
    presets: List<Int>,
    minutes: Long,
    allowHours: Boolean,
    tag: String,
    allowOff: Boolean = false,
    pick: (Long, Boolean) -> Unit,
) {
    val preset = presets.firstOrNull { it.toLong() == minutes }
    var custom by rememberSaveable(tag) { mutableStateOf(preset == null) }
    var hours by rememberSaveable(tag) { mutableStateOf(false) }
    var text by rememberSaveable(tag) {
        mutableStateOf(if (preset == null && minutes > 0) minutes.toString() else "")
    }
    Text(title, style = type.titleSmall)
    Box(Modifier.testTag(tag)) {
        Choices(
            presets.map { it.toLong() } + (-1L),
            if (custom) -1L else minutes,
            {
                when {
                    it < 0 -> tr("Custom", "Personalizado")
                    it == 0L && allowOff -> tr("Off", "Desactivado")
                    else -> durationLabel(it)
                }
            },
        ) {
            if (it < 0) {
                custom = true
                val parsed = typedMinutes(text, hours)
                pick(parsed ?: 0L, parsed == null)
            } else {
                custom = false
                pick(it, false)
            }
        }
    }
    if (custom)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                text,
                { next ->
                    text = next.filter { it.isDigit() }.take(5)
                    val parsed = typedMinutes(text, hours)
                    pick(parsed ?: 0L, parsed == null)
                },
                Modifier.weight(1f).testTag("$tag-custom"),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = {
                    Text(if (hours) tr("Hours", "Horas") else tr("Minutes", "Minutos"))
                },
            )
            if (allowHours)
                Box(Modifier.weight(.8f).testTag("$tag-unit")) {
                    Choices(listOf(false, true), hours, { if (it) "h" else "min" }) {
                        hours = it
                        val parsed = typedMinutes(text, hours)
                        pick(parsed ?: 0L, parsed == null)
                    }
                }
        }
}
