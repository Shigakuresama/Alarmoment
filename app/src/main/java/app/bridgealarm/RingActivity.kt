package app.bridgealarm

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class RingActivity : ComponentActivity() {
    companion object {
        /** Elapsed-realtime of the last time a challenge became visible. */
        @Volatile var resumedAt = 0L

        /** Elapsed-realtime when the challenge got its window. 0 when Android restored it. */
        @Volatile var openedAt = 0L

        /** Whether the challenge is in front now, so it may open Spotify for its alarm. */
        @Volatile var front = false

        @Volatile private var activeRef: java.lang.ref.WeakReference<RingActivity>? = null

        /** The visible challenge window, so launching Spotify carries its foreground activity token. */
        internal fun active(): RingActivity? =
            activeRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

        /** Elapsed-realtime of the last resume caused by the assisted over-apps start. */
        @Volatile var assistResumedAt = 0L

        const val ASSISTED = "assisted"

        /** Elapsed-realtime until which leaving the challenge is on purpose, such as the dialer. */
        @Volatile var leaveAllowedUntil = 0L

        /** Whether that ends as soon as the challenge is back. */
        private var leaveOnce = false

        private val leaveHandler by lazy {
            android.os.Handler(android.os.Looper.getMainLooper())
        }
        private var leaveRecheck: Runnable? = null

        fun cancelLeaveRecheck() {
            leaveRecheck?.let { leaveHandler.removeCallbacks(it) }
            leaveRecheck = null
        }

        fun restoreLeave(previousUntil: Long) {
            leaveAllowedUntil = previousUntil
            if (previousUntil <= android.os.SystemClock.elapsedRealtime()) cancelLeaveRecheck()
        }

        fun allowLeave(context: Context? = null, ms: Long = 60_000L, once: Boolean = false) {
            leaveAllowedUntil = android.os.SystemClock.elapsedRealtime() + ms
            leaveOnce = once
            cancelLeaveRecheck()
            val appCtx = context?.applicationContext ?: return
            val task = Runnable {
                leaveRecheck = null
                if (
                    AccountabilityLock.isStrictLockActive(appCtx) &&
                        !appCtx.engine().delivery.showing &&
                        android.os.SystemClock.elapsedRealtime() >= leaveAllowedUntil
                )
                    AlarmDisplay.reopenStrictLock(appCtx)
            }
            leaveRecheck = task
            leaveHandler.postDelayed(task, ms + 100L)
        }

        /** Every alarm entry point resumes the same single-task challenge and its typed answer. */
        fun intent(context: Context, direct: Boolean) =
            Intent(context, RingActivity::class.java)
                .putExtra("direct", direct)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    override fun attachBaseContext(base: android.content.Context) =
        super.attachBaseContext(AppLocale.wrap(base))

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Reusing the challenge preserves typed input. Its latest entry point owns the alert.
        setIntent(intent)
    }

    override fun onPostResume() {
        super.onPostResume()
        front = true
        activeRef = java.lang.ref.WeakReference(this)
        resumedAt = android.os.SystemClock.elapsedRealtime()
        // Consumed once, so a later return to the challenge is never credited to the assist.
        if (intent.getBooleanExtra(ASSISTED, false)) {
            assistResumedAt = resumedAt
            intent.removeExtra(ASSISTED)
        }
        if (intent.getBooleanExtra("direct", false)) engine().delivery.showControls(true)
        if (leaveOnce) leaveAllowedUntil = 0L
        leaveOnce = false
        // Back from Settings: access turned off during a strict lock counts as cheating.
        cancelLeaveRecheck()
        if (AccountabilityLock.isStrictLockActive(this)) {
            AccountabilityLock.noteBattery(this)
            CheatDetector.check(this)
            DeviceOwnerLock.engage(this)
        } else {
            DeviceOwnerLock.restoreAlarmOnly(this)
        }
        // A swipe always restores the system controls. Leave them visible for touch exploration.
        if (!getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled) {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    override fun onPause() {
        front = false
        if (activeRef?.get() === this) activeRef = null
        super.onPause()
    }

    override fun onStop() {
        engine().delivery.showControls(false)
        // Home, screen off or a different app should never extend a typing pause.
        if (!isChangingConfigurations) engine().audio.leftChallenge()
        // A strict lock brings the challenge back over Home or another app. Never over a call,
        // the lock screen, or the dialer the person opened from the check-in.
        if (
            !isChangingConfigurations &&
                !isFinishing &&
                AccountabilityLock.isStrictLockActive(this) &&
                android.os.SystemClock.elapsedRealtime() >= leaveAllowedUntil
        )
            AlarmDisplay.reopenStrictLock(this)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openedAt = android.os.SystemClock.elapsedRealtime()
        // Only the live alarm consumes Back. Silent practice and preview remain dismissible.
        var solved: Alarm? = null
        fun closeIfIdle() {
            val view = engine().data.value
            if (view.ringWindowMayClose) {
                DeviceOwnerLock.release(this@RingActivity, this@RingActivity)
                solved?.let { runCatching { afterSolved(this@RingActivity, it, view) } }
                solved = null
                finishAndRemoveTask()
            }
            else if (view.ringing.isNotEmpty()) {
                Toast.makeText(
                        this@RingActivity,
                        if (!view.ringing.first().task.isChallenge) tr("Use Stop to dismiss", "Usa Detener para apagar") else tr(
                            "Solve the challenge to stop the alarm",
                            "Resuelve el reto para apagar la alarma",
                        ),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
        }
        onBackPressedDispatcher.addCallback(this) { closeIfIdle() }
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
                        if (solved?.id != a.id) solved = null
                        // Keep battery readings fresh for both personal and friend strict alarms so
                        // a flat battery is never mistaken for a deliberate restart.
                        if (a.strictAccountability)
                            LaunchedEffect(a.id) {
                                while (true) {
                                    AccountabilityLock.noteBattery(this@RingActivity)
                                    kotlinx.coroutines.delay(30_000L)
                                }
                            }
                        // Android may close this hidden window; keep the challenge for its next one.
                        RingDraft(
                            "${a.id}@${a.fire}",
                            live = { engine().data.value.ringing.any { it.id == a.id } },
                        ) {
                            val engine = engine()
                            val options = engine.options.read()
                            val pause by engine.audio.pause.collectAsStateWithLifecycle()
                            val locked = phoneLocked()
                            val phrase = remember(a.fire) { engine.phraseFor(a) }
                            if (a.friend) FriendRing(this@RingActivity, a, view.ringing.size)
                            else
                                Challenge(
                                    a.challenge(),
                                    phrase,
                                    time(a.fire),
                                    view.ringing.size,
                                    name = a.nameOnScreen(locked, options.nameWhenLocked, view.sources),
                                    shared = a.shared,
                                    repeating = a.repeats,
                                    interact = { if (options.quiet) engine.audio.interact(a.id, a.task) },
                                    quiet = (pause?.alarmId == a.id).takeIf { options.quiet },
                                    scene =
                                        engine.options.scene(
                                            view.category(a)?.id.orEmpty(),
                                            options.face,
                                        ),
                                    // Strict accountability has no snooze.
                                    footer = {
                                        if (a.repeats) {
                                            val next = a.nextRing(maxOf(System.currentTimeMillis(), a.fire), engine.options.hourlyWindow())
                                            Text(tr("Stop this ring", "Detener esta alarma") + (next?.let {
                                                tr(" · Next: ", " · Siguiente: ") + nextLabel(it, time(it))
                                            } ?: tr(" · Last ring", " · Última alarma")))
                                        }
                                        if (!a.strictAccountability) SnoozeAction(a, options)
                                    },
                                ) {
                                    RingDrafts.clear()
                                    engine.audio.solved(a.id)
                                    solved = a.takeIf { view.ringing.size == 1 && (!it.manual || it.after.isNotEmpty()) }
                                    engine.complete(a.id)
                                }
                        }
                    }
                else if (view.ready) LaunchedEffect(Unit) { closeIfIdle() }
                else
                    RingStartup(
                        failed = view.error.isNotBlank(),
                        retry = { engine().load() },
                        close = ::closeIfIdle,
                    )
            }
        }
    }
}

@Composable
internal fun Challenge(
    task: Task,
    phrase: String,
    time: String,
    count: Int = 0,
    shared: Boolean = false,
    interact: () -> Unit = {},
    quiet: Boolean? = null,
    scene: RingScene = LocalContext.current.engine().options.scene(),
    footer: @Composable () -> Unit = {},
    exit: () -> Unit = {},
    practiceGuide: @Composable () -> Unit = {},
    repeating: Boolean = false,
    name: String? = null,
    onSolved: () -> Unit,
) {
    val stages = rememberSaveable(task) { ArrayList(task.stages()) }
    var stage by rememberSaveable(task) { mutableIntStateOf(0) }
    // Switching challenge or falling back to math keeps the user's motion choice.
    val pause = rememberScenePause(scene)
    key(stage) {
        val current = stages[stage]
        var fallback by rememberSaveable(current) { mutableStateOf(false) }
        var complete by remember { mutableStateOf(false) }
        fun finishStep() {
            if (complete) return
            complete = true
            if (stage + 1 < stages.size) stage++ else onSolved()
        }
        val route = when {
            current == Task.SIMPLE -> RingRoute.SIMPLE_DISMISS
            current.supportsMathFallback && !fallback -> RingRoute.INTERACTIVE_PUZZLE
            else -> RingRoute.TEXT_PUZZLE
        }
        if (route == RingRoute.SIMPLE_DISMISS) {
            AlarmScene(scene, time, count, pause, name) {
                if (count == 0) practiceGuide()
                Panel {
                    RingStatus(count, shared)
                    val stop = if (repeating) tr("Stop this ring", "Detener esta alarma") else tr("Stop", "Detener")
                    // Semantics click is independent of touch gestures for TalkBack and switches.
                    Surface(
                        Modifier.fillMaxWidth()
                            .focusable()
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyUp && event.key in setOf(
                                        Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter,
                                    )
                                ) {
                                    finishStep()
                                    true
                                } else false
                            }
                            .semantics(mergeDescendants = true) {
                                role = Role.Button
                                onClick(stop) { finishStep(); true }
                            }
                            .pointerInput(Unit) {
                                detectTapGestures(onLongPress = { finishStep() })
                            },
                        shape = Shell,
                        color = colors.primary,
                    ) {
                        Text(
                            tr("Hold · ", "Mantén pulsado · ") + stop,
                            Modifier.padding(24.dp),
                            color = colors.onPrimary,
                        )
                    }
                }
                Spacer(Modifier.height(32.dp))
                ChallengeFooter(count, exit, footer)
            }
        } else if (route == RingRoute.INTERACTIVE_PUZZLE) {
            AlarmScene(scene, time, count, pause, name) {
                if (count == 0) practiceGuide()
                Panel {
                    RingStatus(count, shared)
                    when (current) {
                        Task.MEMORY -> MemoryGame(interact, ::finishStep)
                        Task.PHOTO,
                        Task.QR -> CameraPuzzle(current, interact, ::finishStep)
                        else -> error("Unexpected nested challenge")
                    }
                    if (count > 0 && quiet != null) SoundStatus(quiet)
                    SoftButton({ fallback = true }, Modifier.fillMaxWidth()) {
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
                interact,
                quiet,
                scene,
                pause,
                name,
                footer,
                if (fallback) ({}) else practiceGuide,
                ::finishStep,
            )
    }
}

private val largeChallengeText: Boolean
    @Composable get() = LocalDensity.current.fontScale > 1.35f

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
    interact: () -> Unit,
    quiet: Boolean?,
    scene: RingScene,
    pause: MutableState<Boolean>,
    name: String?,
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
            haptic.performHapticFeedback(HapticFeedbackType.Reject)
            if (task == Task.PHRASE) {
                answer = TextFieldValue(value, TextRange(firstDifference(value, puzzle.answer)))
                requester.requestFocus()
            } else answer = TextFieldValue()
            wrong = true
        }
    }
    val submitLabel =
        when {
            stage + 1 < total -> tr("Continue", "Continuar")
            count == 0 -> tr("Check answer", "Comprobar")
            shared -> tr("Stop mine", "Detener la mía")
            else -> tr("Stop alarm", "Detener alarma")
        }
    val soundPaused = quiet.takeIf { count > 0 }
    val step = if (total > 1) tr("Step ", "Paso ") + (stage + 1) + " / " + total else null
    val largeText = largeChallengeText
    AlarmScene(
        scene,
        time,
        count,
        pause,
        // Many calendars ask for the title itself. Don't say it twice.
        name.takeUnless { task == Task.PHRASE && it != null && TypedPhrase.text(it) == puzzle.question },
        typingPrompt = { height ->
            // Keeping the question outside the focused column lets long phrases scroll
            // independently of the cursor and the on-screen keyboard.
            Panel(compactHeight = height) {
                val caption = if (largeText) null else sceneCaption(time, count)
                TypingPrompt(task, step ?: caption, compact = true)
                Question(
                    task,
                    puzzle,
                    input,
                    if (largeText) type.titleMedium.copy(lineHeight = 19.sp) else type.titleLarge,
                )
            }
        },
    ) { typingHeight ->
        val promptBeside = typingHeight != null
        if (count == 0 && stage == 0) practiceGuide()
        Panel(compactHeight = typingHeight) {
            RingStatus(count, shared, compact = promptBeside)
            if (!promptBeside) {
                if (step != null) Text(step, color = colors.primary)
                TypingPrompt(task)
                Question(task, puzzle, input, type.headlineMedium)
            } else if (soundPaused != null) SoundStatus(soundPaused, largeText)
            val keyboard = LocalSoftwareKeyboardController.current
            // Restoring a partly typed answer refocuses the field without a tap. Only the
            // person's own tap or keystroke may quiet the alarm.
            var restoring by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                if (input.isNotEmpty() && !answered) {
                    restoring = true
                    requester.requestFocus()
                    keyboard?.show()
                }
            }
            // A tap on a field that already has focus changes no focus, so watch the press.
            val taps = remember { MutableInteractionSource() }
            val onTap by rememberUpdatedState { if (!answered) interact() }
            LaunchedEffect(taps) {
                taps.interactions.collect { if (it is PressInteraction.Press) onTap() }
            }
            OutlinedTextField(
                answer,
                { next ->
                    if (next.text.length <= maxOf(100, puzzle.answer.length + 10)) {
                        if (next.text != input && !answered) {
                            interact()
                            wrong = false
                        }
                        answer = next
                        if (puzzle.matches(next.text)) check(next.text)
                    }
                },
                Modifier.fillMaxWidth().focusRequester(requester).onFocusChanged {
                    // Quiet the alarm as soon as the person taps into the answer box.
                    if (it.isFocused && !answered) {
                        if (restoring) restoring = false else interact()
                    }
                },
                singleLine = true,
                interactionSource = taps,
                label = { Text(tr("Your answer", "Respuesta")) },
                isError = wrong,
                trailingIcon =
                    if (promptBeside) {
                        {
                            FilledTonalIconButton({ check() }) {
                                Icon(Icons.Outlined.Done, submitLabel)
                            }
                        }
                    } else null,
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
            if (!promptBeside && soundPaused != null) SoundStatus(soundPaused)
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
        if (!promptBeside) Action(submitLabel, Icons.Outlined.Done) { check() }
        ChallengeFooter(count, exit, footer)
    }
}

