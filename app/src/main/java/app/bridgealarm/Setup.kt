package app.bridgealarm

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat

@Composable
internal fun Setup(
    a: MainActivity,
    data: ViewData,
    status: DeviceStatus,
    start: SetupStep,
    origin: Destination,
    add: () -> Unit,
    exit: (Destination?) -> Unit,
) {
    var history by rememberSaveable { mutableStateOf(listOf(start)) }
    val step = history.last()
    val back: () -> Unit = {
        if (history.size == 1) exit(null) else history = history.dropLast(1)
    }
    val next: () -> Unit = {
        // Only the active page can advance while the old page animates away.
        if (history.last() == step) {
            if (step == SetupStep.CALENDAR) exit(Destination.CALENDARS)
            else history = history + step.next(status)
        }
    }
    BackHandler(onBack = back)
    val dark = step != SetupStep.SOUND
    val view = LocalView.current
    DisposableEffect(a, view, dark) {
        val bars = WindowCompat.getInsetsController(a.window, view)
        val top = bars.isAppearanceLightStatusBars
        val bottom = bars.isAppearanceLightNavigationBars
        if (dark) {
            bars.isAppearanceLightStatusBars = false
            bars.isAppearanceLightNavigationBars = false
        }
        onDispose {
            bars.isAppearanceLightStatusBars = top
            bars.isAppearanceLightNavigationBars = bottom
        }
    }
    val background by
        animateColorAsState(
            if (dark) Ink else colors.background,
            tween(250),
            label = "Setup background",
        )
    CompositionLocalProvider(LocalContentColor provides colors.onBackground) {
        Box(
            Modifier.fillMaxSize().drawBehind { drawRect(background) }.safeDrawingPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
                if (step != SetupStep.WELCOME) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val ink = if (dark) Lavender else colors.primary
                        IconButton(back) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                tr("Back", "Atrás"),
                                tint = ink,
                            )
                        }
                        val progress by
                            animateFloatAsState(
                                step.ordinal.coerceAtMost(SetupStep.SOUND.ordinal) /
                                    SetupStep.SOUND.ordinal.toFloat(),
                                tween(350),
                                label = "Setup progress",
                            )
                        LinearProgressIndicator(
                            progress = { progress },
                            Modifier.weight(1f).padding(horizontal = 14.dp),
                            color = if (dark) Peach else colors.primary,
                            trackColor = ink.copy(alpha = .2f),
                        )
                        IconButton({ exit(null) }) {
                            Icon(
                                Icons.Outlined.Close,
                                tr("Exit setup", "Salir de configuración"),
                                tint = ink,
                            )
                        }
                    }
                }
                AnimatedContent(
                    step,
                    Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        val sign = if (targetState > initialState) 1 else -1
                        (fadeIn(tween(215, 55)) +
                            slideInHorizontally(tween(290)) { sign * it / 7 }) togetherWith
                            (fadeOut(tween(110)) +
                                slideOutHorizontally(tween(150)) { -sign * it / 10 })
                    },
                    label = "Setup step",
                ) { current ->
                    when (current) {
                        SetupStep.WELCOME -> Welcome(a, next) { exit(null) }
                        SetupStep.OVER_APPS -> OverAppsPage(a, status, next)
                        SetupStep.SOUND ->
                            SetupCheck(
                                a,
                                data,
                                status,
                                origin,
                                {
                                    val missing = SetupStep.outstanding(status)
                                    if (missing.isNotEmpty())
                                        history = listOf(SetupStep.WELCOME, missing.first())
                                },
                                add,
                                {
                                    if (status.calendar) exit(Destination.CALENDARS)
                                    else history = history + SetupStep.CALENDAR
                                },
                                exit,
                            )
                        else ->
                            PermissionPage(
                                a,
                                current,
                                status,
                                active = step == current,
                                advance = next,
                                back = back,
                            )
                    }
                }
            }
        }
    }
}

