package app.bridgealarm

import android.Manifest
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** New phrases for each title without the ones it already had, the way the service answers. */
internal fun standInRings(request: JSONObject): JSONObject {
    val lines =
        listOf(
            "Two minutes and it is done",
            "Future me says thank you",
            "No skipping this one today",
            "One small step and then coffee",
            "Today I keep my promise",
            "First this and then the day",
            "Up now and get it over with",
            "Ready before the song ends",
            "Done is better than later",
            "I said I would and I will",
        )
    val titles = request.getJSONArray("titles")
    val rings = JSONArray()
    for (index in 0 until titles.length()) {
        val row = titles.getJSONObject(index)
        val avoid = row.getJSONArray("avoid").let { list -> List(list.length(), list::getString) }
        rings.put(JSONArray((lines - avoid.toSet()).take(row.getInt("count"))))
    }
    return JSONObject().put("rings", rings)
}

/**
 * The premium AI screens against a stand-in service, so nothing leaves the phone. The server's own
 * tests cover the real requests.
 */
open class StandInAi : ToolFlow() {
    protected val sent = mutableListOf<JSONObject>()
    private var real: ((JSONObject, (JSONObject?, String) -> Unit) -> Unit)? = null

    @Before
    fun standIn() {
        val groups = ui.activity.groups()
        real = groups.suggest
        groups.suggest = { request, done ->
            sent.add(request)
            val action = request.getString("action")
            done(if (action == "aiRings") standInRings(request) else JSONObject(answer(action)), "")
        }
        engine.premium(true)
    }

    @After
    fun restore() {
        engine.aiRings = false
        real?.let { ui.activity.groups().suggest = it }
        engine.premium(false)
        check(engine.prefs.edit().remove("aiOn").remove("aiTone").remove("aiRings").commit())
    }

    protected fun answer(action: String) =
        when (action) {
            "aiAssist" ->
                """{"note":"Three antibiotic reminders","alarms":[
                {"title":"Morning antibiotic","time":"07:00","days":[1,2,3,4,5,6,7],"date":"","task":"","phrase":"Take the morning antibiotic"},
                {"title":"Afternoon antibiotic","time":"15:00","days":[1,2,3,4,5,6,7],"date":"","task":"","phrase":"Antibiotic time again"},
                {"title":"Night antibiotic","time":"23:00","days":[1,2,3,4,5,6,7],"date":"","task":"","phrase":"One last dose tonight"}]}"""
            "aiPhrases" -> """{"phrases":["Scales first, then one song","Open the lid and play"]}"""
            "aiDay" -> """{"wake":"07:30","line":"Studio review at 9"}"""
            else -> """{"reported":true}"""
        }

    protected fun added(original: Set<String>) =
        engine.data.value.alarms.filter { it.id !in original }

    protected fun request(words: String) {
        fill("Your request", words)
        ui.onNodeWithContentDescription("Send request").performClick()
    }
}

class AiAssistFlowTest : StandInAi() {
    @Test
    fun consentThenTitledDraftsWithPhrasesToCreate() {
        val original = engine.data.value.alarms.map { it.id }.toSet()
        openTool("Alarm assistant")
        skipGuide()
        reveal(hasText("AI suggestions"))
        tap("AI suggestions")
        ready("Turn on AI suggestions?")
        shot("ai-consent")
        tap("Turn on")
        ready("With AI · English or Spanish")
        assertTrue("Nothing is sent before a request", sent.isEmpty())
        fill("Your request", "Antibiotic every 8 hours from 7 am")
        ui.onNodeWithContentDescription("Send request").performClick()
        ready("Review alarms (3)")
        val request = sent.single()
        assertEquals("aiAssist", request.getString("action"))
        assertEquals("Antibiotic every 8 hours from 7 am", request.getString("text"))
        assertFalse(request.has("current"))
        reveal(hasText("Three antibiotic reminders"))
        // Typing the AI's phrase is one tap away; the default challenge stays otherwise.
        reveal(hasText("Turn it off by typing “Take the morning antibiotic”"))
        tap("Turn it off by typing “Take the morning antibiotic”")
        shot("ai-drafts")
        reveal(hasText("Report suggestion"))
        tap("Report suggestion")
        ready("Report this suggestion?")
        tap("Wrong")
        ready("Reported. Thank you.")
        assertEquals("aiReport", sent.last().getString("action"))
        assertEquals("wrong", sent.last().getString("reason"))
        try {
            reveal(hasText("Create 3 alarms"))
            tap("Create 3 alarms")
            waitFor(20000) {
                added(original).size == 3 && added(original).all { it.state == State.ARMED }
            }
            val rows = added(original).sortedBy { it.clock }
            assertEquals(listOf("07:00", "15:00", "23:00"), rows.map { it.clock })
            assertEquals("Morning antibiotic", rows.first().title)
            assertEquals(listOf(Task.PHRASE, Task.SIMPLE, Task.SIMPLE), rows.map { it.task })
            assertEquals(ManualPhrase.FIXED, rows.first().phraseMode)
            assertEquals("Take the morning antibiotic", rows.first().phrase)
        } finally {
            val left = added(original).map { it.id }
            if (left.isNotEmpty()) {
                engine.removeBatch(left)
                waitFor { added(original).isEmpty() }
            }
        }
    }

