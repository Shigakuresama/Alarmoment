package app.bridgealarm

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal object BubbleAccess {
    const val OPEN = "app.bridgealarm.SHOW_BUBBLES"
    const val CHANNEL = "floating_reminders"
    const val PAUSE = "app.bridgealarm.PAUSE_BUBBLES"
    const val TEST = "app.bridgealarm.TEST_BUBBLE"
    /** Marks a start made with startForegroundService, which the service must always honor. */
    const val PROMISED = "app.bridgealarm.FOREGROUND_PROMISED"

    fun service(c: Context): Intent =
        Intent(c, BubbleOverlayService::class.java).putExtra(PROMISED, true)

    fun notifications(c: Context): Boolean {
        val manager = c.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance !=
                NotificationManager.IMPORTANCE_NONE
    }

    /** Android 11+ can draw a bubble over other apps. Older phones show it inside Alarmoment. */
    val supported
        get() = Build.VERSION.SDK_INT >= 30

    fun ready(c: Context) = supported && Settings.canDrawOverlays(c) && notifications(c)

    fun start(c: Context, store: BubbleStore, test: Boolean = false) {
        if (!store.outside.value || store.firstActive == null || !store.inBridge || !ready(c))
            return
        runCatching {
            val intent = service(c)
            if (test) intent.action = TEST
            ContextCompat.startForegroundService(c, intent)
        }
            .onFailure {
                store.notice.value =
                    tr(
                        "Android couldn't start the bubble service. Open Alarmoment and try again.",
                        "Android no pudo iniciar las burbujas. Abre Alarmoment e inténtalo de nuevo.",
                    )
            }
    }

    /**
     * The Quick Settings tile is a direct user action outside Alarmoment. Returns false if Android
     * refuses to start the service from there, so the tile can open Alarmoment instead.
     */
    fun startFromTile(c: Context, store: BubbleStore): Boolean {
        if (!store.outside.value || store.firstActive == null || !ready(c)) return false
        // Ask even if the old service is still winding down after a pause; a repeat is harmless.
        return runCatching {
                ContextCompat.startForegroundService(c, service(c))
            }
            .isSuccess
    }

    fun settings(a: MainActivity, action: String) {
        val intent = Intent(action, "package:${a.packageName}".toUri())
        runCatching { a.startActivity(intent) }
            .recoverCatching { a.startActivity(Intent(action)) }
            .onFailure {
                a.bubbles.notice.value =
                    tr(
                        "Open Special app access in Android Settings to continue.",
                        "Abre Acceso especial de apps en los ajustes de Android para continuar.",
                    )
            }
    }
}

