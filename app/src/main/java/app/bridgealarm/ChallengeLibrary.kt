package app.bridgealarm

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

@Composable
internal fun ChallengeLibrary(a: MainActivity, view: ViewData, practice: (Task) -> Unit) {
    val engine = a.engine()
    var phrases by rememberSaveable { mutableStateOf(false) }
    val drafts = rememberSaveableStateHolder()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ViewTabs(tr("Challenges", "Retos"), tr("My phrases", "Mis frases"), phrases) {
            phrases = it
        }
        if (phrases) {
            drafts.SaveableStateProvider("phrases") {
                StorePanel(a)
                CalendarExamples(a, view)
            }
        } else {
            var default by remember(engine) { mutableStateOf(engine.defaultTask) }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    tr("Silent practice", "Práctica en silencio"),
                    Modifier.semantics { heading() },
                    style = type.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Hint(
                    tr(
                        "Tap a card to practice. The star sets the default for new alarms and calendars.",
                        "Toca una tarjeta para practicar. La estrella elige el reto de las alarmas y los calendarios nuevos.",
                    ),
                )
            }
            ChallengeGrid(default, practice) { task ->
                if (task.isChallenge && task != default) {
                    engine.prefs.edit { putString("task", task.name) }
                    default = task
                }
            }
        }
    }
}

// Keep both characters and Memory in the first row even with many connected calendars.
// A new default never moves a tile under the user's finger.
private val practiceOrder =
    listOf(
        Task.PHRASE,
        Task.MEMORY,
        Task.MATH,
        Task.CODE,
        Task.PHOTO,
        Task.QR,
        Task.RANDOM,
        Task.COMBO,
        Task.SIMPLE,
    )

@Composable
private fun ChallengeGrid(default: Task, practice: (Task) -> Unit, makeDefault: (Task) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns =
            when {
                maxWidth >= 640.dp * scale -> 3
                maxWidth >= 296.dp * scale -> 2
                else -> 1
            }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in practiceOrder.chunked(columns)) {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for (task in row) {
                        ChallengeTile(
                            task,
                            task == default,
                            Modifier.weight(1f).fillMaxHeight(),
                            { practice(task) },
                            { makeDefault(task) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChallengeTile(
    task: Task,
    active: Boolean,
    modifier: Modifier,
    practice: () -> Unit,
    makeDefault: () -> Unit,
) {
    val title = task.label()
    val fill by
        animateColorAsState(
            if (active) colors.secondaryContainer else colors.surface,
            label = "Default challenge",
        )
    Surface(
        onClick = practice,
        modifier =
            modifier.semantics { contentDescription = tr("Practice ", "Practicar ") + title },
        color = fill,
        contentColor = if (active) colors.onSecondaryContainer else colors.onSurface,
        border = if (active) BorderStroke(1.5.dp, colors.primary) else null,
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(
            Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 15.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    Illustration(task.art, Modifier.size(82.dp))
                }
                val scale by
                    animateFloatAsState(
                        if (active) 1.12f else 1f,
                        spring(.53f, 440f),
                        label = "Default star",
                    )
                if (task.isChallenge) IconButton(
                    makeDefault,
                    Modifier.semantics {
                        contentDescription =
                            tr("Default challenge, ", "Reto predeterminado, ") + title
                        selected = active
                    },
                ) {
                    Icon(
                        if (active) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        null,
                        Modifier.graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        },
                        tint = if (active) colors.primary else colors.onSurfaceVariant,
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    Modifier.weight(1f),
                    style = type.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Icon(Icons.Outlined.PlayCircle, null, Modifier.size(22.dp), tint = colors.primary)
            }
            Text(
                task.description(),
                style = type.bodyMedium,
                color = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CalendarExamples(a: MainActivity, snapshot: ViewData) {
    var trying by rememberSaveable { mutableStateOf<String?>(null) }
    trying?.let { phrase -> ChallengePreview(a, phrase) { trying = null } }
    val phrases =
        snapshot.choices.mapNotNull { calendar ->
            snapshot.sources
                .find { it.id == calendar.id && it.task.canAskForText }
                ?.let { source ->
                    val name = snapshot.labelFor(calendar).full
                    if (
                        source.phraseStyle == PhraseStyle.SMART ||
                            source.phraseStyle == PhraseStyle.EVENT_TITLE
                    ) {
                        // An event override can leave a connected rule without a typing example.
                        val example =
                            snapshot.alarms
                                .asSequence()
                                .filter {
                                    it.active &&
                                        it.source == source.id &&
                                        it.challenge() == Task.PHRASE
                                }
                                .minByOrNull { it.fire }
                        (name + " · " + source.phraseStyle.label()) to
                            example?.let(a.engine()::phraseFor)
                    } else name to CalendarPhrases.text(source, calendar.name)
                }
        }
    if (phrases.isNotEmpty())
        Panel {
            Text(tr("Calendar phrases", "Frases por calendario"), style = type.titleMedium)
            phrases.forEach { (name, phrase) ->
                HorizontalDivider()
                Text(name, style = type.labelLarge, color = colors.primary)
                if (phrase == null) {
                    Hint(
                        tr(
                            "No upcoming typing challenges on this calendar.",
                            "No hay próximos retos de escritura en este calendario.",
                        ),
                    )
                    return@forEach
                }
                Text(phrase, style = type.bodyLarge)
                OutlinedButton({ trying = phrase }, Modifier.fillMaxWidth()) {
                    Text(tr("Try this phrase", "Probar esta frase"))
                }
            }
        }
}
