package app.bridgealarm

import android.Manifest
import android.app.NotificationManager
import android.app.UiAutomation
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.time.LocalTime
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

/** Isolated, unlocked test phone with notifications and exact alarms allowed, and its sound off. */
class AfterTest : PhoneFlow() {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun start(actions: AfterActions, title: String = "Walk") =
        ui.runOnUiThread { startAfter(ui.activity, actions, title) }

    private fun running(): Boolean {
        var found = false
        instrumentation.runOnMainSync {
            val stages = ActivityLifecycleMonitorRegistry.getInstance()
            found = stages.getActivitiesInStage(Stage.RESUMED).any { it is AfterActivity }
        }
        return found
    }

    @Test
    fun manualEditPreservesActionsAndAssistantStartsEmpty() {
        val id = UUID.randomUUID().toString()
        val name = "Read " + id.take(8)
        val clock = LocalTime.now().plusHours(3).toString().take(5)
        val actions = AfterActions(speak = true).encode()
        fun row() = engine.data.value.alarms.find { it.id == id }
        try {
            engine.manual(
                id,
                "Read",
                clock,
                0,
                Task.MATH,
                null,
                "",
                ManualPhrase.FIXED,
                "Read now",
                after = actions,
            )
            waitFor { row()?.after == actions && engine.manualSave.value?.pending == false }
            engine.manual(
                UUID.randomUUID().toString(),
                "Walk",
                clock,
                0,
                Task.MATH,
                id,
                "",
                ManualPhrase.FIXED,
                "Walk now",
            )
            waitFor { row()?.title == "Walk" }
            assertEquals(actions, row()?.after)
            engine.manualBatch(listOf(AlarmIdea(name, clock, 0, Task.MATH, true)))
            waitFor { engine.data.value.alarms.any { it.title == name } }
            assertEquals("", engine.data.value.alarms.single { it.title == name }.after)
        } finally {
            engine.removeBatch(
                engine.data.value.alarms.filter { it.id == id || it.title == name }.map { it.id },
            )
        }
    }

    @Test
    fun tryRoutinePostsSilentNamedNotification() {
        val audio = ui.activity.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val original = audio.getStreamVolume(stream)
        val maximum = audio.getStreamMaxVolume(stream)
        val percent = if (original > maximum / 2) 30 else 60
        val expected = (maximum * percent / 100f).roundToInt()
        assertNotEquals(original, expected)
        assertEquals(
            android.content.pm.PackageManager.PERMISSION_DENIED,
            ui.activity.checkSelfPermission(android.Manifest.permission.MODIFY_AUDIO_SETTINGS),
        )
        val manager = ui.activity.getSystemService(NotificationManager::class.java)
        val name = "Read " + UUID.randomUUID().toString().take(8)
        try {
            ui.runOnUiThread {
                startAfter(ui.activity, AfterActions(routine = name, volume = percent), "Walk")
            }
            waitFor {
                manager.activeNotifications.any {
                    it.tag == "after" && it.notification.extras.getString("android.title") == name
                }
            }
            assertEquals(expected, audio.getStreamVolume(stream))
            assertNull(manager.getNotificationChannel("after").sound)
        } finally {
            manager.cancel("after", 1)
            audio.setStreamVolume(stream, original, 0)
            assertEquals(original, audio.getStreamVolume(stream))
        }
    }

    /**
     * Lifting the phone off its stand turns the screen while the time is being said. Entering the
     * PIN with the phone on its side does too. Starting over there would drop what is left to do.
     */
    @Test
    fun turningThePhoneDoesNotStartOver() {
        val automation = instrumentation.uiAutomation
        val audio = ui.activity.getSystemService(AudioManager::class.java)
        val settings = "com.android.settings"
        val started = AtomicInteger()
        val count = ActivityLifecycleCallback { activity, stage ->
            if (activity is AfterActivity && stage == Stage.CREATED) started.incrementAndGet()
        }
        val stages = ActivityLifecycleMonitorRegistry.getInstance()
        fun opened() = automation.rootInActiveWindow?.packageName == settings
        fun speaking() =
            audio.activePlaybackConfigurations.any {
                it.audioAttributes.contentType == AudioAttributes.CONTENT_TYPE_SPEECH
            }
        stages.addLifecycleCallback(count)
        try {
            start(AfterActions(speak = true, app = settings), "Walk around the park before lunch")
            // A phone without an offline voice says nothing and opens the app at once.
            waitFor(25_000) { speaking() || opened() }
            assertTrue(automation.setRotation(UiAutomation.ROTATION_FREEZE_90))
            waitFor(25_000, match = ::opened)
            assertEquals(1, started.get())
        } finally {
            stages.removeLifecycleCallback(count)
            automation.executeShellCommand("am force-stop $settings").close()
            automation.setRotation(UiAutomation.ROTATION_FREEZE_0)
            automation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        }
    }

    @Test
    fun aMissingAppIsExplainedInsteadOfOfferedAgain() {
        val manager = ui.activity.getSystemService(NotificationManager::class.java)
        fun shown() = manager.activeNotifications.filter { it.tag == "after" }
        try {
            start(AfterActions(app = "com.example.missing"))
            waitFor { shown().isNotEmpty() }
            assertEquals(
                "Nothing opened after your alarm",
                shown().single().notification.extras.getString("android.title"),
            )
        } finally {
            shown().forEach { manager.cancel(it.tag, it.id) }
        }
    }

    /** A photo or QR challenge lets go of the camera a moment after its alarm stops. */
    @Test
    fun theLightWaitsForTheChallengeCamera() {
        val app = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.CAMERA)
        val cameras = app.getSystemService(CameraManager::class.java)
        val main = Handler(Looper.getMainLooper())
        val opened = CompletableFuture<CameraDevice>()
        val lit = CompletableFuture<String>()
        val light =
            object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(id: String, enabled: Boolean) {
                    if (enabled) lit.complete(id)
                }
            }
        cameras.registerTorchCallback(light, main)
        try {
            cameras.openCamera(
                cameras.cameraIdList.first(),
                object : CameraDevice.StateCallback() {
                    override fun onOpened(device: CameraDevice) { opened.complete(device) }
                    override fun onDisconnected(device: CameraDevice) = device.close()
                    override fun onError(device: CameraDevice, error: Int) = device.close()
                },
                main,
            )
            val camera = opened.get(10, TimeUnit.SECONDS)
            start(AfterActions(flash = true))
            waitFor(match = ::running)
            Thread.sleep(400)
            assertFalse(lit.isDone)
            camera.close()
            cameras.setTorchMode(lit.get(5, TimeUnit.SECONDS), false)
        } finally {
            opened.getNow(null)?.close()
            cameras.unregisterTorchCallback(light)
        }
    }
}
