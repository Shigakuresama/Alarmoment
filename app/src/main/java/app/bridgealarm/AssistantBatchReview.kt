package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal fun createAlarmsLabel(count: Int) =
    if (count == 1) tr("Create 1 alarm", "Crear 1 alarma")
    else tr("Create $count alarms", "Crear $count alarmas")

internal fun createdAlarmsLabel(count: Int) =
    if (count == 1) tr("Created 1 alarm", "Se creó 1 alarma")
    else tr("Created $count alarms", "Se crearon $count alarmas")

/** A course length isn't set on a repeating alarm, so say what will happen instead. */
internal fun courseNote(batch: AlarmBatch) =
    // Only an everyday alarm can be given a last day.
    if (batch.drafts.all { it.idea.days == 127 })
        tr(
            "These repeat every day until you turn them off, so “${batch.course}” isn’t set. To set a last day, edit each alarm after creating it.",
            "Se repiten cada día hasta que las apagues, así que «${batch.course}» no se aplicó. Para fijar el último día, edita cada alarma después de crearla.",
        )
    else
        tr(
            "These repeat on the days shown until you turn them off, so “${batch.course}” isn’t set.",
            "Se repiten los días indicados hasta que las apagues, así que «${batch.course}» no se aplicó.",
        )

/** An amber note that never blocks creating. */
@Composable
private fun BatchNote(text: String) {
    Surface(color = colors.tertiaryContainer, shape = MaterialTheme.shapes.medium) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Outlined.Info, null, tint = colors.onTertiaryContainer)
            Text(text, Modifier.weight(1f), color = colors.onTertiaryContainer)
        }
    }
}

/** The review for a request that produced several alarms. Nothing is saved before Create. */
@Composable
internal fun AssistantBatchReview(
    a: MainActivity,
    batch: AlarmBatch,
    creating: Boolean,
    problem: String,
    change: (Int, AlarmIdea) -> Unit,
    edit: (Int) -> Unit,
    remove: (Int) -> Unit,
    create: () -> Unit,
) {
    val drafts = batch.drafts
    val times = drafts.map { it.idea.ringAt(a.wallTime) }
    times.filter { it > a.wallTime }.minOrNull()?.let { a.RefreshDraftAt(it) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                tr("Review alarms (${drafts.size})", "Revisar alarmas (${drafts.size})"),
                Modifier.semantics { heading() },
                style = type.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Hint(
                tr(
                    "Drafts · nothing is scheduled until you create them.",
                    "Borradores · no se programa nada hasta que los crees.",
                ),
            )
        }
        if (batch.course.isNotEmpty()) BatchNote(courseNote(batch))
        batch.unclear.forEach {
            BatchNote(
                tr(
                    "I couldn’t turn “$it” into an alarm, so it isn’t in this list. Describe it again on its own.",
                    "No pude convertir «$it» en una alarma, así que no está en esta lista. Descríbela de nuevo por separado.",
                ),
            )
        }
        if (batch.leftOut.isNotEmpty())
            BatchNote(
                tr(
                    "Up to ${AssistantBatch.LIMIT} alarms per request. Not included: ",
                    "Hasta ${AssistantBatch.LIMIT} alarmas por petición. No se incluyó: ",
                ) + batch.leftOut.joinToString(" · ") { "“$it”" },
            )
        drafts.forEachIndexed { index, draft ->
            val idea = draft.idea
            val at = times[index]
            val clock = a.time(at)
            Panel {
                Column(
                    Modifier.semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(clock, style = type.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        listOfNotNull(
                                day(at),
                                idea.repeatLabel(),
                                idea.leadSeconds.takeIf { it > 0 }?.let(::earlyLabel),
                            )
                            .joinToString(" · "),
                        style = type.titleMedium,
                    )
                    Text(idea.title + " · " + idea.task.label(), style = type.bodyLarge)
                    if (!idea.offersTyping(a.engine().defaultTask)) idea.phraseHint?.let { Hint(it) }
                }
                if (!creating) TypeAiPhrase(a, idea) { change(index, it) }
                if (at <= a.wallTime)
                    Text(
                        tr(
                            "This alert time has passed. Edit or remove it.",
                            "La hora del aviso ya pasó. Edítala o quítala.",
                        ),
                        color = colors.error,
                    )
                if (draft.assumedMorning)
                    BatchNote(
                        tr(
                            "You didn’t say AM or PM, so this is in the morning. Edit it if you meant the evening.",
                            "No dijiste a. m. ni p. m., así que es por la mañana. Edítala si era por la tarde.",
                        ),
                    )
                if (idea.task == Task.QR || idea.task == Task.PHOTO)
                    BatchNote(
                        tr(
                            "Uses the camera. After creating, practice it once in Tools so Android can ask for camera access.",
                            "Usa la cámara. Después de crearla, practícala una vez en Herramientas para que Android pida acceso a la cámara.",
                        ),
                    )
                val twin =
                    drafts.indices.any { other ->
                        other != index &&
                            drafts[other].idea.clock == idea.clock &&
                            drafts[other].idea.days == idea.days &&
                            times[other] == at
                    }
                if (twin)
                    BatchNote(
                        tr(
                            "Same time as another alarm in this list",
                            "Misma hora que otra alarma de esta lista",
                        ),
                    )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    SoftButton(
                        { edit(index) },
                        Modifier.heightIn(min = 48.dp).semantics {
                            contentDescription =
                                tr("Edit the $clock alarm", "Editar la alarma de las $clock")
                        },
                        enabled = !creating,
                    ) {
                        Text(tr("Edit", "Editar"))
                    }
                    TextButton(
                        { remove(index) },
                        Modifier.heightIn(min = 48.dp).semantics {
                            contentDescription =
                                tr("Remove the $clock alarm", "Quitar la alarma de las $clock")
                        },
                        enabled = !creating,
                    ) {
                        Text(tr("Remove", "Quitar"))
                    }
                }
            }
        }
        if (drafts.isEmpty())
            Hint(
                tr(
                    "No drafts left. Describe new alarms below.",
                    "No quedan borradores. Describe nuevas alarmas abajo.",
                ),
            )
        if (problem.isNotEmpty())
            Text(
                problem,
                Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                color = colors.error,
            )
        if (drafts.isNotEmpty())
            MainButton(
                create,
                Modifier.fillMaxWidth().heightIn(min = 54.dp),
                enabled = !creating && times.all { it > a.wallTime },
            ) {
                if (creating) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(createAlarmsLabel(drafts.size), style = type.titleMedium)
            }
    }
}
