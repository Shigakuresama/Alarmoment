package app.bridgealarm

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import org.junit.Assert.*
import org.junit.Test

/** Only the dedicated disposable emulator may exercise service failure with the screen off. */
class AlarmDeliveryTest : AlarmPhone() {
    private val service = ComponentName(app, SoundService::class.java)

    private fun backup() = manager.activeNotifications.filter { it.id == BackupAlert.ID }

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
            // The four-second default tone must loop at least twice before reaching full gain.
            // Checking only the first three seconds missed decoder failures on Android 9.
            val fade = checkNotNull(AlarmRamp.from(10, 1))
            val shaper = fade.attach(media)
            try {
                media.start()
                val start = shaper.volume
                assertTrue("Initial player gain $start", start in .005f..0.03f)
                waitFor(8000, { "Player gain ${shaper.volume}" }) { shaper.volume in .06f..0.8f }
                val middle = shaper.volume
                assertTrue(middle > start)
                waitFor(12500, { "Player gain ${shaper.volume}" }) { shaper.volume >= .99f }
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

    @Test fun silentRingerBackAndHomeKeepOneLiveChallenge() = mutedPhone(alarmsOnly = false)

    @Test fun alarmsOnlyDoNotDisturbAllowsTheChallenge() = mutedPhone(alarmsOnly = true)

    private fun mutedPhone(alarmsOnly: Boolean) {
        // Only disposable emulators. A silent ringer and Do Not Disturb are different settings.
        val capture = if (alarmsOnly) "dnd" else "silent"
        check(manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL)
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
            if (alarmsOnly) shell("cmd notification set_dnd alarms")
            else shell("cmd audio set-ringer-mode SILENT")
            waitFor {
                audio.ringerMode == AudioManager.RINGER_MODE_SILENT &&
                    (!alarmsOnly ||
                        manager.currentInterruptionFilter ==
                            NotificationManager.INTERRUPTION_FILTER_ALARMS)
            }
            assertEquals(level, audio.getStreamVolume(AudioManager.STREAM_ALARM))
            engine.options.save(original.copy(fadeSeconds = 15, quiet = true))
            sleepBeforeScheduling()
            val at = System.currentTimeMillis() + 8000L
            dao.put(Alarm(id, "Studio alarm", at, Task.MATH, clock = "08:00"))
            engine.refresh()
            waitFor(6500) { row()?.state == State.ARMED }
            confirmSleepingAfterScheduling()
            // Count from when the alarm is due, not from when the phone fell asleep: on the
            // software-rendered CI emulator waking and focusing the alarm can take ~11 s.
            waitForRingingWindow(maxOf(8000L, at + 17_000L - System.currentTimeMillis()))
            assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
            assertEquals(level, audio.getStreamVolume(AudioManager.STREAM_ALARM))
            val note = checkNotNull(foreground())
            assertEquals(Notification.CATEGORY_ALARM, note.category)
            assertNotNull(note.contentIntent)
            assertNotNull(note.fullScreenIntent)
            val action = note.actions.single()
            assertEquals("Open challenge", action.title.toString())
            assertEquals(note.contentIntent, action.actionIntent)
            assertNotEquals(note.fullScreenIntent, action.actionIntent)
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                assertTrue(action.actionIntent.isActivity)
                assertTrue(note.fullScreenIntent.isActivity)
            }
            assertFalse(
                note.extras
                    .getCharSequence(Notification.EXTRA_TEXT)
                    .toString()
                    .contains("Studio alarm"),
            )
            assertTrue(note.flags and Notification.FLAG_ONGOING_EVENT != 0)
            assertTrue(backup().isEmpty())
            waitFor { shownEquation() != null }
            val question = checkNotNull(shownEquation())
            captureScreen("$capture-locked")
            shell("wm dismiss-keyguard")
            waitForRingingWindow()
            shell("input keyevent 4")
            instrumentation.waitForIdleSync()
            Thread.sleep(600)
            assertTrue("Back must keep the live challenge in front", challengeVisible())
            assertTrue(ringing())
            enterAnswer("0")
            waitFor { engine.audio.pausedFor(id) && players() == 0 }
            shell("input keyevent 3")
            waitFor(5000) { !challengeVisible() }
            waitFor(5000, { "Leaving should end the typing pause" }) {
                !engine.audio.pausedFor(id) && ringing()
            }
            assertNotNull(foreground())
            shell(
                "am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n app.bridgealarm.dev/app.bridgealarm.MainActivity",
            )
            waitForRingingWindow(8000)
            assertEquals(1, engine.data.value.ringing.size)
            waitFor {
                shownEquation() == question &&
                    liveNode { it.isEditable && it.text?.toString()?.contains("0") == true } != null
            }
            captureScreen("$capture-resumed")
            // Restoring focus alone keeps the sound. A real tap on the focused box quiets it.
            Thread.sleep(600)
            assertFalse(engine.audio.pausedFor(id))
            val box = android.graphics.Rect()
            checkNotNull(liveNode { it.isEditable }).getBoundsInScreen(box)
            shell("input tap ${box.centerX()} ${box.centerY()}")
            waitFor { engine.audio.pausedFor(id) && players() == 0 }
            enterAnswer("00")
            waitFor { engine.audio.pausedFor(id) && players() == 0 }
            assertTrue(challengeVisible())
            assertEquals(AudioManager.RINGER_MODE_SILENT, audio.ringerMode)
            assertEquals(level, audio.getStreamVolume(AudioManager.STREAM_ALARM))
            enterAnswer(solveEquation(question))
            waitFor { row()?.state == State.DONE && players() == 0 && foreground() == null }
            waitFor { !challengeVisible() }
        } finally {
            if (row()?.state == State.RINGING) engine.complete(id)
            if (row()?.active == true) engine.enabled(id, false)
            engine.options.save(original)
            if (alarmsOnly) shell("cmd notification set_dnd off")
            else shell("cmd audio set-ringer-mode NORMAL")
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            waitFor { row()?.state != State.RINGING && row()?.active != true && players() == 0 }
            dao.get(id)?.let(dao::remove)
            engine.load()
            db.close()
            waitFor {
                audio.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
                    manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
            }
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
            sleepBeforeScheduling()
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
            confirmSleepingAfterScheduling()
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
