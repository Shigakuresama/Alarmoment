package app.bridgealarm

import android.os.Bundle
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class RingActivity : ComponentActivity() {
    override fun attachBaseContext(base: android.content.Context) =
        super.attachBaseContext(AppLocale.wrap(base))

    override fun onPostResume() {
        super.onPostResume()
        // A swipe always restores the system controls. Leave them visible for touch exploration.
        if (!getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled) {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    override fun onStop() {
        // Home, screen off or a different app should never extend a typing pause.
        if (!isChangingConfigurations) engine().audio.leftChallenge()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only the live alarm consumes Back. Silent practice and preview remain dismissible.
        onBackPressedDispatcher.addCallback(this) {
            if (engine().data.value.ringing.isEmpty() && engine().data.value.ready) {
                finishAndRemoveTask()
            } else {
                Toast.makeText(
                        this@RingActivity,
                        tr(
                            "Solve the challenge to stop the alarm",
                            "Resuelve el reto para apagar la alarma",
                        ),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
        }
        // Keep the startup window legible until the selected face is ready.
        val startup = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = startup, navigationBarStyle = startup)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        if (engine().options.read().keepScreenOn)
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        engine().load()
        setContent {
            BridgeTheme {
                val view by engine().data.collectAsStateWithLifecycle()
                val a = view.ringing.firstOrNull()
                if (a != null)
                    key(a.id) {
                        val engine = engine()
                        val options = engine.options.read()
                        val quiet by engine.audio.quiet.collectAsStateWithLifecycle()
                        var retry by remember { mutableStateOf(false) }
                        if (a.friend) FriendRing(this@RingActivity, a, view.ringing.size)
                        else
                            Challenge(
                                a.challenge(),
                                a.phrase,
                                time(a.fire),
                                view.ringing.size,
                                shared = a.shared,
                                typing = {
                                    if (options.quiet)
                                        engine.audio.typing(a.id, options.quietSeconds)
                                },
                                wrongAnswer = { engine.audio.resume() },
                                quiet = quiet,
                                face = options.face,
                                quietSeconds = options.quietSeconds,
                                footer = {
                                    if (
                                        !a.soundTest &&
                                            options.limit > a.snoozes &&
                                            options.minutes > 0 &&
                                            exact()
                                    ) {
                                        OutlinedButton(
                                            { engine.snooze(a.id) { retry = true } },
                                            Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                        ) {
                                            Text(
                                                (if (a.shared) tr("Snooze mine", "Posponer la mía")
                                                else tr("Snooze", "Posponer")) +
                                                    " · " +
                                                    options.minutes +
                                                    " min  (" +
                                                    (options.limit - a.snoozes) +
                                                    ")",
                                            )
                                        }
                                    }
                                    if (retry)
                                        Text(
                                            tr(
                                                "Could not snooze. Solve to stop.",
                                                "No se pudo posponer. Resuelve el reto.",
                                            ),
                                            color = colors.error,
                                        )
                                },
                            ) {
                                engine.audio.solved()
                                engine.complete(a.id)
                            }
                    }
                else if (view.ready) LaunchedEffect(Unit) { finishAndRemoveTask() }
            }
        }
    }
}

@Composable
fun Challenge(
    task: Task,
    phrase: String,
    time: String,
    count: Int = 0,
    shared: Boolean = false,
    typing: () -> Unit = {},
    wrongAnswer: () -> Unit = {},
    quiet: Boolean = false,
    face: AlarmFace = LocalContext.current.engine().options.read().face,
    quietSeconds: Int = 30,
    footer: @Composable () -> Unit = {},
    exit: () -> Unit = {},
    practiceGuide: @Composable () -> Unit = {},
    onSolved: () -> Unit,
) {
    val stages = rememberSaveable(task) { ArrayList(task.stages()) }
    var stage by rememberSaveable(task) { mutableIntStateOf(0) }
    key(stage) {
        val current = stages[stage]
        var fallback by rememberSaveable(current) { mutableStateOf(false) }
        var complete by remember { mutableStateOf(false) }
        fun finishStep() {
            if (complete) return
            complete = true
            if (stage + 1 < stages.size) stage++ else onSolved()
        }
        if (!fallback && current !in Task.basics) {
            AlarmScene(face, time, count) {
                if (count == 0) practiceGuide()
                Panel {
                    RingStatus(count, shared)
                    when (current) {
                        Task.MEMORY -> MemoryGame(typing, wrongAnswer, ::finishStep)
                        Task.PHOTO,
                        Task.QR -> CameraPuzzle(current, typing, ::finishStep)
                        else -> error("Unexpected nested challenge")
                    }
                    if (quiet)
                        Hint(
                            tr(
                                "Quiet while solving · up to $quietSeconds seconds",
                                "Silencio durante el reto · hasta $quietSeconds segundos",
                            ),
                        )
                    OutlinedButton({ fallback = true }, Modifier.fillMaxWidth()) {
                        Text(tr("Use math instead", "Cambiar a cálculo"))
                    }
                }
                ChallengeFooter(count, exit, footer)
            }
        } else
            Solve(
                if (fallback) Task.MATH else current,
                phrase,
                time,
                count,
                stage,
                stages.size,
                shared,
                exit,
                typing,
                wrongAnswer,
                quiet,
                face,
                quietSeconds,
                footer,
                if (fallback) ({}) else practiceGuide,
                ::finishStep,
            )
    }
}

@Composable
private fun Solve(
    task: Task,
    phrase: String,
    time: String,
    count: Int,
    stage: Int,
    total: Int,
    shared: Boolean,
    exit: () -> Unit,
    typing: () -> Unit,
    wrongAnswer: () -> Unit,
    quiet: Boolean,
    face: AlarmFace,
    quietSeconds: Int,
    footer: @Composable () -> Unit,
    practiceGuide: @Composable () -> Unit,
    onSolved: () -> Unit,
) {
    val puzzle =
        rememberSaveable(
            task,
            phrase,
            saver =
                androidx.compose.runtime.saveable.listSaver<Puzzle, String>(
                    save = { listOf(it.question, it.answer) },
                    restore = { Puzzle(it[0], it[1], task == Task.PHRASE) },
                ),
        ) {
            Challenges.create(task, phrase)
        }
    var answer by
        rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val input = answer.text
    var wrong by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    var answered by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    fun check(value: String = input) {
        if (answered) return
        if (puzzle.matches(value)) {
            answered = true
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            onSolved()
        } else {
            wrongAnswer()
            haptic.performHapticFeedback(HapticFeedbackType.Reject)
            if (task == Task.PHRASE) {
                answer = TextFieldValue(value, TextRange(firstDifference(value, puzzle.answer)))
                requester.requestFocus()
            } else answer = TextFieldValue()
            wrong = true
        }
    }
    AlarmScene(face, time, count) {
        if (count == 0 && stage == 0) practiceGuide()
        Panel {
            RingStatus(count, shared)
            if (total > 1)
                Text(
                    tr("Step ", "Paso ") + (stage + 1) + " / " + total,
                    color = colors.primary,
                )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Illustration(task.art, Modifier.size(54.dp))
                Hint(
                    when (task) {
                        Task.PHRASE -> tr("Type this phrase exactly", "Escribe esta frase tal cual")
                        Task.CODE -> tr("Copy this code", "Copia este código")
                        Task.MATH -> tr("Solve the calculation", "Resuelve la operación")
                        else -> error("Expected a text challenge")
                    },
                )
            }
            Text(
                puzzle.question,
                style = type.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                fontFamily = if (task == Task.CODE) FontFamily.Monospace else FontFamily.SansSerif,
            )
            val keyboard = LocalSoftwareKeyboardController.current
            LaunchedEffect(Unit) {
                if (input.isNotEmpty() && !answered) {
                    requester.requestFocus()
                    keyboard?.show()
                }
            }
            OutlinedTextField(
                answer,
                { next ->
                    if (next.text.length <= 100) {
                        if (next.text.isNotEmpty() && input.isEmpty()) typing()
                        if (next.text != input) wrong = false
                        answer = next
                        if (puzzle.matches(next.text)) check(next.text)
                    }
                },
                Modifier.fillMaxWidth().focusRequester(requester),
                singleLine = true,
                label = { Text(tr("Your answer", "Respuesta")) },
                isError = wrong,
                keyboardOptions =
                    KeyboardOptions(
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                        capitalization =
                            when {
                                task == Task.CODE -> KeyboardCapitalization.Characters
                                task == Task.PHRASE &&
                                    puzzle.answer.firstOrNull()?.isUpperCase() == true ->
                                    KeyboardCapitalization.Sentences
                                else -> KeyboardCapitalization.None
                            },
                        keyboardType =
                            when (task) {
                                Task.MATH -> KeyboardType.Number
                                Task.PHRASE -> KeyboardType.Text
                                else -> KeyboardType.Ascii
                            },
                    ),
                keyboardActions = KeyboardActions(onDone = { check() }),
            )
            if (quiet && !answered)
                Hint(
                    tr(
                        "Quiet while solving · up to $quietSeconds seconds",
                        "Silencio durante el reto · hasta $quietSeconds segundos",
                    ),
                )
            AnimatedVisibility(wrong) {
                Text(
                    if (task == Task.PHRASE)
                        tr(
                            "Check the letter at the cursor, including accents and spaces.",
                            "Revisa la letra junto al cursor, los acentos y los espacios.",
                        )
                    else
                        tr(
                            "Try again. Check each character.",
                            "Inténtalo de nuevo. Revisa cada carácter.",
                        ),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.error,
                )
            }
        }
        Action(
            if (stage + 1 < total) tr("Continue", "Continuar")
            else if (count == 0) tr("Check answer", "Comprobar")
            else if (shared) tr("Stop mine", "Detener la mía")
            else tr("Stop alarm", "Detener alarma"),
            Icons.Outlined.Done,
        ) {
            check()
        }
        ChallengeFooter(count, exit, footer)
    }
}

@Composable
private fun RingStatus(count: Int, shared: Boolean) {
    if (count > 0) {
        val failed by LocalContext.current.engine().delivery.failed.collectAsStateWithLifecycle()
        if (failed)
            Text(
                tr(
                    "Alarm audio couldn’t start. Check your backup sound in Settings.",
                    "Falló el audio de la alarma. Revisa el respaldo en Ajustes.",
                ),
                color = colors.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
    }
    if (shared)
        Hint(
            tr(
                "Group alarm · Only this phone will stop",
                "Alarma de grupo · Solo se detendrá este teléfono",
            ),
        )
}

@Composable
private fun ChallengeFooter(count: Int, exit: () -> Unit, footer: @Composable () -> Unit) {
    footer()
    if (count == 0)
        TextButton(exit, Modifier.fillMaxWidth()) {
            Text(tr("Exit practice", "Salir de la práctica"))
        }
}
