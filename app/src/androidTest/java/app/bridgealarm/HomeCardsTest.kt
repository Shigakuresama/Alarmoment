package app.bridgealarm

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

/** Home on a disposable phone with exact alarms and notifications allowed. */
class HomeCardsTest : ToolFlow() {
    private val run = Category("qa-home-run", "Running", 2, "sport")
    private val garden = Category("qa-home-garden", "Garden", 0, "leaf")
    private val studio = Category("qa-home-studio", "Studio", 3, "paint")
    private val categories = listOf(garden, run, studio)
    private val tomorrow: LocalDateTime = LocalDate.now().plusDays(1).atTime(7, 0)

    private fun alarm(name: String, at: LocalDateTime, category: Category?, task: Task) =
        Alarm(
            "qa-home-" + name.lowercase().replace(' ', '-'),
            name,
            at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            task,
            clock = at.toLocalTime().toString(),
            scheduledDay = at.toLocalDate().toEpochDay(),
            categoryId = category?.id.orEmpty(),
        )

    private val upcoming =
        listOf(
            alarm("Early run", tomorrow, run, Task.MATH),
            alarm("Stretch", tomorrow.plusMinutes(40), run, Task.SIMPLE),
            alarm("Water the plants", tomorrow.plusHours(2), garden, Task.PHOTO),
            alarm("Open the studio", tomorrow.plusHours(3), studio, Task.MEMORY),
            alarm("Pack a snack", tomorrow.plusHours(4), null, Task.PHRASE),
        )

    private fun past(name: String, hours: Long, state: State): Alarm {
        val row = alarm(name, LocalDateTime.now().minusHours(hours), null, Task.MATH)
        return row.copy(state = state, completedAt = if (state == State.DONE) row.fire else 0)
    }

    private val finished =
        listOf(
            past("Take a break", 3, State.DONE),
            past("Feed the fish", 5, State.MISSED),
        )

    private val order
        get() = engine.prefs.getString("home.categoryOrder", null)

    private fun seeded(body: () -> Unit) {
        val prefs = engine.prefs
        fun clean() =
            prefs.edit()
                .remove("home.categoryOrder")
                .remove("home.foldedCategoryIds")
                .putString("home.layout", "CARDS")
                .putBoolean("home.groupByCategory", false)
                .commit()
        check(engine.data.value.alarms.isEmpty() && engine.data.value.categories.isEmpty())
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        val dao = db.records()
        try {
            skipGuide()
            engine.options.setFaceOverride(run.id, AlarmFace.MIDNIGHT)
            categories.forEach(dao::put)
            (upcoming + finished).forEach(dao::put)
            engine.refresh()
            waitFor { engine.data.value.alarms.count { it.state == State.ARMED } == upcoming.size }
            body()
        } finally {
            upcoming.forEach { engine.modify(it.id, true) }
            waitFor { engine.data.value.alarms.none { it.active } }
            finished.forEach(dao::remove)
            categories.forEach { engine.removeCategory(it.id) }
            engine.refresh()
            waitFor { engine.data.value.alarms.isEmpty() && engine.data.value.categories.isEmpty() }
            db.close()
            clean()
        }
    }

    private fun group() {
        reveal(hasContentDescription("View and sort"))
        ui.onNodeWithContentDescription("View and sort").performClick()
        ready("Apply view")
        choose("Group by category")
        shot("home-view-options")
        tap("Apply view")
        ready("Next on this phone")
    }

