package app.bridgealarm

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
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
    fun gradualVolumeReachesFullPlayerGainWithoutChangingTheAlarmStream() {
        val level = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        val media =
            checkNotNull(
                MediaPlayer.create(app, R.raw.chime, attrs, AudioManager.AUDIO_SESSION_ID_GENERATE),
            )
        try {
            media.isLooping = true
            val fade = checkNotNull(AlarmRamp.from(3, 1))
            val shaper = fade.attach(media)
            try {
                media.start()
                val start = shaper.volume
                assertTrue("Initial player gain $start", start in .005f..0.03f)
                waitFor(4500, { "Player gain ${shaper.volume}" }) { shaper.volume in .06f..0.8f }
                val middle = shaper.volume
                assertTrue(middle > start)
                waitFor(6000, { "Player gain ${shaper.volume}" }) { shaper.volume >= .99f }
                assertEquals(level, audio.getStreamVolume(AudioManager.STREAM_ALARM))
                assertEquals(1, players())
                assertTrue(media.isPlaying)
                media.stop()
            } finally {
                shaper.close()
            }
        } finally {
            media.release()
        }
        waitFor { players() == 0 }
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

    private fun liveNode(where: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (where(node)) return node
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                find(child)?.let {
                    return it
                }
            }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
    }

    private fun shownEquation() = liveNode {
        equation.matches(it.text?.toString().orEmpty())
    }
        ?.text
        ?.toString()

    private fun enterAnswer(answer: String) {
        val field = checkNotNull(liveNode { it.isEditable })
        assertTrue(
            field.performAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT,
                Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        answer,
                    )
                },
            ),
        )
    }

    private fun challengeVisible(): Boolean {
        var visible = false
        instrumentation.runOnMainSync {
            visible =
                ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED)
                    .any { it is RingActivity && !it.isFinishing && it.hasWindowFocus() }
        }
        return visible
    }

    /** A fresh Android 16 emulator shows its swipe tutorial the first time bars are hidden. */
    private fun waitForImmersiveWindow() {
        var stable = 0
        var focus = ""
        waitFor(12000, { "Last focus $focus" }) {
            focus =
                shell("dumpsys window displays")
                    .lineSequence()
                    .firstOrNull { "mCurrentFocus" in it }
                    .orEmpty()
            if ("ImmersiveModeConfirmation" in focus) {
                val root = instrumentation.uiAutomation.rootInActiveWindow
                val button =
                    root?.findAccessibilityNodeInfosByText("Got it")?.firstOrNull { it.isClickable }
                button?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            stable = if ("RingActivity" in focus && challengeVisible()) stable + 1 else 0
            stable >= 9
        }
    }

    @Test
    fun silentRingerBackAndHomeKeepOneLiveChallenge() {
        // Isolated API 36 AVD only. Never touch a real phone or its alarm volume.
        check(app.full() && manager.areNotificationsEnabled())
        check(audio.ringerMode == AudioManager.RINGER_MODE_NORMAL)
        val level = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        check(level > 0)
        val original = engine.options.read()
        val db = Store.open(app.createDeviceProtectedStorageContext())
        val dao = db.records()
        fun ringing() = row()?.state == State.RINGING && players() == 1
        fun foreground() = manager.activeNotifications.singleOrNull { it.id == 78 }?.notification
        try {
            check(
                dao.alarms().none {
                    it.state == State.RINGING ||
                        it.active && it.fire < System.currentTimeMillis() + 60_000
                },
            )
            shell("cmd audio set-ringer-mode SILENT")
            waitFor { audio.ringerMode == AudioManager.RINGER_MODE_SILENT }
            assertEquals(level, audio.getStreamVolume(AudioManager.STREAM_ALARM))
            engine.options.save(original.copy(fadeSeconds = 15, quiet = true))
            val at = System.currentTimeMillis() + 8000L
            dao.put(Alarm(id, "Studio alarm", at, Task.MATH, clock = "08:00"))
            engine.refresh()
            waitFor(6500) { row()?.state == State.ARMED }
            shell("input keyevent 223")
            waitFor(3000) { "mWakefulness=Asleep" in shell("dumpsys power") }
            waitFor(17000, { "locked, state=${row()?.state}, streams=${players()}" }) {
                ringing() && challengeVisible()
            }
            assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
            assertEquals(level, audio.getStreamVolume(AudioManager.STREAM_ALARM))
            val note = checkNotNull(foreground())
            assertEquals(Notification.CATEGORY_ALARM, note.category)
            assertNotNull(note.contentIntent)
            assertNotNull(note.fullScreenIntent)
            assertTrue(note.flags and Notification.FLAG_ONGOING_EVENT != 0)
            assertTrue(backup().isEmpty())
            waitForImmersiveWindow()
            waitFor { shownEquation() != null }
            val question = checkNotNull(shownEquation())
            captureScreen("silent-locked")
            shell("wm dismiss-keyguard")
            waitForImmersiveWindow()
            shell("input keyevent 4")
            instrumentation.waitForIdleSync()
            Thread.sleep(600)
            assertTrue("Back must keep the live challenge in front", challengeVisible())
            assertTrue(ringing())
            enterAnswer("0")
            waitFor { engine.audio.quiet.value && players() == 0 }
            shell("input keyevent 3")
            waitFor(5000) { !challengeVisible() }
            waitFor(5000, { "Leaving should end the typing pause" }) {
                !engine.audio.quiet.value && ringing()
            }
            assertNotNull(foreground())
            shell(
                "am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n app.bridgealarm.dev/app.bridgealarm.MainActivity",
            )
            waitFor(8000) { ringing() && challengeVisible() }
            assertEquals(1, engine.data.value.ringing.size)
            waitForImmersiveWindow()
            waitFor {
                shownEquation() == question &&
                    liveNode { it.isEditable && it.text?.toString()?.contains("0") == true } != null
            }
            captureScreen("silent-resumed")
            assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
            assertEquals(level, audio.getStreamVolume(AudioManager.STREAM_ALARM))
            enterAnswer(solveEquation(question))
            waitFor { row()?.state == State.DONE && players() == 0 && foreground() == null }
            waitFor { !challengeVisible() }
        } finally {
            if (row()?.state == State.RINGING) engine.complete(id)
            if (row()?.active == true) engine.enabled(id, false)
            engine.options.save(original)
            shell("cmd audio set-ringer-mode NORMAL")
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            waitFor { row()?.state != State.RINGING && row()?.active != true && players() == 0 }
            dao.get(id)?.let(dao::remove)
            engine.load()
            db.close()
        }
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
