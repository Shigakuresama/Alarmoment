package app.bridgealarm

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

enum class AlarmAudioOutput {
    SYSTEM,
    SPEAKER,
    BLUETOOTH;

    fun label() =
        when (this) {
            SYSTEM -> tr("System", "Sistema")
            SPEAKER -> tr("Speaker", "Altavoz")
            BLUETOOTH -> tr("Bluetooth", "Bluetooth")
        }

    fun description() =
        when (this) {
            SYSTEM ->
                tr("Android chooses where alarms play.", "Android elige dónde suenan las alarmas.")
            SPEAKER ->
                tr(
                    "Use the phone speaker at alarm volume.",
                    "Usa el altavoz del teléfono con el volumen de alarma.",
                )
            BLUETOOTH ->
                tr(
                    "Bluetooth uses media volume. If it disconnects, the alarm switches to the phone speaker at alarm volume.",
                    "Bluetooth usa el volumen multimedia. Si se desconecta, la alarma pasa al altavoz del teléfono con el volumen de alarma.",
                )
        }
}

data class AudioRoutePlan(
    val usage: Int,
    val preferredDeviceType: Int?,
    val fellBackToSpeaker: Boolean,
)

object AudioOutputPolicy {
    // These are inlined integer IDs. A BLE route can only match when Android reports it (31+).
    @SuppressLint("InlinedApi")
    private val bluetoothPriority =
        listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )

    fun resolve(
        choice: AlarmAudioOutput,
        outputs: List<Int>,
        mediaAudible: Boolean = true,
    ): AudioRoutePlan {
        val speaker = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        return when (choice) {
            AlarmAudioOutput.SYSTEM -> AudioRoutePlan(AudioAttributes.USAGE_ALARM, null, false)
            AlarmAudioOutput.SPEAKER -> AudioRoutePlan(AudioAttributes.USAGE_ALARM, speaker, false)
            AlarmAudioOutput.BLUETOOTH -> {
                val device = bluetoothPriority.firstOrNull { it in outputs }
                // Android can mirror alarm audio to the speaker even with headphones connected.
                // Never play silently on a muted or zero-volume media stream.
                if (device != null && mediaAudible)
                    AudioRoutePlan(AudioAttributes.USAGE_MEDIA, device, false)
                else AudioRoutePlan(AudioAttributes.USAGE_ALARM, speaker, true)
            }
        }
    }
}

internal fun isMediaAudible(manager: AudioManager): Boolean =
    runCatching {
            manager.getStreamVolume(AudioManager.STREAM_MUSIC) > 0 &&
                !manager.isStreamMute(AudioManager.STREAM_MUSIC)
        }
        .getOrDefault(true)

private fun AudioManager.outputDevices() = runCatching {
    getDevices(AudioManager.GET_DEVICES_OUTPUTS)
}
    .getOrDefault(emptyArray())

private val mediaAudioAttributes =
    AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

internal fun AudioManager.activeMediaOutputTypes(): List<Int>? {
    if (Build.VERSION.SDK_INT < 33) return null
    return runCatching { getAudioDevicesForAttributes(mediaAudioAttributes).map { it.type } }
        .getOrNull()
        ?.takeIf { it.isNotEmpty() }
}

internal fun hasBluetoothMediaOutput(manager: AudioManager): Boolean {
    val types = manager.activeMediaOutputTypes() ?: manager.outputTypes()
    return !AudioOutputPolicy.resolve(AlarmAudioOutput.BLUETOOTH, types).fellBackToSpeaker
}

internal fun AudioManager.outputTypes() = outputDevices().map { it.type }

fun findOutputDevice(manager: AudioManager, type: Int?): AudioDeviceInfo? =
    if (type == null) null else manager.outputDevices().firstOrNull { it.type == type }

fun hasBluetoothOutput(manager: AudioManager): Boolean =
    !AudioOutputPolicy.resolve(AlarmAudioOutput.BLUETOOTH, manager.outputTypes()).fellBackToSpeaker

/** What the chosen route will really do right now. */
internal fun AlarmAudioOutput.statusText(bluetooth: Boolean, mediaAudible: Boolean): String =
    when {
        this == AlarmAudioOutput.BLUETOOTH && !bluetooth ->
            tr(
                "No Bluetooth audio connected — will use phone speaker",
                "Sin audio Bluetooth conectado — se usará el altavoz del teléfono",
            )
        this == AlarmAudioOutput.BLUETOOTH && !mediaAudible ->
            tr(
                "Media volume is muted — will use phone speaker until turned up",
                "El volumen multimedia está silenciado — se usará el altavoz del teléfono hasta subirlo",
            )
        bluetooth -> tr("Bluetooth connected", "Bluetooth conectado")
        else -> tr("No Bluetooth audio connected", "Sin audio Bluetooth conectado")
    }

@Composable
internal fun AudioOutputPanel(
    a: MainActivity,
    options: WakeOptions,
    update: (WakeOptions) -> Unit,
) {
    val sound = a.alarmLevel.state
    val output = options.audioOutput
    val fallback =
        output == AlarmAudioOutput.BLUETOOTH && !(sound.bluetooth && sound.mediaAudible)
    Panel {
        Info(
            Artwork.HEADPHONES,
            tr("Alarm output", "Salida de audio de la alarma"),
            tr("Where alarms and previews play", "Dónde suenan las alarmas y las pruebas"),
            warm = fallback,
        )
        ChoiceRows(
            AlarmAudioOutput.entries,
            output,
            { update(options.copy(audioOutput = it)) },
            preferredColumns = 3,
        ) { choice, _ ->
            ChoiceText(choice.label())
        }
        OutputFeedback(output, sound, fallback)
    }
}

/**
 * Reserves room for the longest description and status, so choosing a route or connecting a
 * headset never moves the settings below. Other routes are only measured, never composed, so
 * TalkBack reads just the active copy.
 */
@Composable
private fun OutputFeedback(output: AlarmAudioOutput, sound: SoundState, warm: Boolean) {
    val measurer = rememberTextMeasurer()
    val body = type.bodyMedium
    val status = type.labelLarge
    val density = LocalDensity.current
    val language = BridgeLanguage.locale
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (warm) colors.tertiaryContainer else colors.surfaceContainer,
        contentColor = if (warm) colors.onTertiaryContainer else colors.onSurfaceVariant,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(12.dp)) {
            val width = constraints.maxWidth
            val reserved =
                remember(measurer, width, body, status, density, language) {
                    fun height(text: String, style: TextStyle) =
                        measurer
                            .measure(text, style, constraints = Constraints(maxWidth = width))
                            .size
                            .height
                    val tallest = AlarmAudioOutput.entries.maxOf { route ->
                        val states =
                            listOf(true to true, true to false, false to true).maxOf { (on, loud) ->
                                height(route.statusText(on, loud), status)
                            }
                        height(route.description(), body) + states
                    }
                    with(density) { tallest.toDp() } + 6.dp
                }
            Column(
                Modifier.fillMaxWidth().heightIn(min = reserved),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(output.description(), style = body)
                Text(
                    output.statusText(sound.bluetooth, sound.mediaAudible),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = status,
                )
            }
        }
    }
}