@Composable
internal fun BubbleAccessSettings(a: MainActivity, rule: BubbleRule) {
    val store = a.bubbles
    val outside by store.outside.collectAsStateWithLifecycle()
    val running by store.running.collectAsStateWithLifecycle()
    val notice by store.notice.collectAsStateWithLifecycle()
    val countdown by store.countdown.collectAsStateWithLifecycle()
    var setup by rememberSaveable { mutableStateOf(false) }
    val tick = a.tick
    if (Build.VERSION.SDK_INT < 30) {
        Hint(
            tr(
                "Inside Alarmoment only. Display over apps requires Android 11 or later.",
                "Solo en Alarmoment. Para mostrar sobre otras apps se necesita Android 11 o posterior.",
            ),
        )
        return
    }
    val grants = remember(tick, setup, outside, running) { BubbleAccess.ready(a) }
    val active = running && grants && outside && rule.enabled
    val pauseFullScreen by store.pauseFullScreen.collectAsStateWithLifecycle()
    Text(tr("On your phone screen", "En la pantalla del teléfono"), style = type.titleSmall)
    Hint(
        when {
            !outside || !grants ->
                tr(
                    "Not showing yet. Allow Alarmoment to display over other apps.",
                    "Aún no se muestran. Permite que Alarmoment se muestre sobre otras apps.",
                )
            !rule.enabled -> tr("Shows again when resumed", "Se mostrarán al reanudar")
            active ->
                tr(
                    "Over your other apps while unlocked · Not inside Alarmoment",
                    "Sobre tus otras apps al desbloquear · No dentro de Alarmoment",
                )
            else -> tr("Waiting to start", "Esperando para iniciar")
        },
    )
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(pauseFullScreen, role = androidx.compose.ui.semantics.Role.Switch) {
                store.setPauseFullScreen(it)
            },
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(tr("Pause in full-screen apps", "Pausar en apps a pantalla completa"))
            Hint(
                if (pauseFullScreen)
                    tr(
                        "No bubbles over games, videos or anything that hides the status bar.",
                        "Sin burbujas sobre juegos, videos ni nada que oculte la barra de estado.",
                    )
                else
                    tr(
                        "Bubbles can also appear over games and videos.",
                        "Las burbujas también pueden aparecer sobre juegos y videos.",
                    ),
            )
        }
        Switch(pauseFullScreen, null)
    }
    if (!outside || !grants || (rule.enabled && !running)) {
        OutlinedButton({ setup = true }, Modifier.fillMaxWidth()) {
            Text(
                if (outside) tr("Check permissions", "Revisar permisos")
                else tr("Show on my phone screen", "Mostrar en la pantalla del teléfono"),
            )
        }
    }
    if (active) {
        if (countdown > 0) {
            Surface(
                color = colors.secondaryContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("Go Home now · $countdown s", "Ve al inicio · $countdown s"),
                        style = type.titleMedium,
                        color = colors.onSecondaryContainer,
                    )
                    LinearProgressIndicator(
                        progress = { countdown / 8f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        } else {
            OutlinedButton({ BubbleAccess.start(a, store, test = true) }, Modifier.fillMaxWidth()) {
                Text(tr("Test over other apps", "Probar sobre otras apps"))
            }
        }
        Hint(
            tr(
                "After tapping Test, go Home or switch apps within 8 seconds.",
                "Tras pulsar Probar, ve al inicio o cambia de app en 8 segundos.",
            ),
        )
    }
    if (outside) {
        TextButton({ store.setOutside(false) }) {
            Text(tr("Stop showing on my phone", "Dejar de mostrar en el teléfono"))
        }
    }
    notice?.let { Hint(it) }
    if (setup) BubbleSetup(a, tick) { setup = false }
}

@Composable
private fun BubbleSetup(a: MainActivity, tick: Int, close: () -> Unit) {
    val notifications = remember(tick) { BubbleAccess.notifications(a) }
    val overlay = remember(tick) { Settings.canDrawOverlays(a) }
    val ready = notifications && overlay
    FormSheet(
        tr("Over other apps", "Sobre otras apps"),
        tr("Enable", "Activar"),
        ready,
        close,
        {
            a.bubbles.setOutside(true)
            close()
        },
    ) {
        Text(
            tr(
                "Alarmoment can float your phrase while your phone is unlocked. Anyone looking at the screen can see it.",
                "Alarmoment puede mostrar tu frase mientras usas el teléfono desbloqueado. Quien mire la pantalla podrá verla.",
            ),
        )
        Hint(
            tr(
                "Display access draws a bubble that your taps pass through. A persistent bubble, if you turn it on, is a small circle you can tap, drag or close. Alarmoment doesn't read your screen or check which app is open.",
                "El permiso de superposición dibuja una burbuja que deja pasar tus toques. Una burbuja persistente, si la activas, es un pequeño círculo que puedes tocar, arrastrar o cerrar. Alarmoment no lee tu pantalla ni revisa qué app está abierta.",
            ),
        )
        Hint(
            tr(
                "A silent notification lets you pause. Bubbles skip calls, typing and, if you choose, full-screen apps. Return here after each step.",
                "Una notificación silenciosa permite pausar. Las burbujas se omiten en llamadas, al escribir y, si lo eliges, en pantalla completa. Vuelve tras cada paso.",
            ),
        )
        PermissionStep(notifications, tr("Notifications", "Notificaciones")) {
            if (Build.VERSION.SDK_INT >= 33 && !a.has(Manifest.permission.POST_NOTIFICATIONS))
                a.ask(Manifest.permission.POST_NOTIFICATIONS)
            else if (a.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
                runCatching {
                    a.startActivity(
                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName)
                            .putExtra(Settings.EXTRA_CHANNEL_ID, BubbleAccess.CHANNEL),
                    )
                }
                    .onFailure { a.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }
            else a.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        }
        PermissionStep(overlay, tr("Display over other apps", "Mostrar sobre otras apps")) {
            BubbleAccess.settings(a, Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
        }
        if (!ready)
            Hint(
                tr(
                    "If Android shows a list, choose Alarmoment.",
                    "Si Android muestra una lista, elige Alarmoment.",
                ),
            )
    }
}

@Composable
private fun PermissionStep(granted: Boolean, label: String, open: () -> Unit) {
    if (granted) Text("✓ $label", color = colors.primary)
    else OutlinedButton(open, Modifier.fillMaxWidth()) { Text(label) }
}
