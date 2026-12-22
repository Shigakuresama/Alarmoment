package app.bridgealarm

import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.test.filters.SdkSuppress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

@SdkSuppress(minSdkVersion = 29)
class CategorySceneTest : ToolFlow() {
    private val training = Category("studio-ride", "Cycling", 0, "sport")
    private val work = Category("studio-work", "Work", 3, "work")
    private val row =
        Alarm(
            "studio-scene",
            "Early ride",
            System.currentTimeMillis() + 7_200_000L,
            Task.MATH,
            categoryId = training.id,
            clock = "07:30",
        )

    private fun cyclingPhotoVisible() {
        ready("Exit practice")
        waitFor(4500) { cyclingImageVisible() }
    }

    @Test
    fun selectingAndRemovingACategoryChangesOnlyItsOwnScreen() {
        skipGuide()
        val a = ui.activity
        val settings = engine.options
        val previous = settings.read()
        val owners = listOf("", training.id, work.id)
        check(owners.none { PersonalScene.exists(a, it) })
        check(engine.data.value.categories.none { it.id in owners })
        check(engine.data.value.alarms.none { it.active })
        val db = Store.open(a.createDeviceProtectedStorageContext())
        val dao = db.records()
        fun scheduled() = engine.data.value.alarms.singleOrNull { it.id == row.id }
        val original = SceneStore.items.value
        try {
            assertTrue(importTestImage(a, "", Color.rgb(220, 65, 90)))

            assertTrue(importTestImage(a, training.id, Color.rgb(20, 214, 113)))
            assertTrue(importTestImage(a, work.id, Color.rgb(41, 76, 230)))
            assertFalse(runBlocking { PersonalScene.choose(a, Uri.EMPTY, training.id) })
            assertTrue(owners.all { PersonalScene.exists(a, it) })
            dao.put(training)
            dao.put(work)
            dao.put(CategoryLink("test-ride", training.id))
            dao.put(row)
            engine.refresh()
            waitFor { scheduled()?.state == State.ARMED }
            openTool("Alarm screen")
            skipGuide()
            choose("Photo 1")
            waitFor { settings.read().face == AlarmFace.PHOTO }
            assertEquals(
                RingScene(AlarmFace.PHOTO, mediaId = settings.mediaId("")),
                settings.scene(training.id),
            )
            choose("Apply to")
            tap(work.name)
            choose("Midnight")
            assertEquals(RingScene(AlarmFace.MIDNIGHT, work.id), settings.scene(work.id))
            choose("Apply to")
            tap(training.name)
            ready("Use default · My photo")
            ui.onNodeWithText("Use default · My photo").assertIsSelected()
            choose("Focus")
            assertEquals(AlarmFace.FOCUS, settings.scene(training.id).face)
            choose("Use default · My photo")
            assertNull(settings.faceOverride(training.id))
            choose("Photo 2")
            waitFor { settings.faceOverride(training.id) == AlarmFace.PHOTO }
            ui.activityRule.scenario.recreate()
            ready(training.name)
            ui.onNodeWithText("Photo 2").assertIsSelected()
            shot("category-choices")
            val cycling =
                RingScene(AlarmFace.PHOTO, training.id, mediaId = settings.mediaId(training.id))
            assertEquals(cycling, settings.scene(training.id))
            val calendar = row.copy(source = "test-ride", categoryId = work.id)
            assertEquals(cycling, settings.scene(engine.data.value.category(calendar)!!.id))
            choose("Preview full screen")
            cyclingPhotoVisible()
            shot("category-photo")
            choose("Exit practice")
            tab("Alarms")
            ready("Scheduled on this phone")
            tap("Scheduled on this phone")
            reveal(hasContentDescription("Practice saved challenge"))
            act("Practice saved challenge")
            cyclingPhotoVisible()
            shot("category-alarm")
            choose("Exit practice")
            engine.saveCategory(training.copy(name = "Running"), setOf("test-ride"))
            waitFor { engine.data.value.category(row)?.name == "Running" }
            assertEquals(cycling, settings.scene(training.id))
            engine.removeCategory(training.id)
            waitFor { scheduled()?.categoryId == "" }
            assertEquals(State.ARMED, scheduled()?.state)
            assertEquals(row.fire, scheduled()?.fire)
            assertNull(engine.data.value.category(calendar))
            assertNull(settings.faceOverride(training.id))
            assertFalse(PersonalScene.exists(a, training.id))
            assertTrue(SceneStore.folder(a).media(cycling.mediaId).exists())
            assertTrue(PersonalScene.exists(a, work.id))
            assertTrue(PersonalScene.exists(a))
            assertEquals(
                RingScene(AlarmFace.PHOTO, mediaId = settings.mediaId("")),
                settings.scene(training.id),
            )
            assertEquals(RingScene(AlarmFace.MIDNIGHT, work.id), settings.scene(work.id))
        } finally {
            engine.modify(row.id, true)
            for (id in owners.drop(1)) engine.removeCategory(id)
            waitFor { scheduled() == null && engine.data.value.categories.none { it.id in owners } }
            settings.save(previous)
            (SceneStore.items.value - original.toSet()).forEach {
                PersonalScene.delete(a, it.mediaId)
            }
            db.close()
        }
    }
}
