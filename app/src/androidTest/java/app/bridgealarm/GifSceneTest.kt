package app.bridgealarm

import android.animation.ValueAnimator
import android.content.ContentResolver
import android.content.ContextWrapper
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.util.Base64
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** A gently changing, single-pixel sky. No photographer, storage permission or network. */
internal fun sky(frames: Int = 36, light: Boolean = false): ByteArray {
    val out = ByteArrayOutputStream()
    fun bytes(vararg values: Int) = values.forEach(out::write)
    out.write("GIF89a".toByteArray())
    bytes(1, 0, 1, 0, 0x80, 0, 0, 69, 100, 160, 68, 99, 159)
    bytes(0x21, 0xff, 11)
    out.write("NETSCAPE2.0".toByteArray())
    bytes(3, 1, 0, 0, 0, 0x21, 0xfe, 6)
    out.write("author".toByteArray())
    bytes(0)
    repeat(frames) { i ->
        val shade = (42 * sin(2.0 * PI * i / 36)).toInt()
        bytes(0x21, 0xf9, 4, 4, 8, 0, 0, 0)
        bytes(0x2c, 0, 0, 0, 0, 1, 0, 1, 0, 0x80)
        if (light) bytes(212 + shade, 212 - shade, 255, 70, 90, 120)
        else bytes(92 + shade, 134 - shade, 190, 70, 90, 120)
        bytes(2, 2, 0x44, 1, 0)
    }
    bytes(0x3b)
    return out.toByteArray()
}

/** Twelve lossless frames of a plain sky, the kind of file many sites save as a "GIF". */
internal val skyWebp: ByteArray =
    Base64.decode(
        "UklGRnwCAABXRUJQVlA4WAoAAAACAAAABwAABwAAQU5JTQYAAAD/////AABBTk1GKgAAAAAAAAAAAAcAAAcAAFAA" +
        "AAJWUDhMEQAAAC8HwAEAB1DDctW3/4GI6H8AAEFOTUYqAAAAAAAAAAAABwAABwAAUAAAAFZQOEwRAAAALwfAAQAH" +
        "ULnC1bf/gYjofwAAQU5NRioAAAAAAAAAAAAHAAAHAABQAAAAVlA4TBEAAAAvB8ABAAdQsQLWt/+BiOh/AABBTk1G" +
        "KgAAAAAAAAAAAAcAAAcAAFAAAABWUDhMEQAAAC8HwAEAB1CuGta3/4GI6H8AAEFOTUYqAAAAAAAAAAAABwAABwAA" +
        "UAAAAFZQOEwRAAAALwfAAQAHULEC1rf/gYjofwAAQU5NRioAAAAAAAAAAAAHAAAHAABQAAAAVlA4TBEAAAAvB8AB" +
        "AAdQucLVt/+BiOh/AABBTk1GKgAAAAAAAAAAAAcAAAcAAFAAAABWUDhMEQAAAC8HwAEAB1DDctW3/4GI6H8AAEFO" +
        "TUYqAAAAAAAAAAAABwAABwAAUAAAAFZQOEwRAAAALwfAAQAHUM0i1bf/gYjofwAAQU5NRioAAAAAAAAAAAAHAAAH" +
        "AABQAAAAVlA4TBEAAAAvB8ABAAdQ1eLUt/+BiOh/AABBTk1GKgAAAAAAAAAAAAcAAAcAAFAAAABWUDhMEQAAAC8H" +
        "wAEAB1DYytS3/4GI6H8AAEFOTUYqAAAAAAAAAAAABwAABwAAUAAAAFZQOEwRAAAALwfAAQAHUNXi1Lf/gYjofwAA" +
        "QU5NRioAAAAAAAAAAAAHAAAHAABQAAAAVlA4TBEAAAAvB8ABAAfQzR7Vt/+BiOh/AAA=",
        Base64.DEFAULT,
    )

