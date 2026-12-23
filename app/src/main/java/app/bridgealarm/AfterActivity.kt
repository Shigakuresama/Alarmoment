package app.bridgealarm

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

internal fun afterSolved(activity: Activity, alarm: Alarm, view: ViewData) {
    val actions = view.confirmedAfter(alarm) ?: return
    startAfter(activity, actions, alarm.title)
}

private fun Context.idleForActions() = engine().data.value.let { it.ready && it.ringing.isEmpty() }

private fun Context.afterIntent(actions: AfterActions) =
    Intent(this, AfterActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra("actions", actions.encode())

internal fun startAfter(activity: Activity, actions: AfterActions, title: String) {
    if (activity.idleForActions() && activity.unlocked()) runCatching {
        activity.startActivity(activity.afterIntent(actions).putExtra("title", title.take(256)))
    }
}

class AfterActivity : ComponentActivity() {
    private var speech: TextToSpeech? = null
    private var target = AfterActions()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (state != null) return finish()
        val actions = AfterActions.read(intent.getStringExtra("actions").orEmpty())
        lifecycleScope.launch {
            if (!engine().data.value.ready) engine().load()
            lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
            engine().data.first { it.ready || it.error.isNotEmpty() }
            if (!idleForActions()) return@launch finish()
            launch {
                engine().data.first { it.ringing.isNotEmpty() }
                finish()
                stopSpeech()
            }
            try {
                runActions(actions)
            } catch (_: Exception) {
                finish()
            }
        }
    }

    private fun clearToRun() = !isFinishing && !isDestroyed && idleForActions()

    private suspend fun runActions(actions: AfterActions) {
        if (actions.volume >= 0 && clearToRun()) runCatching {
            val audio = getSystemService(AudioManager::class.java)
            val stream = AudioManager.STREAM_MUSIC
            audio.setStreamVolume(stream, (audio.getStreamMaxVolume(stream) * actions.volume / 100f).roundToInt(), 0)
        }
        if (actions.flash && clearToRun()) runCatching { torchForMinute() }
        // Routines on the phone look for this title. Nothing to tap, so it leaves by itself.
        if (actions.routine.isNotEmpty() && clearToRun()) notice(1, actions.routine)
        if (actions.speak && clearToRun()) runCatching {
            withTimeoutOrNull(8000) { announce() }
        }.also { stopSpeech() }
        if (!clearToRun()) return finish()
        val last = engine().prefs.getString("lastAfterMusic", null)
        val link = actions.pick(last)
        target = AfterActions(listOfNotNull(link), app = actions.app, site = actions.site)
        if (target == AfterActions()) return finish()
        val lock = getSystemService(KeyguardManager::class.java)
        if (!lock.isKeyguardLocked) return open()
        runCatching {
            lock.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = open()
                override fun onDismissCancelled() = later()
                override fun onDismissError() = later()
            })
        }.onFailure { later() }
    }

    private suspend fun announce() {
        val ready = CompletableDeferred<Int>()
        val done = CompletableDeferred<Unit>()
        val voice = TextToSpeech(applicationContext) { ready.complete(it) }
        speech = voice
        if (ready.await() != TextToSpeech.SUCCESS || !clearToRun()) return
        if (voice.setLanguage(if (BridgeLanguage.spanish) Locale.forLanguageTag("es") else Locale.ENGLISH) < 0) return
        voice.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { done.complete(Unit) }
            @Deprecated("Required by Android")
            override fun onError(id: String?) { done.complete(Unit) }
        })
        val title = intent.getStringExtra("title").orEmpty().ifBlank { "Alarmoment" }
        val text = time(System.currentTimeMillis() / 60_000 * 60_000) + ". " + title
        if (voice.speak(text, TextToSpeech.QUEUE_FLUSH, null, "after") == TextToSpeech.SUCCESS) done.await()
    }

    private fun stopSpeech() {
        runCatching { speech?.stop() }
        runCatching { speech?.shutdown() }
        speech = null
    }

    override fun onDestroy() {
        stopSpeech()
        super.onDestroy()
    }

    private fun open() {
        if (!clearToRun()) return finish()
        val music = target.links.firstOrNull()
        fun launch(i: Intent) = clearToRun() && runCatching {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        fun web(url: String) = launch(Intent(Intent.ACTION_VIEW, url.toUri()))
        val opened = runCatching {
            when {
                music != null ->
                    launch(Intent(Intent.ACTION_VIEW, "$music:play".toUri()).setPackage("com.spotify.music")) ||
                        web("https://open.spotify.com/" + music.removePrefix("spotify:").replace(':', '/'))
                target.site.isNotEmpty() -> web(target.site)
                else -> {
                    val app = target.app
                    @Suppress("DEPRECATION")
                    val entry = packageManager.queryIntentActivities(launcherQuery().setPackage(app), 0)
                        .firstOrNull { it.activityInfo.exported && it.activityInfo.packageName == app }
                    entry != null && app != packageName &&
                        launch(launcherQuery().setClassName(app, entry.activityInfo.name))
                }
            }
        }.getOrDefault(false)
        if (opened && music != null) engine().prefs.edit { putString("lastAfterMusic", music) }
        // Trying again would fail the same way, so say what to change instead.
        if (!opened && clearToRun())
            notice(
                2,
                tr("Nothing opened after your alarm", "No se abrió nada después de la alarma"),
                tr(
                    "The app for it may be gone. You can choose another one in the alarm.",
                    "Puede que ya no tengas la app. Puedes elegir otra en la alarma.",
                ),
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        finish()
    }

    /** The phone stayed locked, so what was chosen waits in a notification. */
    private fun later() {
        if (clearToRun())
            notice(2, tr("Tap to open after your alarm", "Toca para abrir después de la alarma"), tap = afterIntent(target))
        finish()
    }

    private fun notice(id: Int, title: String, text: String? = null, tap: Intent? = null) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel("after", tr("After the alarm", "Después de la alarma"),
                NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); enableVibration(false) }
            manager.createNotificationChannel(channel)
            val note = NotificationCompat.Builder(this, channel.id).setSmallIcon(R.drawable.notice)
                .setSilent(true).setContentTitle(title).setContentText(text).setAutoCancel(true)
            if (text != null) note.setStyle(NotificationCompat.BigTextStyle().bigText(text))
            if (tap == null) note.setTimeoutAfter(15_000)
            else note.setContentIntent(PendingIntent.getActivity(this, 712, tap,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            manager.notify("after", id, note.build())
        }
    }
}

private suspend fun Context.torchForMinute() {
    if (!exact() || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
    val camera = getSystemService(CameraManager::class.java)
    val id = camera.cameraIdList.firstOrNull {
        camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
    } ?: return
    // Arm the independent off switch first. If exact alarms are unavailable, leave the torch off.
    val off = PendingIntent.getBroadcast(this, 713, Intent(this, AfterTorchOff::class.java).setAction(id),
        PendingIntent.FLAG_IMMUTABLE)
    val alarms = getSystemService(AlarmManager::class.java)
    alarms.setExactAndAllowWhileIdle(
        AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 60_000, off)
    // A photo or QR challenge can take a moment to let go of the camera, which holds the light.
    repeat(15) {
        if (!idleForActions()) return alarms.cancel(off)
        try {
            return camera.setTorchMode(id, true)
        } catch (_: CameraAccessException) {
            delay(150)
        }
    }
    alarms.cancel(off)
}

class AfterTorchOff : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.action ?: return
        runCatching { context.getSystemService(CameraManager::class.java).setTorchMode(id, false) }
    }
}
