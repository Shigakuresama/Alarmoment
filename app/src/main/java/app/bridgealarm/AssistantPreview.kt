package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek

internal fun AlarmIdea.repeatLabel() =
    Pattern.entries.firstOrNull { it.days == days }?.label()
        ?: DayOfWeek.entries
            .filter { (days and it.bit()) != 0 }
            .joinToString(" · ") { it.shortName() }

/** The AI phrase this draft will ask for, when its challenge types one. */
internal val AlarmIdea.typedPhrase
    get() = phrase.takeIf { task == Task.PHRASE || task == Task.RANDOM }.orEmpty()

/** A random challenge asks for the phrase only when it picks typing. */
internal val AlarmIdea.phraseHint: String?
    get() {
        val said = typedPhrase.ifEmpty { return null }
        return if (task == Task.RANDOM)
            tr("If it asks for a phrase, type “$said”", "Si pide una frase, escribe «$said»")
        else tr("Type “$said”", "Escribe «$said»")
    }

/** Typing the AI phrase is offered over the [usual] challenge, never over one the person named. */
internal fun AlarmIdea.offersTyping(usual: Task) =
    phrase.isNotEmpty() && usual != Task.PHRASE && (task == Task.PHRASE || !explicitTask)

/** A tap is a choice, so later changes to the draft keep it. */
internal fun AlarmIdea.typing(on: Boolean, usual: Task) =
    if (on) copy(task = Task.PHRASE, explicitTask = true)
    else copy(task = usual, explicitTask = false)

/** The phrase the AI wrote for a draft, one tap from being its challenge. */
@Composable
internal fun TypeAiPhrase(a: MainActivity, idea: AlarmIdea, change: (AlarmIdea) -> Unit) {
    val usual = a.engine().defaultTask
    if (idea.offersTyping(usual))
        SwitchCell(
            tr("Turn it off by typing “${idea.phrase}”", "Apagarla escribiendo «${idea.phrase}»"),
            idea.task == Task.PHRASE,
            Artwork.AI_PEN,
        ) {
            change(idea.typing(it, usual))
        }
}

private fun AlarmIdea.reason() =
    if (explicitTask) tr("Your choice", "Tu elección")
    else tr("Your default challenge", "Tu reto predeterminado")

@Composable
internal fun AssistantPreview(
    a: MainActivity,
    idea: AlarmIdea,
    alarms: List<Alarm>,
    action: String = tr("Review alarm", "Revisar alarma"),
    change: (AlarmIdea) -> Unit,
    review: (AlarmIdea) -> Unit,
) {
    val at = idea.ringAt(a.wallTime)
    a.RefreshDraftAt(at)
    val repeat = idea.repeatLabel()
    Panel(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(
            tr("Draft · not scheduled", "Borrador · sin programar"),
            style = type.labelLarge,
            color = colors.primary,
        )
        Text(idea.title, style = type.titleLarge)
        Text(a.time(at), style = type.headlineLarge, fontWeight = FontWeight.Bold)
        if (idea.leadSeconds == 0) Text(day(at) + " · " + repeat, style = type.titleMedium)
        else {
            val target = at + idea.leadSeconds * 1000L
            Text(day(at) + " · " + earlyLabel(idea.leadSeconds), style = type.titleMedium)
            Hint(
                tr("Target", "Hora elegida") +
                    " · " +
                    day(target) +
                    " · " +
                    a.time(target) +
                    " · " +
                    repeat,
            )
        }
        if (at <= a.wallTime)
            Text(
                tr(
                    "This alert time has passed. Choose a later time.",
                    "La hora del aviso ya pasó. Elige una hora posterior.",
                ),
                color = colors.error,
            )
        else PersonalOverlapNote(alarms, at)
        if (idea.fromEvent)
            Hint(
                tr(
                    "Based on your next visible calendar alarm. This copy won’t follow event changes.",
                    "Basado en la próxima alarma visible de calendario. Esta copia no seguirá los cambios del evento.",
                ),
            )
        HorizontalDivider()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Illustration(idea.task.art, Modifier.size(58.dp))
            Column(Modifier.weight(1f)) {
                Text(idea.task.label(), style = type.titleMedium)
                val switchSaysIt = idea.offersTyping(a.engine().defaultTask)
                WholeWords(
                    idea.phraseHint?.takeUnless { switchSaysIt } ?: idea.reason(),
                    style = type.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        TypeAiPhrase(a, idea, change)
        Action(action, Artwork.PENCIL) {
            review(idea)
        }
    }
}