class GifSceneTest : ToolFlow() {
    private val category = Category("studio-sky", "Evening", 3, "personal")

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation()
                    .uiAutomation
                    .executeShellCommand(command),
            )
            .bufferedReader()
            .use { it.readText().trim() }

    /** Saves [file] for a category of its own, opens the practice alarm and cleans up. */
    @RequiresApi(29)
    private fun withClip(file: ByteArray, format: String = "gif", body: (String) -> Unit) {
        check(
            shell("getprop ro.kernel.qemu") == "1" &&
                shell("dumpsys account").contains("Accounts: 0") &&
                ui.activity.packageName == "app.bridgealarm.dev",
        )
        val id = category.id
        val context = ui.activity.applicationContext
        val previous = engine.options.read()
        val before = SceneStore.items.value.map { it.mediaId }
        check(engine.data.value.categories.none { it.id == id })
        try {
            engine.options.save(previous.copy(face = AlarmFace.DAWN, backgroundMotion = true))
            engine.saveCategory(category, emptySet())
            waitFor { engine.data.value.categories.any { it.id == id } }
            assertTrue(add(file, format))
            engine.options.setFaceOverride(id, AlarmFace.PHOTO)
            body(id)
        } finally {
            engine.options.save(previous)
            engine.removeCategory(id)
            waitFor { engine.data.value.categories.none { it.id == id } }
            SceneStore.items.value
                .filterNot { it.mediaId in before }
                .forEach { PersonalScene.delete(context, it.mediaId) }
        }
    }

    @RequiresApi(29)
    private fun add(file: ByteArray, format: String = "gif") =
        withSceneMedia(ui.activity.applicationContext, format, { it.write(file) }) {
            runBlocking { PersonalScene.choose(ui.activity.applicationContext, it, category.id) }
        }

    private fun openPractice() {
        openTool("Alarm screen")
        skipGuide()
        choose("Apply to")
        tap(category.name)
        choose("Preview full screen")
        ready("Exit practice")
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun aClipKeepsPlayingInBatterySaver() =
        withClip(sky()) {
            val dark = isDark()
            fun saver(on: Boolean) = shell("settings put global low_power ${if (on) 1 else 0}")
            try {
                shell("cmd battery unplug")
                // Android refuses Battery Saver, for good, while it still counts the phone as charging.
                waitFor { "mIsPowered=false" in shell("dumpsys power") }
                // Battery Saver also makes the phone dark, and that restarts the screen.
                changeColors(dark = true) { saver(on = true) }
                val power = ui.activity.getSystemService(PowerManager::class.java)
                waitFor { power.isPowerSaveMode }
                openPractice()
                expectMovement()
                backgroundButton("Pause background")
                expectStill()
                choose("Exit practice")
                changeColors(dark) { saver(on = false) }
            } finally {
                saver(on = false)
                shell("cmd battery reset")
            }
        }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun theSampleClockStaysReadableOnALightClip() =
        withClip(sky(light = true)) {
            openTool("Alarm screen")
            skipGuide()
            choose("Apply to")
            tap(category.name)
            val option = hasText("GIF", substring = true) and isSelected()
            reveal(option)
            // Beside the white digits, in the middle of the picture.
            fun beside() =
                ui.onNode(option).captureToImage().toPixelMap().let { it[it.width / 8, it.height / 3] }
            val first = beside()
            waitFor { abs(beside().red - first.red) > .04f }
            shot("gif-option")
            repeat(5) {
                val color = beside()
                assertTrue("White digits on $color", color.blue < .75f)
                Thread.sleep(100)
            }
        }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun aClipPlaysWithAndroidAnimationsOff() =
        withClip(sky()) {
            val before = shell("settings get global animator_duration_scale")
            try {
                shell("settings put global animator_duration_scale 0")
                waitFor { !ValueAnimator.areAnimatorsEnabled() }
                openPractice()
                expectMovement()
                backgroundButton("Pause background")
                expectStill()
                choose("Exit practice")
            } finally {
                shell("settings put global animator_duration_scale 1.0")
                if (before == "null") shell("settings delete global animator_duration_scale")
            }
        }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun addingAStillClipAgainPlaysIt() =
        withClip(sky()) { id ->
            PersonalScene.approve(ui.activity, engine.options.mediaId(id), false)
            assertFalse(engine.options.scene(id).playGif)
            assertTrue(add(sky()))
            assertTrue(engine.options.scene(id).playGif)
        }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun anAnimatedWebpPlays() =
        withClip(skyWebp, "webp") { id ->
            assertEquals(true, engine.options.gifPlayback(id))
            openPractice()
            expectMovement()
            choose("Exit practice")
        }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun aClipWithTheWrongFileTypeStillPlays() =
        withClip(sky(), "jpeg") { id ->
            assertEquals(true, engine.options.gifPlayback(id))
            assertTrue(add(skyWebp, "gif"))
            assertEquals(true, engine.options.gifPlayback(id))
        }

    @Test
    fun nativeDecoderAcceptsTheCleanedClipWithoutItsMetadata() {
        val bytes = SceneGif(sky().inputStream()).clean()
        assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("author"))
        val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        val art = ImageDecoder.decodeDrawable(source)
        assertTrue(art is AnimatedImageDrawable)
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun thumbnailRecoveryKeepsAnImportButRemovalCancelsIt() {
        val context = ui.activity.applicationContext
        val id = "studio-recovery"
        check(!PersonalScene.exists(context, id))
        val settings = engine.options
        try {
            withSceneMedia(context, "gif", { it.write(sky()) }) { uri ->
                // Resolve the URI after choose captures its version and before it writes the file.
                fun importWhile(action: () -> Unit): Boolean {
                    val picker =
                        object : ContextWrapper(context) {
                            override fun getContentResolver(): ContentResolver {
                                action()
                                return super.getContentResolver()
                            }
                        }
                    return runBlocking { PersonalScene.choose(picker, uri, id) }
                }
                assertTrue(runBlocking { PersonalScene.choose(context, uri, id) })
                val original = checkNotNull(settings.gifId(id))

                assertTrue(
                    importWhile {
                        assertNotNull(
                            runBlocking { PersonalScene.read(context, id, thumbnail = true) },
                        )
                        assertEquals(original, settings.gifId(id))
                    },
                )
                assertEquals(original, settings.gifId(id))
                assertEquals(true, settings.gifPlayback(id))
                assertFalse(importWhile { PersonalScene.delete(context, settings.mediaId(id)) })
                assertFalse(PersonalScene.exists(context, id))
                assertNull(settings.gifPlayback(id))
            }
        } finally {
            PersonalScene.delete(context, settings.mediaId(id))
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun newClipsPlayAndTheSwitchHoldsThemStill() {
        val settings = engine.options
        val previous = settings.read()
        val category = Category("studio-sky", "Evening", 3, "personal")
        val id = category.id
        val context = ui.activity.applicationContext
        check(!PersonalScene.exists(context, id))
        check(engine.data.value.categories.none { it.id == id })
        val before = SceneStore.items.value.map { it.mediaId }
        fun save(gif: ByteArray) =
            withSceneMedia(context, "gif", { it.write(gif) }) {
                runBlocking { PersonalScene.choose(context, it, id) }
            }
        try {
            settings.save(previous.copy(face = AlarmFace.DAWN, backgroundMotion = true))
            engine.saveCategory(category, emptySet())
            waitFor { engine.data.value.categories.any { it.id == id } }
            assertTrue(save(sky(1)))
            assertNull(settings.gifPlayback(id))
            assertNotNull(runBlocking { PersonalScene.read(context, id) })
            assertTrue(save(sky()))
            assertEquals(true, settings.gifPlayback(id))
            assertNotNull(runBlocking { PersonalScene.read(context, id, true) })
            openTool("Alarm screen")
            skipGuide()
            choose("Apply to")
            tap(category.name)
            choose("GIF 2")
            waitFor { settings.faceOverride(id) == AlarmFace.PHOTO }
            assertFalse(settings.scene().playGif)
            assertTrue(settings.scene(id).playGif)
            val play = hasText("Play this GIF") and isToggleable()
            reveal(play)
            ui.onNode(play).assertIsOn()
            ui.onNode(play).performClick()
            waitFor { !settings.scene(id).playGif }
            ui.onNode(play).assertIsOff()
            choose("Preview full screen")
            ready("Exit practice")
            ui.onNodeWithContentDescription("Pause background").assertDoesNotExist()
            expectStill()
            choose("Exit practice")
            reveal(play)
            ui.onNode(play).performClick()
            waitFor { settings.scene(id).playGif }
            ui.onNode(play).assertIsOn()
            shot("gif-settings")
            assertTrue(settings.scene(id).playGif)
            val originalId = checkNotNull(settings.gifId(id))
            assertFalse(save(sky(181)))
            assertFalse(save(sky().apply { this[lastIndex - 2] = 0 }))
            assertEquals(originalId, settings.gifId(id))
            assertNotNull(runBlocking { PersonalScene.animation(context, id) })
            assertTrue(settings.scene(id).playGif)
            ui.activityRule.scenario.recreate()
            ready(category.name)
            choose("Preview full screen")
            ready("Exit practice")
            expectMovement()
            shot("gif-live")
            backgroundButton("Pause background")
            expectStill()
            backgroundButton("Resume background")
            expectMovement()
            choose("Exit practice")
            assertTrue(save(sky()))
            assertEquals(originalId, settings.gifId(id))
            assertTrue(settings.scene(id).playGif)
            assertTrue(save(sky(35)))
            assertNotEquals(originalId, settings.gifId(id))
            assertNotNull(runBlocking { PersonalScene.animation(context, id) })
            assertTrue(settings.scene(id).playGif)
            choose("Remove 3")
            tap("Remove")
            waitFor { !PersonalScene.exists(context, id) }
            ready("Add photo or GIF")
            assertNull(settings.gifPlayback(id))
            assertNull(settings.faceOverride(id))
            assertFalse(PersonalScene.exists(context, id))
            assertTrue(save(sky()))
            engine.removeCategory(id)
            waitFor { engine.data.value.categories.none { it.id == id } }
            assertNull(settings.gifPlayback(id))
            assertFalse(PersonalScene.exists(context, id))
        } finally {
            settings.save(previous)
            engine.removeCategory(id)
            waitFor { engine.data.value.categories.none { it.id == id } }
            SceneStore.items.value
                .filterNot { it.mediaId in before }
                .forEach { PersonalScene.delete(context, it.mediaId) }
        }
    }
}
