package app.bridgealarm

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Only the dedicated disposable emulator may exercise service failure with the screen off. */
class AlarmDeliveryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val engine = app.engine()
    private val service = ComponentName(app, SoundService::class.java)
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val audio = app.getSystemService(AudioManager::class.java)
    private val id = "lab-" + UUID.randomUUID()

    private fun row() = engine.data.value.alarms.find { it.id == id }

    private fun backup() = manager.activeNotifications.filter { it.id == BackupAlert.ID }

    private fun shell(cmd: String) =
        ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.uiAutomation.executeShellCommand(cmd),
            )
            .bufferedReader()
            .use { it.readText() }

    // A pending AudioHandler message can repeat a live player in dumpsys audio.
    private fun players() =
        audio.activePlaybackConfigurations.count {
            it.audioAttributes.usage == AudioAttributes.USAGE_ALARM
        }

    private fun awaitBackup() {
        var alerts = 0
        var streams = 0
        var consecutive = 0
        fun readings() =
            "Backup notifications=$alerts, alarm streams=$streams, channel enabled=${BackupAlert.enabled(app)}"
        waitFor(6000, details = ::readings) {
            alerts = backup().size
            streams = players()
            check(alerts <= 1 && streams <= 1) { readings() }
            consecutive = if (alerts == 1 && streams == 1) consecutive + 1 else 0
            consecutive >= 2
        }
    }

    private fun configure(value: Int) {
        app.packageManager.setComponentEnabledSetting(service, value, PackageManager.DONT_KILL_APP)
    }

    @Before
    fun isolated() {
        check(InstrumentationRegistry.getArguments().getString("isolated") == "yes")
        check(
            shell("getprop ro.kernel.qemu").trim() == "1" &&
                shell("dumpsys account").contains("Accounts: 0"),
        )
        check(app.packageName == "app.bridgealarm.dev" && app.exact())
        check(shell("cmd connectivity airplane-mode").trim() == "enabled")
        check(players() == 0)
    }

    @Test
    fun detectsOverlappingAlarmPlayers() {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        val tones = mutableListOf<MediaPlayer>()
        try {
            repeat(2) {
                val tone =
                    checkNotNull(
                        MediaPlayer.create(
                            app,
                            R.raw.chime,
                            attributes,
                            AudioManager.AUDIO_SESSION_ID_GENERATE,
                        ),
                    )
                tones += tone
                tone.isLooping = true
                tone.start()
                waitFor { players() == tones.size }
            }
            tones.first().stop()
            waitFor { players() == 1 }
        } finally {
            tones.forEach { it.release() }
        }
        waitFor { players() == 0 }
    }

    @Test fun independentAlertRecoversOnce() = failure(recover = true)

    @Test fun independentAlertClearsOnSnooze() = failure(snooze = true)

    @Test fun independentAlertClearsOnStop() = failure()

    @Test fun blockedNotificationsDoNotClaimBackupSound() = failure(denied = true)

    private fun failure(
        recover: Boolean = false,
        snooze: Boolean = false,
        denied: Boolean = false,
    ) {
        assertEquals(!denied, manager.areNotificationsEnabled())
        val original = app.packageManager.getComponentEnabledSetting(service)
        val db = Store.open(app.createDeviceProtectedStorageContext())
        val dao = db.records()
        try {
            check(
                dao.alarms().none {
                    it.state == State.RINGING ||
                        it.active && it.fire < System.currentTimeMillis() + 60000L
                },
            )
            configure(PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
            val at = System.currentTimeMillis() + 8000L
            dao.put(
                Alarm(
                    id,
                    "Studio practice",
                    at,
                    Task.PHRASE,
                    clock = "08:00",
                    phrase = "I am awake",
                ),
            )
            engine.refresh()
            waitFor(6500) { row()?.state == State.ARMED }
            shell("input keyevent 223")
            waitFor(3000) { "mWakefulness=Asleep" in shell("dumpsys power") }
            waitFor(16000) { engine.delivery.failed.value }
            assertEquals(State.RINGING, row()?.state)
            assertTrue(engine.prefs.getBoolean("audioStartFailed", false))
            if (denied) {
                assertFalse(BackupAlert.enabled(app))
                assertTrue(backup().isEmpty())
                assertEquals(0, players())
            } else {
                awaitBackup()
                assertTrue(BackupAlert.enabled(app))
                val posted = backup().single()
                assertEquals(BackupAlert.CHANNEL, posted.notification.channelId)
                assertTrue(posted.notification.flags and Notification.FLAG_INSISTENT != 0)
                instrumentation.runOnMainSync { engine.delivery.warn() }
                Thread.sleep(400)
                assertEquals(posted.postTime, backup().single().postTime)
                assertEquals(1, players())
                if (recover) {
                    waitFor(5000) {
                        "app.bridgealarm.RingActivity" in shell("dumpsys activity activities")
                    }
                    captureScreen("backup-alarm")
                    configure(original)
                    app.startForegroundService(Intent(app, SoundService::class.java))
                    waitFor(6500) {
                        !engine.delivery.failed.value && backup().isEmpty() && players() == 1
                    }
                    Thread.sleep(500)
                    assertEquals(1, players())
                }
            }
            if (snooze) {
                engine.snooze(id) {}
                waitFor { row()?.state == State.ARMED && row()?.snoozes == 1 }
            } else {
                engine.complete(id)
                waitFor { row()?.state == State.DONE }
            }
            waitFor(6000) { !engine.delivery.failed.value && backup().isEmpty() && players() == 0 }
        } finally {
            configure(original)
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            if (row()?.state == State.RINGING) engine.complete(id)
            if (row()?.active == true) engine.enabled(id, false)
            waitFor { row()?.state != State.RINGING && row()?.active != true }
            dao.get(id)?.let(dao::remove)
            engine.load()
            db.close()
        }
    }
}