@Composable
private fun Question(task: Task, puzzle: Puzzle, typed: String, style: TextStyle) {
    val tones = letterColors(colors.surface)
    Text(
        // Text to copy lights up as it is typed. A calculation must never hint at its answer.
        if (task == Task.MATH) AnnotatedString(puzzle.question)
        else remember(puzzle, typed, tones) { markedText(typed, puzzle.question, tones) },
        modifier =
            if (task == Task.CODE)
                Modifier.semantics {
                    contentDescription = puzzle.question.toCharArray().joinToString(" ")
                }
            else Modifier,
        style = style,
        fontWeight = FontWeight.SemiBold,
        fontFamily = if (task == Task.CODE) FontFamily.Monospace else AlarmomentFont,
    )
}

@Composable
private fun TypingPrompt(task: Task, caption: String? = null, compact: Boolean = false) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Illustration(task.art, Modifier.size(if (compact) 42.dp else 54.dp))
        Column {
            if (caption != null)
                Text(caption, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
            val concise = compact && largeChallengeText
            Hint(
                when (task) {
                    Task.PHRASE ->
                        if (concise) tr("Copy the phrase", "Copia la frase")
                        else tr("Type this phrase exactly", "Escribe esta frase tal cual")
                    Task.CODE -> tr("Copy this code", "Copia este código")
                    Task.MATH ->
                        if (concise) tr("Solve it", "Calcula")
                        else tr("Solve the calculation", "Resuelve la operación")
                    else -> error("Expected a text challenge")
                },
            )
        }
    }
}

