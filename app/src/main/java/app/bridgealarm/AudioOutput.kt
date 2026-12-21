package app.bridgealarm

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.runtime.*

enum class AlarmAudioOutput {
    SYSTEM,
    SPEAKER,
    BLUETOOTH;

    fun label() =
        when (this) {
            SYSTEM -> tr("Default", "Predeterminado")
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
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        )

    fun resolve(choice: AlarmAudioOutput, outputs: List<Int>): AudioRoutePlan {
        val speaker = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        return when (choice) {
            AlarmAudioOutput.SYSTEM -> AudioRoutePlan(AudioAttributes.USAGE_ALARM, null, false)
            AlarmAudioOutput.SPEAKER -> AudioRoutePlan(AudioAttributes.USAGE_ALARM, speaker, false)
            AlarmAudioOutput.BLUETOOTH -> {
                val device = bluetoothPriority.firstOrNull { it in outputs }
                // Android can mirror alarm audio to the speaker even with headphones connected.
                if (device != null) AudioRoutePlan(AudioAttributes.USAGE_MEDIA, device, false)
                else AudioRoutePlan(AudioAttributes.USAGE_ALARM, speaker, true)
            }
        }
    }
}

private fun AudioManager.outputDevices() = runCatching {
    getDevices(AudioManager.GET_DEVICES_OUTPUTS)
}
    .getOrDefault(emptyArray())

internal fun AudioManager.outputTypes() = outputDevices().map { it.type }

fun findOutputDevice(manager: AudioManager, type: Int?): AudioDeviceInfo? =
    if (type == null) null else manager.outputDevices().firstOrNull { it.type == type }

fun hasBluetoothOutput(manager: AudioManager): Boolean =
    !AudioOutputPolicy.resolve(AlarmAudioOutput.BLUETOOTH, manager.outputTypes()).fellBackToSpeaker

@Composable
internal fun AudioOutputPanel(
    a: MainActivity,
    options: WakeOptions,
    update: (WakeOptions) -> Unit,
) {
    val manager = remember(a) { a.getSystemService(AudioManager::class.java) }
    var connected by remember(manager) { mutableStateOf(hasBluetoothOutput(manager)) }
    DisposableEffect(manager) {
        val callback =
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                    connected = hasBluetoothOutput(manager)
                }

                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                    connected = hasBluetoothOutput(manager)
                }
            }
        runCatching { manager.registerAudioDeviceCallback(callback, null) }
        onDispose { runCatching { manager.unregisterAudioDeviceCallback(callback) } }
    }
    Panel {
        Info(
            Icons.Outlined.Speaker,
            tr("Alarm output", "Salida de audio de la alarma"),
            options.audioOutput.description(),
        )
        Choices(AlarmAudioOutput.entries, options.audioOutput, { it.label() }) {
            update(options.copy(audioOutput = it))
        }
        Hint(
            when {
                connected -> tr("Bluetooth connected", "Bluetooth conectado")
                options.audioOutput == AlarmAudioOutput.BLUETOOTH ->
                    tr(
                        "No Bluetooth audio connected — will use phone speaker",
                        "Sin audio Bluetooth conectado — se usará el altavoz del teléfono",
                    )
                else -> tr("No Bluetooth audio connected", "Sin audio Bluetooth conectado")
            },
        )
    }
}
