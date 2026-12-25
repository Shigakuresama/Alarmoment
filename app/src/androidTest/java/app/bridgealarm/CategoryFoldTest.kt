package app.bridgealarm

import android.app.AlarmManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

/** Requires an empty, disposable profile. The lab clears it again with its pending alarms. */
class CategoryFoldTest : PhoneFlow() {
    private fun list() = ui.onNode(hasScrollToIndexAction())

    private fun find(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        bring(matcher)
        if (!ui.onNode(matcher).isDisplayed()) list().performScrollToNode(matcher)
        return ui.onNode(matcher).performScrollTo()
    }

    private fun heading(name: String, collapsed: Boolean) {
        val state = if (collapsed) tr("Collapsed", "Plegada") else tr("Expanded", "Desplegada")
        ui.onNodeWithText(name)
            .assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))
    }

    @Test
    fun collapseALongSectionKeepTheNextAlarmAndFindHiddenMatches() {
        check(engine.data.value.alarms.isEmpty() && engine.data.value.categories.isEmpty())
        ready(tr("Skip for now", "Ahora no"))
        choose(tr("Skip for now", "Ahora no"))
        readyHome()
        val skip = tr("Skip", "Omitir")
        if (ui.onAllNodesWithText(skip).fetchSemanticsNodes().isNotEmpty()) choose(skip)
        val studio = Category("qa-studio", tr("Art studio", "Arte"), 3, "paint")
        val outdoors = Category("qa-trail", tr("Outdoors", "Paseos"), 0, "panda")
        val other = tr("No category", "Sin categoría")
        val start = LocalDate.now().plusDays(1).atTime(6, 0)
        fun make(index: Int, name: String, category: Category?): Alarm {
            val date = start.plusMinutes(index * 60L)
            return Alarm(
                "qa-fold-$index",
                name,
                date.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                Task.MEMORY,
                clock = date.toLocalTime().toString(),
                scheduledDay = date.toLocalDate().toEpochDay(),
                categoryId = category?.id.orEmpty(),
            )
        }
        val sketch = tr("Sketch", "Boceto")
        val walk = tr("Morning walk", "Paseo de la mañana")
        val rows =
            (1..137).map { make((it - 1) * 3, "$sketch $it", studio) } +
                make(1, walk, outdoors) +
                make(2, tr("Read", "Leer"), null)
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        try {
            db.runInTransaction {
                val dao = db.records()
                dao.put(studio)
                dao.put(outdoors)
                rows.forEach { dao.put(it) }
            }
        } finally {
            db.close()
        }
        engine.refresh()
        waitFor(30000) {
            engine.data.value.alarms.count { it.state == State.ARMED } == MAX_PHONE_ALARMS
        }
        val before = engine.data.value.alarms
        assertEquals(rows.size - MAX_PHONE_ALARMS, before.count { it.state == State.QUEUED })
        val clock = ui.activity.getSystemService(AlarmManager::class.java)
        val first = rows.first()
        assertEquals(first.fire, clock.nextAlarmClock?.triggerTime)
        find(hasContentDescription(tr("View and sort", "Vista y orden"))).performClick()
        val apply = tr("Apply view", "Aplicar vista")
        ready(apply)
        choose(tr("Compact", "Compacta"))
        choose(tr("Group by category", "Agrupar por categoría"))
        tap(apply)
        val firstEdit = tr("Edit ${first.title}", "Editar ${first.title}")
        find(hasContentDescription(firstEdit)).assertIsDisplayed()
        heading(studio.name, false)
        ui.onNodeWithText("137").assertExists()
        shot("categories-expanded")
        // Pin the heading well inside its list. Closing it must not jump down the next list.
        list().performScrollToIndex(65)
        ui.onNodeWithText(studio.name).assertIsDisplayed().performClick()
        heading(studio.name, true)
        ui.onNodeWithContentDescription(firstEdit).assertDoesNotExist()
        find(hasContentDescription(tr("Edit $walk", "Editar $walk"))).assertIsDisplayed()
        val nextTime = ui.activity.stamp(first.fire)
        val folded =
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                tr("Collapsed", "Plegada"),
            )
        fits(nextTime, 2, hasText(nextTime) and hasAnyAncestor(folded))
        shot("categories-pinned")
        list().performScrollToIndex(0)
        ui.onNodeWithText(tr("Next on this phone", "Próxima en este teléfono")).assertExists()
        find(hasText(studio.name))
        shot("categories-collapsed")
        val all = tr("Collapse all", "Plegar todas")
        find(hasText(all)).performClick()
        find(hasText(other))
        heading(other, true)
        heading(outdoors.name, true)
        shot("categories-all")
        ui.activityRule.scenario.recreate()
        find(hasText(tr("Expand all", "Desplegar todas")))
        find(hasText(studio.name))
        heading(studio.name, true)
        find(hasContentDescription(tr("Filter alarms", "Filtrar alarmas"))).performClick()
        val label = tr("Alarm name", "Nombre de la alarma")
        fill(label, "$sketch 137")
        ui.onNode(hasSetTextAction()).performImeAction()
        tap(tr("Apply filters", "Aplicar filtros"))
        val match = find(hasContentDescription(tr("Edit $sketch 137", "Editar $sketch 137")))
        heading(studio.name, false)
        shot("category-search")
        match.assertIsDisplayed()
        find(hasContentDescription(tr("Clear filters", "Quitar filtros"))).performClick()
        find(hasText(studio.name))
        heading(studio.name, true)
        find(hasText(tr("Expand all", "Desplegar todas"))).performClick()
        find(hasContentDescription(firstEdit)).assertIsDisplayed()
        assertEquals(before, engine.data.value.alarms)
        assertEquals(first.fire, clock.nextAlarmClock?.triggerTime)
        // Saving into a folded category reopens the destination, leaving the others alone.
        find(hasText(all)).performClick()
        find(hasText(outdoors.name)).performClick()
        val editWalk = hasContentDescription(tr("Edit $walk", "Editar $walk"))
        find(editWalk).performClick()
        ready(tr("Personal alarm", "Alarma personal"))
        choose(tr("Category", "Categoría"))
        ui.onNode(hasText(studio.name) and hasAnyAncestor(isPopup())).performClick()
        tap(tr("Save", "Guardar"))
        waitFor { engine.data.value.alarms.any { it.title == walk && it.categoryId == studio.id } }
        find(editWalk).assertIsDisplayed()
        heading(studio.name, false)
        ui.onNodeWithText("138").assertExists()
        assertEquals(first.fire, clock.nextAlarmClock?.triggerTime)
        tap(studio.name)
        find(hasText(other))
        heading(other, true)
    }
}