    @Test
    fun failuresKeepTheDraftListAndTheReportButton() {
        ui.activity.aiOn = true
        openTool("Alarm assistant")
        skipGuide()
        request("Antibiotic every 8 hours from 7 am")
        ready("Review alarms (3)")
        ui.activity.groups().suggest = { asked, done ->
            sent.add(asked)
            done(null, if (asked.getString("action") == "aiAssist") "offline" else "unavailable")
        }
        // An early alert on its own is set on this phone for every draft.
        request("45 seconds early")
        waitFor {
            ui.onAllNodesWithText("45 s early", substring = true).fetchSemanticsNodes().size == 3
        }
        assertEquals(1, sent.size)
        request("Make them all use math")
        ready("Couldn’t reach the AI service. Check your connection.")
        assertEquals(3, sent.last().getJSONArray("current").length())
        reveal(hasText("Review alarms (3)"))
        reveal(hasSetTextAction() and hasText("Make them all use math"))
        reveal(hasText("Report suggestion"))
        tap("Report suggestion")
        ready("Report this suggestion?")
        tap("Wrong")
        ready("AI suggestions aren’t available right now.")
        reveal(hasText("Report suggestion"))
    }

    @Test
    fun anAnswerStillArrivesAfterTheScreenIsRebuilt() {
        ui.activity.aiOn = true
        var deliver: ((JSONObject?, String) -> Unit)? = null
        ui.activity.groups().suggest = { asked, done ->
            sent.add(asked)
            deliver = done
        }
        openTool("Alarm assistant")
        skipGuide()
        request("Antibiotic every 8 hours from 7 am")
        ready("Asking the AI…")
        ui.activityRule.scenario.recreate()
        ready("Asking the AI…")
        ui.runOnUiThread { checkNotNull(deliver)(JSONObject(answer("aiAssist")), "") }
        ready("Review alarms (3)")
        assertEquals(1, sent.size)
    }

    @Test
    fun writeWithAiFillsAPhraseForANewAlarm() {
        ui.activity.aiOn = true
        val before = engine.data.value.alarms
        ui.onNodeWithContentDescription("Add alarm").performClick()
        ready("Personal alarm")
        fill("Label", "Practice piano")
        // Chosen phrases stay the same, so they live under Fixed.
        pick("Phrase")
        ui.onNodeWithText("Ideas with AI").assertDoesNotExist()
        choose("Fixed phrase")
        choose("Ideas with AI")
        ready("Scales first, then one song")
        shot("ai-phrases")
        choose("Scales first, then one song")
        ui.onNode(hasSetTextAction() and hasText("Your exact phrase"))
            .assertTextContains("Scales first, then one song")
        assertEquals("aiPhrases", sent.single().getString("action"))
        assertEquals("Practice piano", sent.single().getString("title"))
        tap("Cancel")
        assertEquals(before, engine.data.value.alarms)
    }