@Composable
internal fun SoundStatus(paused: Boolean, short: Boolean = false) {
    val activeLabel = tr("Alarm active", "Alarma activa")
    val pauseLabel =
        if (short) tr("Sound paused", "Sonido en pausa")
        else tr("Sound paused while answering", "Sonido en pausa durante el reto")
    val tint by
        animateColorAsState(
            if (paused) colors.primary else colors.onSurfaceVariant,
            label = "Challenge sound",
        )
    val style = type.bodyMedium
    // The icon belongs to the first line, also while the shorter label leaves the second one empty.
    val line = with(LocalDensity.current) { style.lineHeight.toDp() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.heightIn(min = line), contentAlignment = Alignment.Center) {
            Crossfade(paused, Modifier.size(18.dp), label = "Challenge sound icon") { quiet ->
                Icon(
                    if (quiet) Icons.AutoMirrored.Outlined.VolumeOff
                    else Icons.AutoMirrored.Outlined.VolumeUp,
                    contentDescription = null,
                    tint = tint,
                )
            }
        }
        // Reserve the taller translation at this width and font scale. Only the current
        // status reaches accessibility services and neither state moves the controls.
        BoxWithConstraints(Modifier.weight(1f)) {
            val measure = rememberTextMeasurer()
            val lines =
                maxOf(
                    measure.measure(activeLabel, style, constraints = constraints).lineCount,
                    measure.measure(pauseLabel, style, constraints = constraints).lineCount,
                )
            Text(
                if (paused) pauseLabel else activeLabel,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = style,
                color = tint,
                minLines = lines,
            )
        }
    }
}

