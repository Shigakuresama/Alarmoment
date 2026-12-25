package app.bridgealarm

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
        try {
            withSceneMedia(
                a,
                "png",
                { output ->
                    a.resources.openRawResource(R.drawable.sunrise).use { it.copyTo(output) }
                },
            ) { uri ->
                assertTrue(runBlocking { PersonalScene.choose(a, uri) })
            }
            val stored = checkNotNull(runBlocking { PersonalScene.read(a) })
            assertTrue(stored.width in 1..1800 && stored.height in 1..1800)
            val thumb = checkNotNull(runBlocking { PersonalScene.read(a, thumbnail = true) })
            assertTrue(maxOf(thumb.width, thumb.height) <= 320)
            assertSame(thumb, runBlocking { PersonalScene.read(a, thumbnail = true) })
            openTool("Alarm screen")
            skipGuide()
            choose("Dawn")
            assertEquals(AlarmFace.DAWN, settings.read().face)
            shot("scene-choices")
            choose("Preview full screen")
            ready("Exit practice")
            // An invented name shows where the alarm's own goes.
            ui.onNodeWithText("Morning walk").assertIsDisplayed()
            shot("dawn-scene")
            choose("Exit practice")
            val names = hasText("Show the name on a locked phone") and isToggleable()
            reveal(names)
            ui.onNode(names).assertIsOn().performClick()
            waitFor { !settings.read().nameWhenLocked }
            ui.onNode(names).assertIsOff()
            shot("name-switch")
            choose("Preview full screen")
            ready("Exit practice")
            ui.onNodeWithText("Morning walk").assertDoesNotExist()
            choose("Exit practice")
            reveal(names)
            ui.onNode(names).performClick()
            waitFor { settings.read().nameWhenLocked }
            choose("Photo 1")
            waitFor { settings.read().face == AlarmFace.PHOTO }
            assertEquals(AlarmFace.PHOTO, settings.read().face)
            ui.activityRule.scenario.recreate()
            ready("Preview full screen")
            choose("Preview full screen")
            ready("Exit practice")
            shot("photo-scene")
            choose("Exit practice")
            choose("Remove 1")
            tap("Remove")
            waitFor { !PersonalScene.exists(a) }
            ready("Add photo or GIF")
            assertFalse(PersonalScene.exists(a))
            assertEquals(AlarmFace.DAWN, settings.read().face)
        } finally {
            settings.save(before)
            if (PersonalScene.exists(a)) PersonalScene.delete(a, settings.mediaId(""))
        }
    }
}