    @Test
    fun ideasAreForTheNameAndToneOnScreen() {
        ui.activity.aiOn = true
        val scales = "Scales first, then one song"
        ui.onNodeWithContentDescription("Add alarm").performClick()
        ready("Personal alarm")
        fill("Label", "Practice piano")
        pick("Phrase")
        choose("Fixed phrase")
        choose("Ideas with AI")
        ready(scales)
        pick("Funny")
        waitFor { ui.onAllNodesWithText(scales).fetchSemanticsNodes().isEmpty() }
        choose("Ideas with AI")
        ready(scales)
        assertEquals("funny", sent.last().getString("tone"))
        fill("Label", "Door code ABCD")
        waitFor { ui.onAllNodesWithText(scales).fetchSemanticsNodes().isEmpty() }
        choose("Ideas with AI")
        ready("This title stays on your phone, so the AI has no ideas for it.")
        shot("ai-phrases-kept")
        assertEquals("The code was not sent", 2, sent.size)

        // An answer still on its way is for the name it was asked for.
        var deliver: ((JSONObject?, String) -> Unit)? = null
        ui.activity.groups().suggest = { asked, done ->
            sent.add(asked)
            deliver = done
        }
        fill("Label", "Practice piano")
        choose("Ideas with AI")
        ready("Writing…")
        fill("Label", "Feed the cat")
        ready("Ideas with AI")
        ui.runOnUiThread { checkNotNull(deliver)(JSONObject(answer("aiPhrases")), "") }
        ui.waitForIdle()
        ui.onNodeWithText(scales).assertDoesNotExist()
        tap("Cancel")
    }

    @Test
    fun planningTomorrowDraftsAWakeUpFromEvents() {
        assertTrue(ui.activity.has(Manifest.permission.READ_CALENDAR))
        ui.activity.aiOn = true
        val date = AiAssist.planDay(ZonedDateTime.now())
        val start = date.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val row = Alarm("test-ai-event", "Studio review", start, Task.PHRASE, "test-studio")
        val db = Store.open(ui.activity.createDeviceProtectedStorageContext())
        try {
            db.records().put(row)
            engine.refresh()
            waitFor { engine.data.value.alarms.any { it.id == row.id && it.state == State.ARMED } }
            openTool("Alarm assistant")
            skipGuide()
            val chip =
                if (date == LocalDate.now()) "Plan my wake-up today"
                else "Plan my wake-up tomorrow"
            reveal(hasText(chip))
            tap(chip)
            ready("Studio review at 9")
            shot("ai-plan")
            val request = sent.single()
            assertEquals("aiDay", request.getString("action"))
            assertEquals(date.toString(), request.getString("date"))
            assertEquals("09:00", request.getJSONArray("events").getJSONObject(0).getString("time"))
        } finally {
            engine.modify(row.id, true)
            waitFor {
                engine.data.value.alarms.none { it.id == row.id && it.state == State.ARMED }
            }
            db.records().remove(row)
            engine.refresh()
            db.close()
        }
    }
}

/** Run with a 200% font: the longest AI screens in Spanish. */
class AiAssistSpanishTest : StandInAi() {
    @Test
    fun spanishAiScreensFitLargeText() {
        val locale = AppLocale.selected(ui.activity)
        try {
            switchLocale("es")
            ui.activity.aiOn = true
            ui.activity.groups().suggest = { request, done ->
                sent.add(request)
                done(
                    JSONObject(
                        """{"note":"Dos avisos para tu antibiótico","alarms":[
                        {"title":"Antibiótico de la mañana","time":"07:00","days":[1,2,3,4,5,6,7],"date":"","task":"","phrase":"Toma el antibiótico ahora"},
                        {"title":"Antibiótico de la noche","time":"23:00","days":[1,2,3,4,5,6,7],"date":"","task":"","phrase":"Última dosis de hoy"}]}""",
                    ),
                    "",
                )
            }
            tab("Ajustes")
            reveal(hasText("Asistente de alarmas"))
            tap("Asistente de alarmas")
            ready("¿En qué te ayudo?")
            if (ui.onAllNodesWithText("Omitir").fetchSemanticsNodes().isNotEmpty()) choose("Omitir")
            reveal(hasText("Sugerencias de IA"))
            shot("ai-es-switch")
            reveal(hasText("Frases con IA"))
            tap("Frases con IA")
            ready("¿Activar las frases con IA?")
            shot("ai-es-phrasing-consent")
            tap("Ahora no")
            assertFalse(engine.aiRings)
            fill("Tu solicitud", "Antibiótico a las 7 y a las 23")
            ui.onNodeWithContentDescription("Enviar solicitud").performClick()
            ready("Revisar alarmas (2)")
            reveal(hasText("Apagarla escribiendo «Toma el antibiótico ahora»"))
            shot("ai-es-drafts")
            reveal(hasText("Denunciar sugerencia"))
            shot("ai-es-report")
        } finally {
            switchLocale(locale)
        }
    }

