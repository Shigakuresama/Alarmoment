package app.bridgealarm

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import java.io.File

internal object SpotifyRoutine {
    const val SAMSUNG_ROUTINES = "com.samsung.android.app.routines"
    const val SPEAKER_SIGNAL = "Alarmoment Speaker"
    const val BLUETOOTH_SIGNAL = "Alarmoment Bluetooth"
    private const val CHANNEL_ID = "spotify_routine"

    enum class RoutineFile(val asset: String, val fileName: String, val signal: String) {
        SPEAKER("routines/Alarmoment-Speaker.rtn", "Alarmoment-Speaker.rtn", SPEAKER_SIGNAL),
        BLUETOOTH("routines/Alarmoment-Bluetooth.rtn", "Alarmoment-Bluetooth.rtn", BLUETOOTH_SIGNAL),
    }

    fun hasSamsungRoutines(context: Context): Boolean =
        runCatching { context.packageManager.getApplicationInfo(SAMSUNG_ROUTINES, 0).enabled }
            .getOrDefault(false)

    fun canNotify(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        if (
            manager.getNotificationChannel(CHANNEL_ID)?.importance ==
                NotificationManager.IMPORTANCE_NONE
        )
            return false
        return Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
    }

    fun shouldRequestSpeakerRoutine(
        enabled: Boolean,
        output: AlarmAudioOutput,
        routedElsewhere: Boolean,
        bluetoothMedia: Boolean,
        canNotify: Boolean,
    ): Boolean =
        enabled &&
            output != AlarmAudioOutput.BLUETOOTH &&
            routedElsewhere &&
            bluetoothMedia &&
            canNotify

    fun sendSignal(context: Context, routine: RoutineFile): Boolean {
        if (!canNotify(context)) return false
        return runCatching {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return false
                val channel =
                    NotificationChannel(
                            CHANNEL_ID,
                            tr("Spotify speaker routine", "Rutina de altavoz para Spotify"),
                            NotificationManager.IMPORTANCE_LOW,
                        )
                        .apply {
                            setSound(null, null)
                            enableVibration(false)
                        }
                manager.createNotificationChannel(channel)
                val detail =
                    when (routine) {
                        RoutineFile.SPEAKER ->
                            tr(
                                "Turn Bluetooth off so Spotify plays on the phone speaker.",
                                "Apaga Bluetooth para que Spotify suene por el altavoz.",
                            )
                        RoutineFile.BLUETOOTH ->
                            tr(
                                "Alarm finished. Turn Bluetooth back on.",
                                "Alarma terminada. Vuelve a encender Bluetooth.",
                            )
                    }
                val note =
                    NotificationCompat.Builder(context, CHANNEL_ID)
                        .setSmallIcon(R.drawable.notice)
                        .setSilent(true)
                        .setAutoCancel(true)
                        .setTimeoutAfter(15_000)
                        .setContentTitle(routine.signal)
                        .setContentText(detail)
                        .build()
                val id = if (routine == RoutineFile.SPEAKER) 1 else 2
                manager.notify(CHANNEL_ID, id, note)
                true
            }
            .getOrDefault(false)
    }

    fun routineUri(context: Context, routine: RoutineFile): Uri {
        val dir = File(context.cacheDir, "routines").apply { mkdirs() }
        val file = File(dir, routine.fileName)
        context.assets.open(routine.asset).use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    fun openSamsungRoutine(context: Context, routine: RoutineFile): Boolean {
        val uri = runCatching { routineUri(context, routine) }.getOrNull() ?: return false
        runCatching {
            context.grantUriPermission(
                SAMSUNG_ROUTINES,
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val extraFlags =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                if (context is Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK
        val candidates =
            listOf(
                Intent(Intent.ACTION_VIEW)
                    .setPackage(SAMSUNG_ROUTINES)
                    .setDataAndType(uri, "application/octet-stream")
                    .addFlags(extraFlags),
                Intent(Intent.ACTION_VIEW)
                    .setPackage(SAMSUNG_ROUTINES)
                    .setDataAndType(uri, "*/*")
                    .addFlags(extraFlags),
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/octet-stream")
                    .addFlags(extraFlags),
                Intent.createChooser(
                        Intent(Intent.ACTION_SEND)
                            .setType("application/octet-stream")
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .apply {
                                clipData = ClipData.newRawUri(routine.fileName, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            },
                        routine.signal,
                    )
                    .addFlags(extraFlags),
            )
        return candidates.any { intent ->
            runCatching {
                context.startActivity(intent)
                true
            }
                .getOrDefault(false)
        }
    }
}