@Composable
private fun Welcome(a: MainActivity, start: () -> Unit, skip: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val separateLinks = maxWidth.value / LocalDensity.current.fontScale < 280f
        // Keep setup and skip in view. On a short landscape screen the full page scrolls.
        val height = maxHeight
        val short = height < 420.dp
        Column(
            if (short) Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            else Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            WelcomeStory(if (short) Modifier.fillMaxWidth() else Modifier.weight(1f))
            val actions =
                if (short) Modifier
                else Modifier.heightIn(max = height * .57f).verticalScroll(rememberScrollState())
            Column(
                actions.padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GuideAction(tr("Set up alarms", "Configurar alarmas"), start)
                if (separateLinks) {
                    GuideLink(tr("Skip for now", "Ahora no"), skip)
                    Privacy(a) { label, show -> GuideLink(label, show) }
                } else
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { GuideLink(tr("Skip for now", "Ahora no"), skip) }
                        Box(Modifier.weight(1f)) {
                            Privacy(a) { label, show -> GuideLink(label, show) }
                        }
                    }
            }
        }
    }
}

@Composable
private fun PermissionPage(
    a: MainActivity,
    step: SetupStep,
    status: DeviceStatus,
    active: Boolean,
    advance: () -> Unit,
    back: () -> Unit,
) {
    val granted = step.ready(status)
    var requestedAt by rememberSaveable(step) { mutableIntStateOf(-1) }
    var previousAction by rememberSaveable(step) { mutableStateOf("") }
    val requested = requestedAt != -1
    LaunchedEffect(granted, active, requested) {
        if (active && granted && requested) {
            requestedAt = -1
            advance()
        }
    }
    val access = step.access(status)
    val optional = step == SetupStep.CALENDAR
    val blocked = requested && a.tick != requestedAt && !granted && previousAction == access.action
    // ask() records the request before launching Android's dialog. Do not interpret
    // that pending request as a permanent denial until a result or resume arrives.
    val openSettings =
        remember(a, a.tick, step, granted) {
            when {
                optional -> a.needsSettings(android.Manifest.permission.READ_CALENDAR)
                step == SetupStep.ALERTS &&
                    !status.notifications &&
                    android.os.Build.VERSION.SDK_INT >= 33 ->
                    a.needsSettings(android.Manifest.permission.POST_NOTIFICATIONS)
                else -> false
            }
        }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight
        val compact = LocalDensity.current.fontScale > 1.35f || height < 570.dp
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = height)
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .semantics { paneTitle = access.heading },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            if (height >= 460.dp) {
                SetupIllustration(
                    step,
                    Modifier.size(if (compact) 82.dp else (height * .29f).coerceIn(110.dp, 200.dp)),
                )
                Spacer(Modifier.height(if (compact) 10.dp else 24.dp))
            }
            Text(
                if (optional) tr("Optional", "Opcional")
                else tr("Alarm setup", "Configurar alarmas"),
                color = Peach,
                style = type.labelLarge,
            )
            Spacer(Modifier.height(9.dp))
            Text(
                access.heading,
                Modifier.semantics { heading() },
                style = type.headlineLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                letterSpacing = (-.03).em,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                if (granted) tr("Access is on.", "Acceso activado.") else access.explanation,
                Modifier.padding(horizontal = 7.dp),
                style = type.bodyLarge,
                textAlign = TextAlign.Center,
                color = Lavender,
            )
            if (blocked || (openSettings && !granted)) {
                Spacer(Modifier.height(18.dp))
                Text(
                    when {
                        openSettings && step == SetupStep.ALERTS ->
                            tr(
                                "Still off. Open Notifications in the app settings to change this.",
                                "Sigue desactivado. Puedes cambiarlo en Notificaciones, en los ajustes de la app.",
                            )
                        openSettings ->
                            tr(
                                "Still off. Open Permissions in the app settings to change this.",
                                "Sigue desactivado. Puedes cambiarlo en Permisos, en los ajustes de la app.",
                            )
                        optional ->
                            tr(
                                "Access is off. Go back to set a personal alarm.",
                                "Acceso desactivado. Vuelve para crear una alarma personal.",
                            )
                        else ->
                            tr(
                                "Still off. You can skip this step and return in Settings.",
                                "Sigue desactivado. Puedes omitir este paso y volver desde Ajustes.",
                            )
                    },
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = Peach,
                    style = type.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(28.dp))
            Spacer(Modifier.weight(1.4f))
            if (granted) GuideAction(tr("Continue", "Continuar"), advance)
            else {
                GuideAction(
                    if (openSettings) tr("Open app settings", "Abrir ajustes de la app")
                    else access.action,
                ) {
                    requestedAt = a.tick
                    previousAction = access.action
                    access.request(a)
                }
                Spacer(Modifier.height(6.dp))
                if (optional) GuideLink(tr("Go back", "Volver"), back)
                else GuideLink(tr("Skip this step", "Omitir este paso"), advance)
            }
        }
    }
}

