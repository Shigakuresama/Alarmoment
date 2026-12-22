package app.bridgealarm

import android.content.ContentResolver
import android.content.ContextWrapper
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import androidx.compose.ui.test.*
import androidx.test.filters.SdkSuppress
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** A gently changing, single-pixel sky. No photographer, storage permission or network. */
private fun sky(frames: Int = 36): ByteArray {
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
        bytes(92 + shade, 134 - shade, 190, 70, 90, 120)
        bytes(2, 2, 0x44, 1, 0)
    }
    bytes(0x3b)
    return out.toByteArray()
}

class GifSceneTest : ToolFlow() {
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
            // Picking the same file again keeps the choice to hold it still.
            assertTrue(save(sky()))
            assertFalse(settings.scene(id).playGif)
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
