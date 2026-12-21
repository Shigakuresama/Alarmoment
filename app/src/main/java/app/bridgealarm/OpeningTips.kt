package app.bridgealarm

import android.content.SharedPreferences
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.edit

/** Coarse visit count and two local timestamps. Never part of a backup or a request. */
internal class TipStore(private val prefs: SharedPreferences) {
    var enabled by mutableStateOf(prefs.getBoolean("tips.enabled", true))
        private set

    fun enable(value: Boolean) {
        enabled = value
        prefs.edit {
            putBoolean("tips.enabled", value)
            if (!value) remove("tips.visits")
        }
    }

    fun read() =
        TipCadence(
            prefs.getInt("tips.visits", 0).coerceIn(0, 3),
            prefs.getLong("tips.visit", 0L).coerceAtLeast(0),
            prefs.getLong("tips.shown", 0L).coerceAtLeast(0),
            prefs.getInt("tips.next", 0).coerceIn(OpeningTip.entries.indices),
        )

    fun save(value: TipCadence) {
        prefs.edit {
            putInt("tips.visits", value.visits)
            putLong("tips.visit", value.lastVisit)
            putLong("tips.shown", value.lastShown)
            putInt("tips.next", value.next)
        }
    }

    fun visit(now: Long): OpeningTip? {
        if (!enabled) return null
        val last = read()
        val updated = last.visit(now)
        if (updated != last) save(updated)
        return last.offered(updated)
    }
}

@Composable
internal fun TipSetting(tips: TipStore) {
    Panel {
        Toggle(tr("Occasional tips", "Consejos ocasionales"), tips.enabled, tips::enable)
        Hint(
            tr(
                "See a tip when opening the app, at most once a week.",
                "Al abrir la app, puedes recibir un consejo como máximo una vez por semana.",
            ),
        )
    }
}

@Composable
internal fun OpeningTips(
    a: MainActivity,
    view: ViewData,
    phone: DeviceStatus,
    homeVisible: Boolean,
    open: (Destination) -> Unit,
) {
    var showing by rememberSaveable { mutableStateOf<OpeningTip?>(null) }
    if (!a.tipLaunch && showing == null) return
    val tips = a.tips
    val allowed =
        homeVisible &&
            tips.enabled &&
            phone.exact &&
            phone.canShowAlarmScreen &&
            !phone.muted &&
            !phone.totalSilence &&
            view.freeForTip(a.wallTime)
    LaunchedEffect(a.tipLaunch, view.ready) {
        if (!a.tipLaunch || !view.ready) return@LaunchedEffect
        a.tipLaunch = false
        val prefs = a.engine().prefs
        if (
            allowed &&
                showing == null &&
                prefs.getBoolean(SETUP_DONE, false) &&
                prefs.getBoolean(Destination.ALARMS.lesson().key, false)
        ) {
            showing = tips.visit(System.currentTimeMillis())
        }
    }
    val tip = showing ?: return
    if (!allowed) {
        // Never reappear once an alert, an editor or another destination takes priority.
        if (view.ready) SideEffect { showing = null }
        return
    }
    SuggestionDialog(
        tip,
        onOpen = {
            showing = null
            open(tip.page)
        },
        onDismiss = { showing = null },
        onDisable = {
            showing = null
            tips.enable(false)
        },
    )
}

private val OpeningTip.title
    get() =
        when (this) {
            OpeningTip.PRACTICE -> tr("Try a challenge tonight", "Prueba tu reto antes de dormir")
            OpeningTip.GRADUAL -> tr("Wake up gently", "Despierta poco a poco")
            OpeningTip.BUBBLE -> tr("A quiet reminder", "Un recordatorio sin sonido")
            OpeningTip.ASSISTANT -> tr("Say it in one line", "Escribe tu alarma en una frase")
            OpeningTip.BACKGROUND -> tr("Choose your morning view", "Elige el fondo de tu alarma")
        }

private val OpeningTip.description
    get() =
        when (this) {
            OpeningTip.PRACTICE ->
                tr(
                    "Practice a challenge in silence. Your scheduled alarms stay just as they are.",
                    "Ensaya en silencio. Las alarmas que programaste se quedan como están.",
                )
            OpeningTip.GRADUAL ->
                tr(
                    "Start at 1% and let the sound build up to your phone’s alarm volume.",
                    "Empieza al 1 % y deja que el sonido suba hasta el volumen de alarma del teléfono.",
                )
            OpeningTip.BUBBLE ->
                tr(
                    "Put a short message on screen to remind you to stretch or take a break.",
                    "Muestra un mensaje breve en pantalla para recordar que es hora de estirarte o descansar.",
                )
            OpeningTip.ASSISTANT ->
                tr(
                    "Try “Weekdays at 7 am with math”. Review the time and challenge before saving.",
                    "Prueba «De lunes a viernes a las 7 con cálculo». Revisa la hora y el reto antes de guardar.",
                )
            OpeningTip.BACKGROUND ->
                tr(
                    "Try a different background for each category. Your photos and GIFs stay on this device.",
                    "Prueba un fondo distinto por categoría. Tus fotos y GIF se quedan en este teléfono.",
                )
        }

@Composable
private fun SuggestionDialog(
    tip: OpeningTip,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onDisable: () -> Unit,
) {
    Dialog(onDismiss) {
        Surface(color = colors.surface, shape = Shell) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val intro = remember { Animatable(0.80f) }
                    LaunchedEffect(Unit) {
                        intro.animateTo(1f, tween(390, easing = FastOutSlowInEasing))
                    }
                    ArtTile(
                        tip.page.art,
                        72.dp,
                        Modifier.graphicsLayer {
                            scaleX = intro.value
                            scaleY = intro.value
                        },
                    )
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Outlined.Lightbulb, null, Modifier.size(18.dp), tint = colors.primary)
                        Text(tr("Quick tip", "Consejo"), color = colors.primary, style = type.labelLarge)
                    }
                }
                // Title and text take the full width, so large Spanish text wraps between words.
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        tip.title,
                        Modifier.semantics { heading() },
                        style = type.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Hint(tip.description)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onOpen, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(tip.page.label, Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowForward,
                            null,
                            Modifier.size(ButtonDefaults.IconSize),
                        )
                    }
                    OutlinedButton(onDismiss, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(tr("Not now", "Ahora no"))
                    }
                    TextButton(onDisable, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(tr("Turn off tips", "Desactivar consejos"))
                    }
                }
            }
        }
    }
}