    private fun heading(name: String) =
        ui.onNode(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

    private fun headings(): List<String> =
        ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
            .fetchSemanticsNodes()
            .filter { it.config.getOrNull(SemanticsProperties.Heading) != null }
            // A heading below the screen has no visible bounds, but it has a position.
            .sortedBy { it.positionInRoot.y }
            .map { it.config[SemanticsProperties.Text].first().text }

    private fun revealHeading(name: String) =
        reveal(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

    /** Android restores the list where it was, so the page header may be above the screen. */
    private fun recreated() {
        ui.activityRule.scenario.recreate()
        waitFor {
            engine.data.value.ready &&
                countWhileResumed { ui.onAllNodes(hasScrollToIndexAction()) } == 1
        }
    }

    private fun moves(name: String) =
        heading(name).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aHeldCategoryMovesAndEveryListKeepsItsNewPlace() = seeded {
        group()
        reveal(hasText("Hold one to move it"))
        revealHeading("Studio")
        val fires = engine.data.value.alarms.associate { it.id to it.fire }
        val before = heading("Studio").fetchSemanticsNode().boundsInRoot
        heading("Studio").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 120)
            moveBy(Offset(0f, -2f))
        }
        ui.waitForIdle()
        // The categories fold around the finger, and the held one stays under it.
        for (row in upcoming)
            ui.onNodeWithContentDescription("Edit ${row.title}").assertDoesNotExist()
        assertEquals(listOf("Garden", "Running", "Studio", "No category"), headings())
        assertEquals(before.top, heading("Studio").fetchSemanticsNode().boundsInRoot.top, 12f)
        shot("category-held")
        repeat(30) {
            heading("Studio").performTouchInput {
                advanceEventTime(30)
                moveBy(Offset(0f, -12f * density))
            }
            if (headings().firstOrNull() == "Studio") return@repeat
        }
        shot("category-moving")
        heading("Studio").performTouchInput { up() }
        waitFor { order?.startsWith(studio.id) == true }
        ui.waitForIdle()
        assertEquals("${studio.id}\n${garden.id}\n${run.id}\n", order)
        waitFor { engine.data.value.categories.map { it.id } == listOf(studio, garden, run).map { it.id } }
        shot("category-moved")
        // Letting go opened the alarms again, without also tapping the heading.
        reveal(hasContentDescription("Edit Open the studio"))
        assertTrue(engine.prefs.getStringSet("home.foldedCategoryIds", null).isNullOrEmpty())
        recreated()
        reveal(hasText("Collapse all"))
        ui.onNode(hasText("Hold one to move it")).assertDoesNotExist()
        tap("Collapse all")
        revealHeading("No category")
        assertEquals(listOf("Studio", "Garden", "Running", "No category"), headings())
        // The same with a screen reader.
        assertEquals(listOf("Move down"), moves("Studio"))
        assertEquals(listOf("Move up", "Move down"), moves("Garden"))
        assertEquals(listOf("Move up"), moves("No category"))
        heading("Studio").performCustomAccessibilityActionWithLabel("Move down")
        waitFor { headings() == listOf("Garden", "Studio", "Running", "No category") }
        shot("category-folded")
        assertEquals(fires, engine.data.value.alarms.associate { it.id to it.fire })
    }

    @Test
    fun recentFoldsAndStaysFolded() = seeded {
        reveal(hasText("Recent"))
        reveal(hasText("Feed the fish"))
        shot("recent-open")
        reveal(hasText("Recent"))
        heading("Recent").assertTextContains("2").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Take a break").assertDoesNotExist()
        heading("Recent").assertTextContains("Last: ", substring = true)
        shot("recent-folded")
        recreated()
        reveal(hasText("Recent"))
        ui.onNodeWithText("Take a break").assertDoesNotExist()
        heading("Recent").performClick()
        reveal(hasText("Take a break"))
        ui.onNode(hasText("Take a break") and hasText("Edit & reuse")).performClick()
        ready("Personal alarm")
        tap("Cancel")
        assertEquals(State.DONE, engine.data.value.alarms.single { it.title == "Take a break" }.state)
    }

    @Test
    fun theNextAlarmShowsTheScreenItWillRingWith() = seeded {
        ui.onNodeWithText("Privacy policy").assertDoesNotExist()
        for (shortcut in listOf("Practice challenges", "Alarm assistant", "Help for this page"))
            ui.onNodeWithContentDescription(shortcut).assertIsDisplayed()
        fun color(text: String): Color {
            reveal(hasText(text))
            val pixels = ui.onNodeWithText(text).captureToImage().toPixelMap()
            return pixels[pixels.width / 2, 3]
        }
        assertEquals(Color.Black, color("Scheduled on this phone"))
        shot("next-midnight")
        fun show(face: AlarmFace?) {
            engine.options.setFaceOverride(run.id, face)
            tab("Settings")
            ready("Alarm setup")
            tab("Alarms")
            readyHome()
        }
        for (face in AlarmFace.entries.filter { it != AlarmFace.PHOTO }) {
            show(face)
            reveal(hasText("Scheduled on this phone"))
            shot("next-hero-" + face.name.lowercase())
        }
        show(AlarmFace.FOCUS)
        assertEquals(Color(0xffffd658), color("Scheduled on this phone"))
        group()
        assertEquals(Color(0xffffd658), color("Next on this phone"))
        for (face in AlarmFace.entries.filter { it != AlarmFace.PHOTO }) {
            show(face)
            reveal(hasText("Next on this phone"))
            shot("next-strip-" + face.name.lowercase())
        }
        ui.onNodeWithContentDescription("Help for this page").performScrollTo().performClick()
        ui.waitForIdle()
        shot("home-help")
    }
}