@Composable
internal fun GuideAction(label: String, click: () -> Unit) {
    Button(
        click,
        Modifier.fillMaxWidth().heightIn(min = 58.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Peach, contentColor = Ink),
        shape = RoundedCornerShape(19.dp),
    ) {
        Text(
            label,
            Modifier.weight(1f, fill = false),
            style = type.titleMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.width(12.dp))
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null)
    }
}

@Composable
internal fun GuideLink(label: String, click: () -> Unit) {
    TextButton(click, Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
        Text(
            label,
            Modifier.fillMaxWidth(),
            color = Lavender,
            style = type.titleSmall,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SetupCheck(
    a: MainActivity,
    data: ViewData,
    status: DeviceStatus,
    origin: Destination,
    review: () -> Unit,
    add: () -> Unit,
    calendar: () -> Unit,
    exit: (Destination?) -> Unit,
) {
    val missing = SetupStep.outstanding(status)
    // Opened from Settings, every control is already visible. During the first setup, only what
    // still needs attention comes before the sound test and the first alarm.
    val everything = origin == Destination.SETTINGS
    var reviewing by rememberSaveable { mutableStateOf(false) }
    val testRow = data.alarms.any { it.soundTest }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Heading(
            tr("Your alarm setup", "Tu configuración"),
            tr(
                "You can run these checks again in Settings → Alarm setup.",
                "Puedes repetir estas pruebas en Ajustes → Configurar alarmas.",
            ),
        )
        if (everything || missing.isNotEmpty()) AccessChecks(status, missing, review)
        if (everything) {
            AlarmDisplaySettings(a, status)
            QuietHours(a)
            if (!soundTestWarnsVolume(data, status)) VolumeWarning(a, status)
        } else {
            val sound = a.alarmLevel.state
            SoundReadiness.evaluate(sound)
                // The sound test already shows this one with its own button.
                .filterNot { it == SoundRisk.ALARM_VOLUME && soundTestWarnsVolume(data, status) }
                .forEach { risk -> key(risk) { SoundRiskItem(a, risk, sound) } }
        }
        if (status.exact || testRow) SoundTest(a, data, status)
        when {
            origin == Destination.GROUPS ->
                Action(tr("Back to groups", "Volver a grupos")) { exit(null) }
            everything -> Action(tr("Back to settings", "Volver a ajustes")) { exit(null) }
            else -> {
                if (!testRow) FirstAlarm(add, calendar)
                TextButton({ exit(Destination.ALARMS) }, Modifier.fillMaxWidth()) {
                    Text(tr("Go to alarms", "Ver alarmas"))
                }
            }
        }
        if (!everything) {
            val state = if (reviewing) tr("Expanded", "Abierta") else tr("Collapsed", "Cerrada")
            OutlinedButton(
                { reviewing = !reviewing },
                Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
                    stateDescription = state
                },
            ) {
                Text(tr("Review settings", "Revisar ajustes"), Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                Icon(if (reviewing) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            AnimatedVisibility(reviewing) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (missing.isEmpty()) AccessChecks(status, missing, review)
                    AlarmDisplaySettings(a, status)
                    QuietHours(a)
                }
            }
        }
    }
}

/** What Android allows today, and the way back to anything that was skipped. */
@Composable
private fun AccessChecks(status: DeviceStatus, missing: List<SetupStep>, review: () -> Unit) {
    Panel {
        CheckLine(tr("Exact alarms", "Alarmas exactas"), status.exact)
        CheckLine(
            tr("Notifications and backup sound", "Avisos y sonido de respaldo"),
            SetupStep.ALERTS.ready(status),
        )
        CheckLine(tr("Lock screen", "Pantalla bloqueada"), status.canShowAlarmScreen)
        if (missing.isNotEmpty()) {
            Hint(
                if (!status.exact)
                    tr(
                        "Alarms can’t be scheduled until you allow exact alarms.",
                        "Las alarmas no se programarán hasta que permitas las alarmas exactas.",
                    )
                else
                    tr(
                        "Some alerts may be unavailable.",
                        "Algunos avisos podrían no estar disponibles.",
                    ),
            )
            OutlinedButton(review, Modifier.fillMaxWidth()) {
                Text(tr("Review skipped steps", "Revisar pasos omitidos"))
            }
        }
    }
}
