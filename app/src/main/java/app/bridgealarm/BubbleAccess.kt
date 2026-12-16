package app.bridgealarm

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.compose.foundation.layout.*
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

    fun notifications(c: Context): Boolean {
        val manager = c.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance !=
                NotificationManager.IMPORTANCE_NONE
    }

    fun usage(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        return runCatching {
                val manager = c.getSystemService(AppOpsManager::class.java)
                val op = AppOpsManager.OPSTR_GET_USAGE_STATS
                @Suppress("DEPRECATION")
                val result =
                    if (Build.VERSION.SDK_INT >= 36)
                        manager.checkOpNoThrow(op, Process.myUid(), c.packageName)
                    else manager.unsafeCheckOpNoThrow(op, Process.myUid(), c.packageName)
                result == AppOpsManager.MODE_ALLOWED
            }
            .getOrDefault(false)
    }

    fun ready(c: Context) =
        Build.VERSION.SDK_INT >= 30 && Settings.canDrawOverlays(c) && notifications(c) && usage(c)

    fun start(c: Context, store: BubbleStore, test: Boolean = false) {
        if (!store.outside.value || store.firstActive == null || !store.inBridge || !ready(c))
            return
        runCatching {
            val intent = Intent(c, BubbleOverlayService::class.java)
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
    Text(tr("Where to show", "Dónde mostrar"), style = type.titleSmall)
    Hint(
        when {
            !outside -> tr("Inside Alarmoment only", "Solo dentro de Alarmoment")
            !grants ->
                tr(
                    "Inside Alarmoment only · Check permissions",
                    "Solo en Alarmoment · Revisa los permisos",
                )
            !rule.enabled ->
                tr("Also over other apps when resumed", "También sobre otras apps al reanudar")
            active ->
                tr(
                    "Alarmoment and other apps · Unlocked only",
                    "Alarmoment y otras apps · Solo al desbloquear",
                )
            else -> tr("Waiting to start", "Esperando para iniciar")
        },
    )
    if (!outside || !grants || (rule.enabled && !running)) {
        OutlinedButton({ setup = true }, Modifier.fillMaxWidth()) {
            Text(
                if (outside) tr("Check permissions", "Revisar permisos")
                else tr("Show over other apps", "Mostrar sobre otras apps"),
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
                "After tapping Test, go Home or switch apps within 8 seconds. Games and full-screen views are skipped.",
                "Tras pulsar Probar, ve al inicio o cambia de app en 8 segundos. Se omiten los juegos y las vistas a pantalla completa.",
            ),
        )
    }
    if (outside) {
        TextButton({ store.setOutside(false) }) {
            Text(tr("Use inside Alarmoment only", "Usar solo en Alarmoment"))
        }
    }
    notice?.let { Hint(it) }
    if (setup) BubbleSetup(a, tick) { setup = false }
}

@Composable
private fun BubbleSetup(a: MainActivity, tick: Int, close: () -> Unit) {
    val notifications = remember(tick) { BubbleAccess.notifications(a) }
    val overlay = remember(tick) { Settings.canDrawOverlays(a) }
    val usage = remember(tick) { BubbleAccess.usage(a) }
    val ready = notifications && overlay && usage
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
                "Display access draws a bubble without taking taps. Usage access checks the foreground app to avoid games. Alarmoment never saves or sends app names or reads screen content.",
                "El permiso de superposición permite que los toques pasen. El acceso de uso identifica la app activa para evitar juegos. Alarmoment no guarda ni envía nombres de apps ni lee la pantalla.",
            ),
        )
        Hint(
            tr(
                "A silent notification lets you pause. Skip full-screen views, calls, typing and unrecognized apps. Return here after each step.",
                "Una notificación silenciosa permite pausar. Se omiten la pantalla completa, las llamadas, la escritura y apps no identificadas. Vuelve tras cada paso.",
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
        PermissionStep(usage, tr("Usage access", "Acceso de uso")) {
            BubbleAccess.settings(a, Settings.ACTION_USAGE_ACCESS_SETTINGS)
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
