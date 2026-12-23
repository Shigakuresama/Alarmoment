package app.bridgealarm

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
                if (task != default) {
                    engine.prefs.edit { putString("task", task.name) }
                    default = task
                }
            }
        }
    }
}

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
            // A new default never moves a tile under the finger.
            for (row in challengeOrder.chunked(columns)) {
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
                IconButton(
                    makeDefault,
                    Modifier.semantics {
                        contentDescription =
                            tr("Default challenge, ", "Reto predeterminado, ") + title
                        selected = active
                    },
                ) {
                    DefaultStar(
                        active,
                        Modifier.size(30.dp).graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        },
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
                Illustration(Artwork.PRACTICE, Modifier.size(28.dp))
            }
            Text(
                task.description(),
                style = type.bodyMedium,
                color = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}

/** A gold star on the default challenge. The others have only its outline. */
@Composable
private fun DefaultStar(active: Boolean, modifier: Modifier) {
    val edge = if (active) Color(0xff4A3A8C) else colors.onSurfaceVariant
    Canvas(modifier) {
        val outer = size.minDimension * .46f
        val star =
            Path().apply {
                for (corner in 0 until 10) {
                    val radius = if (corner % 2 == 0) outer else outer * .52f
                    val angle = PI * (corner / 5.0 - .5)
                    val x = center.x + radius * cos(angle).toFloat()
                    val y = center.y + radius * sin(angle).toFloat()
                    if (corner == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
        if (active) drawPath(star, Color(0xffFFD66B))
        drawPath(star, edge, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
    }
}

/** The phrase of each connected calendar, to practice it. Null while none is coming up. */
private class CalendarPhrase(val calendar: String, val phrase: String?)

@Composable
private fun CalendarExamples(a: MainActivity, snapshot: ViewData) {
    var trying by rememberSaveable { mutableStateOf<String?>(null) }
    trying?.let { phrase -> ChallengePreview(a, phrase) { trying = null } }
    val premium = premiumAi(a)
    val phrases =
        snapshot.choices.mapNotNull { calendar ->
            val source =
                snapshot.sources.find { it.id == calendar.id && it.task.canAskForText }
                    ?: return@mapNotNull null
            val style = source.phraseStyle
            val name = snapshot.labelFor(calendar).full
            if (style != PhraseStyle.SMART && style != PhraseStyle.EVENT_TITLE)
                return@mapNotNull CalendarPhrase(name, CalendarPhrases.text(source, calendar.name))
            // An event override can leave a connected rule without a typing example.
            val example =
                snapshot.alarms
                    .filter {
                        it.active && it.source == source.id && it.challenge() == Task.PHRASE
                    }
                    .minByOrNull { it.fire }
            CalendarPhrase(
                name + " · " + style.label(premium && source.id != CONTACT_BIRTHDAYS),
                example?.let { nextPhrase(a, it) },
            )
        }
    if (phrases.isEmpty()) return
    Panel {
        Text(tr("Calendar phrases", "Frases por calendario"), style = type.titleMedium)
        Hint(tr("Tap one to practice it.", "Toca una para practicarla."))
        for (row in phrases)
            if (row.phrase != null) PhraseRow(row.phrase, row.calendar) { trying = row.phrase }
            else
                Column(Modifier.padding(horizontal = 14.dp)) {
                    Text(row.calendar, style = type.labelMedium, color = colors.onSurfaceVariant)
                    Hint(
                        tr(
                            "No upcoming typing challenges on this calendar.",
                            "No hay próximos retos de escritura en este calendario.",
                        ),
                    )
                }
    }
}
