package app.bridgealarm

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Both species appear on every deal. Indexes identify the picture, not the card's position. */
internal fun memoryDeck(): IntArray {
    val capybaras = listOf(0, 2, 4, 6, 8)
    val pandas = listOf(1, 3, 5)
    val pair = listOf(capybaras.random(), pandas.random())
    val faces = pair + (capybaras + pandas - pair.toSet()).random()
    return (faces + faces).shuffled().toIntArray()
}

internal data class MemoryTurn(val found: Int = 0, val first: Int = -1, val second: Int = -1) {
    val pairs
        get() = Integer.bitCount(found) / 2

    val busy
        get() = second >= 0

    val solved
        get() = pairs == 3

    fun matched(index: Int) = found and (1 shl index) != 0

    fun visible(index: Int) = matched(index) || first == index || second == index

    fun reveal(deck: IntArray, index: Int): MemoryTurn =
        when {
            solved || busy || index !in deck.indices || visible(index) -> this
            first == -1 -> copy(first = index)
            deck[first] != deck[index] -> copy(second = index)
            else -> MemoryTurn(found or (1 shl first) or (1 shl index))
        }

    fun conceal() = if (busy) MemoryTurn(found) else this
}

private val turnSaver =
    listSaver<MemoryTurn, Int>(
        save = { listOf(it.found, it.first, it.second) },
        restore = { MemoryTurn(it[0], it[1], it[2]) },
    )

private fun cardName(face: Int): String =
    when (face) {
        0 -> tr("Writing capybara", "Capibara que escribe")
        1 -> tr("Red panda with a lock", "Panda rojo con candado")
        2 -> tr("Capybara with a calculator", "Capibara con calculadora")
        3 -> tr("Red panda with dice", "Panda rojo con dados")
        4 -> tr("Capybara with a puzzle", "Capibara con rompecabezas")
        5 -> tr("Red panda with a camera", "Panda rojo con cámara")
        6 -> tr("Capybara with a QR code", "Capibara con código QR")
        else -> tr("Sleepy capybara", "Capibara con sueño")
    }

@Composable
internal fun MemoryGame(interact: () -> Unit, miss: () -> Unit, solved: () -> Unit) {
    val deck = rememberSaveable { memoryDeck() }
    var turn by rememberSaveable(stateSaver = turnSaver) { mutableStateOf(MemoryTurn()) }
    val latestSolved by rememberUpdatedState(solved)
    val haptics = LocalHapticFeedback.current
    val explore =
        LocalContext.current
            .getSystemService(android.view.accessibility.AccessibilityManager::class.java)
            .isTouchExplorationEnabled
    val readingTime = if (explore) 4400L else 1250L
    val timeout =
        LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
            originalTimeoutMillis = readingTime,
            containsIcons = true,
            containsText = true,
        ) ?: readingTime
    LaunchedEffect(turn) {
        if (turn.busy) {
            delay(timeout.coerceIn(readingTime, 10000L))
            turn = turn.conceal()
        } else if (turn.solved) {
            delay(390)
            latestSolved()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            tr("Match the pairs", "Encuentra las parejas"),
            Modifier.weight(1f),
            style = type.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        val count = turn.pairs
        val status =
            when {
                turn.busy -> {
                    val face = cardName(deck[turn.second])
                    tr("$face. Not a match.", "$face. No es pareja.")
                }
                turn.first != -1 -> cardName(deck[turn.first])
                count == 0 -> tr("Find three pairs", "Encuentra tres parejas")
                else -> tr("$count of 3 pairs found", "$count de 3 parejas encontradas")
            }
        Text(
            "$count / 3",
            Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = status
            },
            style = type.titleMedium,
            color = colors.primary,
        )
    }
    for (row in 0..1) Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (col in 0..2) {
            val i = row * 3 + col
            val face = deck[i]
            val revealed = turn.visible(i)
            val matched = turn.matched(i)
            val degrees by
                animateFloatAsState(if (revealed) 180f else 0f, tween(240), label = "Turn card")
            // Keep graphics on the render layer. Only swap the illustration at the half turn.
            val front by remember { derivedStateOf { degrees >= 90f } }
            val scale by
                animateFloatAsState(
                    if (matched) .965f else 1f,
                    androidx.compose.animation.core.spring(dampingRatio = .52f, stiffness = 450f),
                    label = "Settle pair",
                )
            val name =
                tr("Card ", "Carta ") +
                    (i + 1) +
                    " · " +
                    if (revealed) cardName(face) else tr("Face down", "Boca abajo")
            val state = if (matched) tr("Matched", "Pareja encontrada") else ""
            Surface(
                onClick = {
                    val next = turn.reveal(deck, i)
                    if (next != turn) {
                        if (turn.first == -1) interact()
                        if (next.busy && !explore) miss()
                        if (next.pairs > turn.pairs)
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        turn = next
                    }
                },
                enabled = !turn.busy && !revealed,
                modifier =
                    Modifier.weight(1f)
                        .aspectRatio(1f)
                        .semantics {
                            contentDescription = name
                            if (matched) stateDescription = state
                        }
                        .graphicsLayer {
                            rotationY = if (degrees <= 90f) degrees else degrees - 180f
                            cameraDistance = 12f * density
                            scaleX = scale
                            scaleY = scale
                        },
                color =
                    if (!front) Ink
                    else if (matched) colors.secondaryContainer else colors.tertiaryContainer,
                shape = RoundedCornerShape(18.dp),
                border =
                    BorderStroke(
                        1.dp,
                        if (matched) colors.onSecondaryContainer else colors.outlineVariant,
                    ),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (!front) Illustration(Artwork.STARS, Modifier.fillMaxSize(.52f))
                    else {
                        Illustration(
                            Artwork.entries.first { it.character && it.cell == face },
                            Modifier.fillMaxSize(.88f),
                        )
                        if (matched)
                            Icon(
                                Icons.Outlined.CheckCircle,
                                null,
                                Modifier.size(22.dp).align(Alignment.TopEnd),
                                tint = colors.onSecondaryContainer,
                            )
                    }
                }
            }
        }
    }
}
