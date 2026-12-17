package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal const val TEST_ALARM_ID = "alarmoment-audio-test"
internal val Alarm.soundTest
    get() = id == TEST_ALARM_ID

@Composable
internal fun SoundTest(a: MainActivity, view: ViewData, device: DeviceStatus) {
    val engine = a.engine()
    val test = view.alarms.find { it.soundTest }
    val pending = test?.active == true
    val finished = test?.state == State.DONE || test?.state == State.MISSED
    val scheduled = pending && test.state == State.ARMED
    val access = if (scheduled) device.screenStep?.access(device) else null
    val failed =
        remember(a.tick, pending, finished) { engine.prefs.getBoolean("audioStartFailed", false) }
    var last by
        remember(a.tick, test?.id) { mutableStateOf(engine.prefs.getString("lastSoundTest", null)) }
    Panel {
        Info(
            Icons.AutoMirrored.Outlined.VolumeUp,
            when {
                finished -> tr("Did you hear it?", "¿La escuchaste?")
                access != null -> tr("Test scheduled", "Prueba programada")
                scheduled -> tr("Lock your screen", "Bloquea la pantalla")
                pending -> tr("Test isn’t scheduled", "Prueba sin programar")
                else -> tr("Sound check", "Prueba de sonido")
            },
            when {
                scheduled && access != null ->
                    a.time(test.fire) +
                        " · " +
                        tr(
                            "If the challenge doesn’t appear, open Alarmoment to stop the test.",
                            "Si no aparece el reto, abre Alarmoment para apagar la prueba.",
                        )
                failed ->
                    tr(
                        "Normal audio couldn’t start. Review the backup alert and test again.",
                        "El audio no se inició. Revisa el aviso de respaldo y vuelve a probar.",
                    )
                finished ->
                    tr(
                        "Only your answer confirms you heard the alarm.",
                        "Solo tu respuesta confirma que escuchaste la alarma.",
                    )
                scheduled ->
                    tr("A real alarm will ring at ", "Sonará una alarma real a las ") +
                        a.time(test.fire)
                pending -> checkNotNull(test).state.label()
                last == "missed" ->
                    tr(
                        "You didn’t hear the last test. Check volume and Do Not Disturb.",
                        "No escuchaste la prueba. Revisa el volumen y No molestar.",
                    )
                last == "heard" -> tr("You heard the last test.", "Escuchaste la última prueba.")
                else ->
                    tr(
                        "Try a real alarm once with the screen locked.",
                        "Prueba una alarma real con la pantalla bloqueada.",
                    )
            },
            true,
        )
        if (finished) {
            fun response(heard: Boolean) {
                last = if (heard) "heard" else "missed"
                engine.finishSoundTest(heard)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ response(true) }, Modifier.weight(1f)) { Text(tr("Yes", "Sí")) }
                OutlinedButton({ response(false) }, Modifier.weight(1f)) { Text(tr("No", "No")) }
            }
        } else if (pending) {
            if (access != null) {
                Button({ access.request(a) }, Modifier.fillMaxWidth()) {
                    Text(tr("Check screen access", "Revisar acceso de pantalla"))
                }
            }
            OutlinedButton({ engine.cancelSoundTest() }, Modifier.fillMaxWidth()) {
                Text(tr("Cancel test", "Cancelar prueba"))
            }
        } else {
            OutlinedButton(
                {
                    if (!device.exact && android.os.Build.VERSION.SDK_INT >= 31)
                        a.settings(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                    else engine.startSoundTest()
                },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(
                    if (!device.exact) tr("Allow exact alarms to test", "Permitir alarmas exactas")
                    else tr("Test in 2 minutes", "Probar en 2 minutos"),
                )
            }
        }
        if (last == "missed" || failed)
            TextButton({ a.settings(android.provider.Settings.ACTION_SOUND_SETTINGS) }) {
                Text(tr("Sound settings", "Ajustes de sonido"))
            }
    }
}
