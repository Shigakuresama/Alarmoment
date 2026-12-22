package app.bridgealarm

import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** Everything that decides whether, and where, the next alarm can be heard. */
internal data class SoundState(
    val alarm: AlarmLevel,
    val mediaAudible: Boolean = true,
    val bluetooth: Boolean = false,
    val totalSilence: Boolean = false,
    val output: AlarmAudioOutput = AlarmAudioOutput.SYSTEM,
)

/** Highest impact first. The declaration order is the order of the checklist. */
internal enum class SoundRisk {
    TOTAL_SILENCE,
    ALARM_VOLUME,
    BLUETOOTH_MUTED,
    BLUETOOTH_AWAY,
}

internal object SoundReadiness {
    /** Every problem that applies now. One never hides another. */
    fun evaluate(state: SoundState): List<SoundRisk> =
        SoundRisk.entries.filter { risk ->
            when (risk) {
                SoundRisk.TOTAL_SILENCE -> state.totalSilence
                SoundRisk.ALARM_VOLUME -> state.alarm.muted
                SoundRisk.BLUETOOTH_MUTED ->
                    state.output == AlarmAudioOutput.BLUETOOTH &&
                        state.bluetooth &&
                        !state.mediaAudible
                SoundRisk.BLUETOOTH_AWAY ->
                    state.output == AlarmAudioOutput.BLUETOOTH && !state.bluetooth
            }
        }

    fun summary(count: Int): String =
        if (count == 1) tr("1 sound setting needs attention", "Revisa 1 ajuste de sonido")
        else tr("$count sound settings need attention", "Revisa $count ajustes de sonido")
}

/**
 * The activity's only audio watcher, attached while it is visible. Volume keys and headsets
 * report in bursts, so each burst is read once.
 */
internal class SoundMonitor(context: Context, private val prefs: SharedPreferences) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val resolver = context.contentResolver
    private val options = OptionStore(prefs)
    private val handler = Handler(Looper.getMainLooper())
    private var watching = false
    private val refresh = Runnable { if (watching) read() }

    private fun changed() {
        if (!watching) return
        handler.removeCallbacks(refresh)
        handler.postDelayed(refresh, DEBOUNCE_MS)
    }

    // Device-specific volume keys vary with the output route. Treat the change as a signal
    // and ask AudioManager, without reading Settings values.
    private val observer =
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) = changed()
        }
    private val devices =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = changed()

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = changed()
        }

    // The person's own choice on this screen. No burst to wait for.
    private val choices =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "audioOutput") handler.post { if (watching) read() }
        }

    private fun sample(): SoundState {
        val stream = AudioManager.STREAM_ALARM
        return SoundState(
            alarm =
                AlarmLevel(
                    if (audio.isStreamMute(stream)) 0 else audio.getStreamVolume(stream),
                    audio.getStreamMaxVolume(stream),
                ),
            mediaAudible = isMediaAudible(audio),
            bluetooth = hasBluetoothOutput(audio),
            totalSilence =
                runCatching { notifications.currentInterruptionFilter }.getOrNull() ==
                    NotificationManager.INTERRUPTION_FILTER_NONE,
            output = options.read().audioOutput,
        )
    }

    var state by mutableStateOf(sample())
        private set

    val level
        get() = state.alarm

    fun read() {
        state = sample()
    }

    fun attach() {
        if (watching) return
        watching = true
        runCatching {
            resolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
        }
        runCatching { audio.registerAudioDeviceCallback(devices, handler) }
        prefs.registerOnSharedPreferenceChangeListener(choices)
    }

    fun detach() {
        if (!watching) return
        watching = false
        handler.removeCallbacks(refresh)
        runCatching { resolver.unregisterContentObserver(observer) }
        runCatching { audio.unregisterAudioDeviceCallback(devices) }
        prefs.unregisterOnSharedPreferenceChangeListener(choices)
    }

    private companion object {
        const val DEBOUNCE_MS = 150L
    }
}

/** One line on Home however many risks apply. The next alarm stays the main thing on screen. */
@Composable
internal fun SoundRiskBanner(count: Int, check: () -> Unit) {
    Surface(color = colors.tertiaryContainer, shape = Shell) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        ) {
            val stacked = maxWidth / LocalDensity.current.fontScale < 290.dp
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                maxItemsInEachRow = if (stacked) 1 else 2,
            ) {
                Row(
                    Modifier.weight(1f)
                        .align(Alignment.CenterVertically)
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.VolumeOff, null)
                    Text(
                        SoundReadiness.summary(count),
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        style = type.titleSmall,
                    )
                }
                TextButton(check, Modifier.align(Alignment.CenterVertically).heightIn(min = 48.dp)) {
                    Text(tr("Check sound", "Revisar sonido"))
                }
            }
        }
    }
}

