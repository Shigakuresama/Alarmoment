package app.bridgealarm

import android.content.ContentValues
import android.provider.MediaStore
import androidx.compose.ui.test.*
import androidx.test.filters.SdkSuppress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

@SdkSuppress(minSdkVersion = 29)
class StudioSceneTest : ToolFlow() {
    @Test
    fun dawnAndImportedPhotoCanBePreviewedAndRemoved() {
        val a = ui.activity
        val settings = engine.options
        val before = settings.read()
        check(!PersonalScene.exists(a))
        val resolver = a.contentResolver
        val uri =
            checkNotNull(
                resolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    ContentValues().apply {
                        put(
                            MediaStore.Images.Media.DISPLAY_NAME,
                            "Alarmoment-${System.currentTimeMillis()}.png",
                        )
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    },
                ),
            )
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { output ->
                a.resources.openRawResource(R.drawable.sunrise).use { it.copyTo(output) }
            }
            assertTrue(runBlocking { PersonalScene.choose(a, uri) })
            val stored = checkNotNull(runBlocking { PersonalScene.read(a) })
            assertTrue(stored.width in 1..1800 && stored.height in 1..1800)
            openTool("Alarm screen")
            skipGuide()
            choose("Dawn")
            assertEquals(AlarmFace.DAWN, settings.read().face)
            shot("scene-choices")
            choose("Preview full screen")
            ready("Exit practice")
            shot("dawn-scene")
            choose("Exit practice")
            choose("My photo")
            assertEquals(AlarmFace.PHOTO, settings.read().face)
            ui.activityRule.scenario.recreate()
            ready("Preview full screen")
            choose("Preview full screen")
            ready("Exit practice")
            shot("photo-scene")
            choose("Exit practice")
            choose("Remove photo")
            ready("Choose photo")
            assertFalse(PersonalScene.exists(a))
            assertEquals(AlarmFace.DAWN, settings.read().face)
        } finally {
            settings.save(before)
            if (PersonalScene.exists(a)) ui.runOnIdle { PersonalScene.remove(a) }
            resolver.delete(uri, null, null)
        }
    }
}
