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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
        if (output != AlarmAudioOutput.BLUETOOTH) SpotifyRoutineSection(a, options, update)
    }
}

private enum class RoutineStatus {
    NONE,
    OPENED_SPEAKER,
    OPENED_BLUETOOTH,
    OPEN_FAILED,
    SENT_SPEAKER,
    SENT_BLUETOOTH,
    NO_NOTIFICATIONS,
}

@Composable
private fun SpotifyRoutineSection(
    a: MainActivity,
    options: WakeOptions,
    update: (WakeOptions) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf(RoutineStatus.NONE) }
    val statusText =
        when (status) {
            RoutineStatus.NONE -> ""
            RoutineStatus.OPENED_SPEAKER ->
                tr(
                    "Opened the speaker routine file for Samsung Modes and Routines.",
                    "Se abrió el archivo de rutina de altavoz para Modos y Rutinas de Samsung.",
                )
            RoutineStatus.OPENED_BLUETOOTH ->
                tr(
                    "Opened the Bluetooth-on routine file for Samsung Modes and Routines.",
                    "Se abrió el archivo para encender Bluetooth en Modos y Rutinas de Samsung.",
                )
            RoutineStatus.OPEN_FAILED ->
                tr(
                    "Could not open the routine file on this phone.",
                    "No se pudo abrir el archivo de rutina en este teléfono.",
                )
            RoutineStatus.SENT_SPEAKER ->
                tr(
                    "Sent silent “${SpotifyRoutine.SPEAKER_SIGNAL}” notification.",
                    "Se envió la notificación silenciosa «${SpotifyRoutine.SPEAKER_SIGNAL}».",
                )
            RoutineStatus.SENT_BLUETOOTH ->
                tr(
                    "Sent silent “${SpotifyRoutine.BLUETOOTH_SIGNAL}” notification.",
                    "Se envió la notificación silenciosa «${SpotifyRoutine.BLUETOOTH_SIGNAL}».",
                )
            RoutineStatus.NO_NOTIFICATIONS ->
                tr(
                    "Allow Alarmoment notifications and its Spotify speaker routine channel so your routine can see the signal.",
                    "Permite las notificaciones de Alarmoment y su canal de rutina de altavoz para que tu rutina vea la señal.",
                )
        }
    val hasSamsung = remember(a) { SpotifyRoutine.hasSamsungRoutines(a) }
    val detail =
        if (options.spotifySpeakerRoutine)
            tr(
                "On · Samsung routine or phone automation",
                "Activado · Rutina de Samsung o del teléfono",
            )
        else
            tr(
                "Off · Samsung import & other Android options",
                "Desactivado · Importar en Samsung y opciones en otros Android",
            )
    FoldButton(
        tr("Spotify on speaker with Bluetooth", "Spotify en altavoz con Bluetooth"),
        detail,
        Artwork.ROUTINE,
        open,
    ) {
        open = !open
    }
    if (!open) return
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WholeWords(
                tr(
                    "Android sends Spotify through connected Bluetooth audio. Turn this on to send a silent notification before Spotify opens so a phone routine can turn Bluetooth off first. Alarmoment waits up to 3 seconds, then uses your backup sound if Bluetooth is still active.",
                    "Android envía Spotify por el audio Bluetooth conectado. Activa esto para enviar una notificación silenciosa antes de abrir Spotify y que una rutina apague Bluetooth primero. Alarmoment espera hasta 3 segundos y usa tu sonido de respaldo si Bluetooth sigue activo.",
                ),
                style = type.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Toggle(
                tr("Notify routine before Spotify", "Avisar a la rutina antes de Spotify"),
                options.spotifySpeakerRoutine,
            ) {
                update(options.copy(spotifySpeakerRoutine = it))
            }
            if (options.spotifySpeakerRoutine) {
                Toggle(
                    tr(
                        "Notify to turn Bluetooth back on after",
                        "Avisar para volver a encender Bluetooth al terminar",
                    ),
                    options.spotifyRestoreBluetooth,
                ) {
                    update(options.copy(spotifyRestoreBluetooth = it))
                }
            }
            HorizontalDivider()
            WholeWords(
                tr("Samsung phones (Modes and Routines)", "Teléfonos Samsung (Modos y Rutinas)"),
                style = type.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            if (hasSamsung) {
                Hint(
                    tr(
                        "These ready-to-import .rtn files work only in Samsung Modes and Routines (One UI 7+ or Routines+). Import them, confirm they are saved, and tap Test below.",
                        "Estos archivos .rtn listos para importar funcionan solo en Modos y Rutinas de Samsung (One UI 7+ o Routines+). Impórtalos, confirma que se guardaron y toca Probar abajo.",
                    ),
                )
                SoftButton(
                    {
                        val ok =
                            SpotifyRoutine.openSamsungRoutine(a, SpotifyRoutine.RoutineFile.SPEAKER)
                        status =
                            if (ok) RoutineStatus.OPENED_SPEAKER else RoutineStatus.OPEN_FAILED
                    },
                    Modifier.fillMaxWidth(),
                ) {
                    WholeWords(
                        tr(
                            "Import speaker routine (Samsung)",
                            "Importar rutina de altavoz (Samsung)",
                        ),
                    )
                }
                if (!options.spotifySpeakerRoutine || options.spotifyRestoreBluetooth) {
                    SoftButton(
                        {
                            val ok =
                                SpotifyRoutine.openSamsungRoutine(
                                    a,
                                    SpotifyRoutine.RoutineFile.BLUETOOTH,
                                )
                            status =
                                if (ok) RoutineStatus.OPENED_BLUETOOTH
                                else RoutineStatus.OPEN_FAILED
                        },
                        Modifier.fillMaxWidth(),
                    ) {
                        WholeWords(
                            tr(
                                "Import Bluetooth-on routine (Samsung)",
                                "Importar rutina para encender Bluetooth (Samsung)",
                            ),
                        )
                    }
                }
            } else {
                Hint(
                    tr(
                        "Ready-to-import .rtn files work only in Samsung Modes and Routines (not found on this phone). See the alternatives for other Android phones below.",
                        "Los archivos .rtn listos para importar funcionan solo en Modos y Rutinas de Samsung (no está en este teléfono). Revisa abajo las alternativas para otros Android.",
                    ),
                )
            }
            WholeWords(
                tr(
                    "Samsung alternative (keeps a watch connected): Settings → Sounds and vibration → Separate app sound → Spotify → Phone.",
                    "Alternativa Samsung (mantiene un reloj conectado): Ajustes → Sonidos y vibración → Sonido de aplicación independiente → Spotify → Teléfono.",
                ),
                style = type.bodySmall,
                color = colors.onSurfaceVariant,
            )
            SoftButton(
                {
                    val ok = SpotifyRoutine.sendSignal(a, SpotifyRoutine.RoutineFile.SPEAKER)
                    status = if (ok) RoutineStatus.SENT_SPEAKER else RoutineStatus.NO_NOTIFICATIONS
                },
                Modifier.fillMaxWidth(),
            ) {
                WholeWords(tr("Test speaker signal", "Probar señal de altavoz"))
            }
            if (options.spotifyRestoreBluetooth) {
                PlainButton(
                    {
                        val ok = SpotifyRoutine.sendSignal(a, SpotifyRoutine.RoutineFile.BLUETOOTH)
                        status =
                            if (ok) RoutineStatus.SENT_BLUETOOTH
                            else RoutineStatus.NO_NOTIFICATIONS
                    },
                    Modifier.fillMaxWidth(),
                ) {
                    WholeWords(tr("Test Bluetooth-on signal", "Probar señal de Bluetooth"))
                }
            }
            if (statusText.isNotEmpty()) {
                WholeWords(
                    statusText,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = type.bodySmall,
                    color = colors.primary,
                )
            }
            HorizontalDivider()
            WholeWords(
                tr("Other Android phones", "Otros teléfonos Android"),
                style = type.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            WholeWords(
                tr(
                    "• Tasker or MacroDroid: trigger on Alarmoment notifications containing “${SpotifyRoutine.SPEAKER_SIGNAL}” (turn Bluetooth off) and “${SpotifyRoutine.BLUETOOTH_SIGNAL}” (turn Bluetooth on).",
                    "• Tasker o MacroDroid: activa una acción al recibir una notificación de Alarmoment con «${SpotifyRoutine.SPEAKER_SIGNAL}» (apagar Bluetooth) y «${SpotifyRoutine.BLUETOOTH_SIGNAL}» (encender Bluetooth).",
                ),
                style = type.bodySmall,
                color = colors.onSurfaceVariant,
            )
            WholeWords(
                tr(
                    "• Without automation: disconnect Bluetooth audio before sleep, switch Android’s Media output to This phone, or choose Bluetooth above if you want Spotify on connected headphones or speakers.",
                    "• Sin automatización: desconecta el audio Bluetooth antes de dormir, cambia la salida multimedia de Android a Este teléfono o elige Bluetooth arriba si quieres Spotify en tus audífonos o parlante.",
                ),
                style = type.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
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