    @Test
    fun spanishRemindersAndAnswersFitLargeText() {
        val locale = AppLocale.selected(ui.activity)
        val answers =
            ArrayDeque(
                listOf(
                    standInAnswer(
                        "Un vaso de agua cada hora mientras estás despierto.",
                        bubbles =
                            """[{"text":"Beber agua","every":60,"upTo":0,"from":"09:00","until":"21:00"}]""",
                    ),
                    standInAnswer(
                        "Permite que las alarmas ocupen toda la pantalla. Configurar alarmas te dice qué falta.",
                        open = "SETUP",
                    ),
                ),
            )
        try {
            switchLocale("es")
            ui.activity.aiOn = true
            ui.activity.groups().suggest = { request, done ->
                sent.add(request)
                done(answers.removeFirst(), "")
            }
            tab("Ajustes")
            reveal(hasText("Asistente de alarmas"))
            tap("Asistente de alarmas")
            ready("¿En qué te ayudo?")
            if (ui.onAllNodesWithText("Omitir").fetchSemanticsNodes().isNotEmpty()) choose("Omitir")
            val example = "Una burbuja para beber agua cada hora"
            reveal(hasText(example))
            shot("ai-es-examples")
            tap(example)
            ready("Borrador · sin guardar")
            reveal(hasText("Guardar y activar"))
            shot("ai-es-bubble")
            reveal(hasText("Editar recordatorio"))
            reveal(hasText("Probar burbuja"))
            fill("Cambiar mi borrador", "¿Por qué mi alarma solo muestra una notificación?")
            ui.onNodeWithContentDescription("Enviar solicitud").performClick()
            reveal(hasText("Abrir Configurar alarmas"))
            shot("ai-es-answer")
            // An answer leaves the unsaved reminder where it was.
            reveal(hasText("Borrador · sin guardar"))
        } finally {
            switchLocale(locale)
        }
    }

    @Test
    fun spanishNewPhrasesAndTheBadgeFitLargeText() {
        val a = ui.activity
        val locale = AppLocale.selected(a)
        val original = engine.data.value.alarms.map { it.id }.toSet()
        try {
            switchLocale("es")
            ui.onNodeWithContentDescription("Añadir alarma").performClick()
            ready("Alarma personal")
            fill("Nombre", "Antibiótico de la noche")
            pick("Frase")
            ui.onNodeWithText("Vuelo a Roma").performScrollTo()
            shot("ai-es-phrasing-off")
            choose("Activar las frases con IA")
            ready("¿Activar las frases con IA?")
            tap("Activar")
            choose("Escribir ejemplos")
            ready("Denunciar sugerencia")
            shot("ai-es-phrasing")
            tap("Guardar")
            waitFor { added(original).singleOrNull()?.let(engine::nextAiPhrase) != null }
            assertEquals("es", sent.first().getString("lang"))
            val row = hasText("Antibiótico de la noche", substring = true) and hasClickAction()
            reveal(row)
            ui.onNode(row).performClick()
            reveal(hasText("Frases con IA"))
            reveal(hasText("Una nueva cada vez que suena."))
            shot("ai-es-phrasing-next")
            val view = SharedView("u", "studio_demo", emptyList(), 1L, premium = true)
            ui.runOnUiThread {
                ui.activity.setContent {
                    BridgeTheme {
                        AccountSheet(ui.activity, GroupState(ready = true, view = view), view) {}
                    }
                }
            }
            ready("Premium")
            ui.onNodeWithText("Premium incluye", substring = true).assertExists()
            shot("account-premium-es")
        } finally {
            val left = added(original).map { it.id }
            engine.removeBatch(left)
            waitFor { added(original).isEmpty() }
            ui.activityRule.scenario.recreate()
            switchLocale(locale)
        }
    }
}