/** One risk, why it matters, and the Android page or setting that fixes it. */
@Composable
internal fun SoundRiskItem(a: MainActivity, risk: SoundRisk, state: SoundState) {
    Panel {
        when (risk) {
            SoundRisk.TOTAL_SILENCE -> {
                Info(
                    Icons.Outlined.Bedtime,
                    tr("Total silence can mute alarms", "El silencio total puede silenciar alarmas"),
                    tr(
                        "Turn it off, or use a Do Not Disturb mode that allows alarms.",
                        "Desactívalo o usa un modo de No molestar que permita las alarmas.",
                    ),
                    true,
                )
                OutlinedButton({ a.openQuietHours() }, Modifier.fillMaxWidth()) {
                    Text(tr("Open Do Not Disturb", "Abrir No molestar"))
                }
            }
            SoundRisk.ALARM_VOLUME -> {
                Info(
                    Icons.AutoMirrored.Outlined.VolumeOff,
                    tr("Alarm volume is off", "Volumen de alarma apagado"),
                    // Android reports a volume of zero during Total silence.
                    if (state.totalSilence)
                        tr(
                            "Total silence may be causing this. Turn it off first, then check the volume.",
                            "Puede deberse al silencio total. Desactívalo primero y revisa el volumen.",
                        )
                    else
                        tr("Raise it so you can hear your alarm.", "Súbelo para escuchar la alarma."),
                    true,
                )
                OutlinedButton(
                    { a.settings(Settings.ACTION_SOUND_SETTINGS) },
                    Modifier.fillMaxWidth(),
                ) {
                    Text(tr("Adjust volume", "Ajustar volumen"))
                }
            }
            SoundRisk.BLUETOOTH_MUTED -> {
                Info(
                    Icons.Outlined.BluetoothAudio,
                    tr("Bluetooth media volume is off", "Volumen multimedia de Bluetooth apagado"),
                    AlarmAudioOutput.BLUETOOTH.statusText(true, false),
                    true,
                )
                OutlinedButton(
                    { a.settings(Settings.ACTION_SOUND_SETTINGS) },
                    Modifier.fillMaxWidth(),
                ) {
                    Text(tr("Adjust media volume", "Ajustar volumen multimedia"))
                }
            }
            SoundRisk.BLUETOOTH_AWAY -> {
                Info(
                    Icons.Outlined.BluetoothDisabled,
                    tr("Bluetooth isn’t connected", "Bluetooth no está conectado"),
                    AlarmAudioOutput.BLUETOOTH.statusText(false, true),
                    true,
                )
                OutlinedButton({ a.openBluetooth() }, Modifier.fillMaxWidth()) {
                    Text(tr("Open Bluetooth settings", "Abrir ajustes de Bluetooth"))
                }
            }
        }
    }
}

private fun MainActivity.openBluetooth() {
    runCatching { startActivity(android.content.Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        .onFailure { settings(Settings.ACTION_SOUND_SETTINGS) }
}

/** Live: returning from Android's settings, or any volume or headset change, updates the list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoundChecklist(
    a: MainActivity,
    view: ViewData,
    device: DeviceStatus,
    close: () -> Unit,
) {
    val state = a.alarmLevel.state
    val risks = SoundReadiness.evaluate(state)
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
        dragHandle = null,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                tr("Check sound", "Revisar sonido"),
                Modifier.weight(1f).semantics { heading() },
                style = type.titleLarge,
            )
            IconButton(close) { Icon(Icons.Outlined.Close, tr("Close", "Cerrar")) }
        }
        LazyColumn(
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (risks.isEmpty())
                item(key = "clear") {
                    Panel {
                        Info(
                            Icons.Outlined.CheckCircle,
                            tr("No sound problems found", "Sin problemas de sonido"),
                            tr(
                                "Run a sound test to hear it for yourself.",
                                "Haz una prueba de sonido para comprobarlo.",
                            ),
                        )
                    }
                }
            risks.forEach { risk -> item(key = risk.name) { SoundRiskItem(a, risk, state) } }
            item(key = "test") { SoundTest(a, view, device) }
        }
    }
}