@Composable
private fun RingStatus(count: Int, shared: Boolean, compact: Boolean = false) {
    if (count > 0) {
        val engine = LocalContext.current.engine()
        val spotify by engine.spotify.status.collectAsStateWithLifecycle()
        if (!compact) spotify?.let { SpotifyStatus(it) }
        val failed by engine.delivery.failed.collectAsStateWithLifecycle()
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

/** Spotify can take a few seconds. This line stays until the end, so no button below it moves. */
@Composable
private fun SpotifyStatus(status: SpotifyWatch.Status) {
    Text(
        when (status) {
            SpotifyWatch.Status.STARTING -> tr("Opening Spotify…", "Abriendo Spotify…")
            SpotifyWatch.Status.MUSIC -> tr("Sound: Spotify", "Sonido: Spotify")
            SpotifyWatch.Status.BACKUP ->
                tr("Spotify is silent · Backup sound", "Spotify no suena · Sonido de respaldo")
        },
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = type.bodyMedium,
        color = colors.onSurfaceVariant,
    )
}

@Composable
private fun ChallengeFooter(count: Int, exit: () -> Unit, footer: @Composable () -> Unit) {
    footer()
    if (count == 0)
        PlainButton(exit, Modifier.fillMaxWidth()) {
            Text(tr("Exit practice", "Salir de la práctica"))
        }
}

private enum class RingRoute { TEXT_PUZZLE, INTERACTIVE_PUZZLE, SIMPLE_DISMISS }
