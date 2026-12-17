package app.bridgealarm

import android.Manifest
import android.os.Build
import android.provider.Settings

internal val calendarDisclosure
    get() =
        tr(
            "Alarmoment reads calendar names and accounts on this phone. It checks titles and times in calendars you choose, even when the app is closed, to set alarms. It never edits events. Sharing times with a group is optional.",
            "Alarmoment lee los nombres y cuentas de tus calendarios en este teléfono. Revisa títulos y horarios de los que elijas, incluso con la app cerrada, para programar alarmas. No modifica citas. Compartir horarios con un grupo es opcional.",
        )

/** One explanation and one user-initiated system action for each permission. */
internal data class SetupAccess(
    val heading: String,
    val explanation: String,
    val action: String,
    val request: (MainActivity) -> Unit,
)

internal fun SetupStep.access(d: DeviceStatus): SetupAccess =
    when (this) {
        SetupStep.TIMING ->
            SetupAccess(
                tr("Ring on time", "Suena a tiempo"),
                tr(
                    "Allow Alarms & reminders so Android can wake this phone at the minute you choose. Without access your alarms stay unscheduled.",
                    "Activa Alarmas y recordatorios para que Android despierte el teléfono en el minuto que elijas. Sin permiso, tus alarmas quedarán sin programar.",
                ),
                tr("Allow exact alarms", "Permitir alarmas exactas"),
            ) { a ->
                if (Build.VERSION.SDK_INT >= 31)
                    a.settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
            }
        SetupStep.ALERTS ->
            when {
                !d.notifications ->
                    SetupAccess(
                        tr("See your alerts", "Recibe avisos"),
                        tr(
                            "An alarm can sound without a visible alert. Allow notifications to see the challenge and let Android play a backup sound if needed.",
                            "La alarma puede sonar sin mostrar un aviso. Permite las notificaciones para ver el reto y usar el sonido de respaldo si hace falta.",
                        ),
                        tr("Allow notifications", "Permitir notificaciones"),
                    ) { a ->
                        if (Build.VERSION.SDK_INT >= 33)
                            a.ask(Manifest.permission.POST_NOTIFICATIONS)
                        else a.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    }
                d.disabledChannel ->
                    SetupAccess(
                        tr("Show alarm alerts", "Mostrar avisos"),
                        tr(
                            "Choose Default or Alerting, then turn on Pop on screen. Your phone may call it a banner.",
                            "Elige Predeterminada o Alertas y activa Mostrar en la pantalla. Puede llamarse aviso emergente.",
                        ),
                        tr("Review alarm alerts", "Revisar avisos"),
                    ) {
                        it.openAlarmChannel()
                    }
                d.backup -> SetupAccess(tr("Notifications", "Notificaciones"), "", "") {}
                else ->
                    SetupAccess(
                        tr("Check backup sound", "Revisa el sonido de respaldo"),
                        tr(
                            "Choose a sound for the backup channel in case normal alarm playback fails.",
                            "Elige un sonido para el canal de respaldo por si falla el audio de la alarma.",
                        ),
                        tr("Review backup sound", "Revisar sonido de respaldo"),
                    ) {
                        it.openAlarmChannel(BackupAlert.CHANNEL)
                    }
            }
        SetupStep.LOCK_SCREEN ->
            SetupAccess(
                tr("Wake the screen", "Enciende la pantalla"),
                tr(
                    "Without full-screen access, an alarm can sound while the screen stays dark. In another app, tap the alarm alert to open the challenge.",
                    "Sin acceso a pantalla completa, la alarma puede sonar sin encender la pantalla. Si usas otra app, toca el aviso para abrir el reto.",
                ),
                tr("Allow full-screen alarms", "Permitir pantalla completa"),
            ) { a ->
                if (Build.VERSION.SDK_INT >= 34)
                    a.settings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
            }
        SetupStep.CALENDAR ->
            SetupAccess(
                tr("Calendar alarms", "Alarmas de calendario"),
                calendarDisclosure,
                tr("Allow calendar access", "Permitir acceso al calendario"),
            ) {
                it.ask(Manifest.permission.READ_CALENDAR)
            }
        else -> error("This step has no permission")
    }
