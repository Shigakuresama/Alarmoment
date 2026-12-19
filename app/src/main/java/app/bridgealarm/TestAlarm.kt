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
/** A quick check while the person holds the phone; the longer one lets the screen fall asleep. */
internal const val SOUND_TEST_QUICK_MS = 15_000L
internal const val SOUND_TEST_DEEP_MS = 120_000L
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
    // Say so before a silent test, but never take the test away.
    val silent = soundTestWarnsVolume(view, device)
    Panel {
        Info(
            Icons.AutoMirrored.Outlined.VolumeUp,
            when {
                finished -> tr("Did you hear it?", "¿La escuchaste?")
                access != null -> tr("Test scheduled", "Prueba programada")
                scheduled -> tr("Lock your screen", "Bloquea la pantalla")
                pending -> tr("Test isn’t scheduled", "Prueba sin programar")
                silent -> tr("Alarm volume is off", "Volumen de alarma apagado")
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
                // A muted volume is the likeliest reason a past test failed, so name it first.
                silent ->
                    tr(
                        "Raise it first, or the test will ring silently.",
                        "Súbelo antes, o la prueba sonará en silencio.",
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
                        "Start a real alarm, then lock your screen right away.",
                        "Inicia una alarma real y bloquea la pantalla enseguida.",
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
        } else if (!device.exact) {
            OutlinedButton(
                {
                    if (android.os.Build.VERSION.SDK_INT >= 31)
                        a.settings(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(tr("Allow exact alarms to test", "Permitir alarmas exactas"))
            }
        } else {
            val quick: @Composable () -> Unit = {
                Text(tr("Test in 15 seconds", "Probar en 15 segundos"))
            }
            if (silent) {
                Button(
                    { a.settings(android.provider.Settings.ACTION_SOUND_SETTINGS) },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(tr("Adjust volume", "Ajustar volumen"))
                }
                OutlinedButton(
                    { engine.startSoundTest(SOUND_TEST_QUICK_MS) },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    content = { quick() },
                )
            } else
                Button(
                    { engine.startSoundTest(SOUND_TEST_QUICK_MS) },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    content = { quick() },
                )
            TextButton(
                { engine.startSoundTest(SOUND_TEST_DEEP_MS) },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(tr("Test in 2 minutes", "Probar en 2 minutos"))
            }
            Hint(
                tr(
                    "Use 2 minutes to check that it rings once the screen is asleep.",
                    "Usa 2 minutos para comprobar que suena con la pantalla ya apagada.",
                ),
            )
        }
        if ((last == "missed" || failed) && !silent)
            TextButton({ a.settings(android.provider.Settings.ACTION_SOUND_SETTINGS) }) {
                Text(tr("Sound settings", "Ajustes de sonido"))
            }
    }
}

/** The idle sound test shows the muted alarm volume itself; other places shouldn't repeat it. */
internal fun soundTestWarnsVolume(view: ViewData, device: DeviceStatus) =
    device.muted && device.exact && view.alarms.none { it.soundTest }
