package app.bridgealarm

import android.content.res.Configuration
import android.os.Build
import android.view.inspector.WindowInspector
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TestName

open class PhoneFlow {
    @get:Rule val test = TestName()

    // Queue background Room updates for the next test frame, so they cannot re-enter
    // Compose's measure pass on the publishing thread.
    @OptIn(ExperimentalTestApi::class)
    @get:Rule
    val ui = createAndroidComposeRule<MainActivity>(effectContext = StandardTestDispatcher())
    val engine
        get() = ui.activity.engine()

    private val filming
        get() = InstrumentationRegistry.getArguments().getString("tour") == "yes"

    fun viewFor(ms: Long = 650L) {
        if (filming) {
            ui.waitForIdle()
            Thread.sleep(ms)
        }
    }

    fun tap(text: String) = ui.onNodeWithText(text).performClick()

    fun tab(text: String) =
        ui.onNode(
                hasText(text) and
                    SemanticsMatcher.expectValue(
                        androidx.compose.ui.semantics.SemanticsProperties.Role,
                        androidx.compose.ui.semantics.Role.Tab,
                    ),
            )
            .performClick()

    fun choose(text: String) {
        bring(hasText(text))
        ui.onNodeWithText(text).performScrollTo().performClick()
    }

    /**
     * A page only holds the items near the screen, so scroll it to one that is further down. What
     * the app has just stored takes a moment to reach the page, so look again before giving up.
     */
    fun bring(item: SemanticsMatcher) {
        ui.waitForIdle()
        val pages = ui.onAllNodes(hasScrollToIndexAction())
        try {
            ui.waitUntil(10000L) {
                ui.onAllNodes(item).fetchSemanticsNodes().isNotEmpty() ||
                    pages.fetchSemanticsNodes().size == 1 &&
                        runCatching { pages.onFirst().performScrollToNode(item) }.isSuccess
            }
        } catch (_: ComposeTimeoutException) {
            // The step that needs the item says what is missing.
        }
    }

    /**
     * Picks an option and checks that it took. Just after typing, or when a dialog closes and the
     * keyboard comes back, the screen can still be scrolling to keep the field above the keyboard,
     * and a tap then only stops the scroll.
     */
    fun pick(text: String) {
        val option = hasText(text) and isSelectable()
        fun shows(nodes: SemanticsMatcher) = ui.onAllNodes(nodes).fetchSemanticsNodes().isNotEmpty()
        // The page can still be opening, which takes many seconds on a busy phone.
        waitFor { shows(option) }
        waitFor {
            if (!shows(option and isSelected())) ui.onNode(option).performScrollTo().performClick()
            // Look after the tap too. If the tap itself uses up the wait, there is no next look.
            shows(option and isSelected())
        }
    }

    /** A card action shows a short label; its full wording is the description. */
    fun act(description: String) {
        bring(hasContentDescription(description))
        ui.onNodeWithContentDescription(description).performScrollTo().performClick()
    }

    /** Opens a list in the window on top. The page behind it can have the same title. */
    fun unfold(title: String) {
        ui.onNode(hasText(title) and hasAnyAncestor(isDialog())).performScrollTo().performClick()
    }

    fun readyToAct(description: String, timeout: Long = 10000) =
        telling("the action “$description”") {
            ui.waitUntil(timeout) {
                (countWhileResumed { ui.onAllNodesWithContentDescription(description) } ?: 0) > 0
            }
        }

    /** The advance picker's own Custom choice. The repeat pattern has one with the same name. */
    fun customAdvance() = ui.onNodeWithTag(ADVANCE_CUSTOM).performScrollTo().performClick()

    fun fill(label: String, value: String) {
        val field = hasSetTextAction() and hasText(label)
        telling("the field “$label”") {
            ui.waitUntil(5000L) { ui.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }
        }
        ui.onNode(field).performScrollTo().performTextReplacement(value)
        if (filming) {
            viewFor(450)
            if (keyboardIsWanted()) {
                InstrumentationRegistry.getInstrumentation()
                    .sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                viewFor(300)
            }
        }
    }

    /**
     * Opens the keyboard for a field. The field and these buttons have to stay whole above it. A
     * window has its own insets, and the page behind it can have the same buttons, so this only
     * looks at the window that holds the field.
     *
     * The window has to stay as it is and only move what is inside. One that grows with the keyboard
     * also reaches further behind it, and now and then it stopped halfway with its buttons covered.
     */
    fun staysAboveKeyboard(label: String, vararg buttons: String) {
        val named = hasText(label) or hasContentDescription(label)
        val field = ui.onNode(hasSetTextAction() and named)
        fun window(): List<Int> {
            val decor = (field.fetchSemanticsNode().root as ViewRootForTest).view.rootView
            return ui.runOnUiThread {
                IntArray(2).also(decor::getLocationOnScreen).toList() + decor.width + decor.height
            }
        }
        val before = window()
        field.performScrollTo().performClick()
        field.assertIsFocused()
        fun keyboardTop(): Int? {
            val root = field.fetchSemanticsNode().root as? ViewRootForTest ?: return null
            return ui.runOnUiThread {
                val decor = root.view.rootView
                val insets = ViewCompat.getRootWindowInsets(decor) ?: return@runOnUiThread null
                val ime = WindowInsetsCompat.Type.ime()
                val height = insets.getInsets(ime).bottom
                if (insets.isVisible(ime) && height > 0) decor.height - height else null
            }
        }
        fun clear(): Boolean {
            val top = keyboardTop() ?: return false
            val input = field.fetchSemanticsNode()
            val bounds = input.boundsInWindow
            if (!field.isDisplayed() || bounds.top < 0 || bounds.height + 1 < input.size.height)
                return false
            val here = SemanticsMatcher("is in the same window") { it.root === input.root }
            return buttons.all { text ->
                val action = ui.onNode(hasText(text) and here)
                val node = action.fetchSemanticsNode()
                val button = node.boundsInWindow
                action.isDisplayed() &&
                    bounds.bottom <= button.top &&
                    button.bottom <= top + 1 &&
                    button.height + 1 >= node.size.height
            }
        }
        ui.waitUntil("“$label” opens the on-screen keyboard", 10000) { keyboardTop() != null }
        ui.waitUntil("“$label” and ${buttons.toList()} are clear of the keyboard", 5000) { clear() }
        assertEquals("Left, top, width and height of the window with “$label”", before, window())
    }

    // Keep the Compose test clock moving while wall-clock work (Room, alarms,
    // calendar reads) finishes. A result may need another UI frame to be applied.
    fun waitFor(timeout: Long = 10000, match: () -> Boolean) = telling {
        ui.waitUntil(timeout, match)
    }

    /**
     * Takes the test alarm away. The app only cancels one that still waits, because a ringing one has
     * its own stop button. A slow phone can reach this line after it rang.
     */
    fun endSoundTest() {
        engine.cancelSoundTest()
        var handled: State? = null
        waitFor {
            val state = engine.data.value.alarms.firstOrNull { it.soundTest }?.state
            if (state != handled) {
                handled = state
                if (state == State.RINGING) engine.complete(TEST_ALARM_ID)
                if (state == State.DONE || state == State.MISSED) engine.finishSoundTest(false)
            }
            state == null
        }
    }

    fun ready(what: String, timeout: Long = 10000) =
        telling("“$what”") {
            ui.waitUntil(timeout) { (countWhileResumed { ui.onAllNodesWithText(what) } ?: 0) > 0 }
        }

    /**
     * A test tidies up on its way out. So a wait that runs out says at once what the phone showed, and
     * takes a picture that scripts/emulator-check.sh saves with the results.
     */
    private fun telling(what: String? = null, wait: () -> Unit) {
        try {
            wait()
        } catch (timeout: ComposeTimeoutException) {
            runCatching { captureScreen("failed-${test.methodName}") }
            val missing = what?.let { "Never saw $it.\n" }.orEmpty()
            throw AssertionError("${timeout.message}\n${missing}The app showed: ${wordsShown()}", timeout)
        }
    }

    private fun wordsShown(): String {
        fun words(node: SemanticsNode): List<String> =
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                node.children.flatMap(::words)
        val shown = runCatching { ui.onAllNodes(isRoot()).fetchSemanticsNodes().flatMap(::words) }
        return shown.fold({ it.joinToString(" | ") }, { "nothing that a test can read (${it.message})" })
    }

    /**
     * Compose tests only see hierarchies of RESUMED activities. Android briefly pauses the activity
     * to deliver a new intent, and then fetchSemanticsNodes throws "No compose hierarchies found".
     * Report that moment as null, meaning not known yet, so a wait keeps its deadline instead of
     * failing early. Any other error still fails.
     */
    fun countWhileResumed(nodes: () -> SemanticsNodeInteractionCollection): Int? =
        try {
            nodes().fetchSemanticsNodes().size
        } catch (e: IllegalStateException) {
            if (e.message?.startsWith("No compose hierarchies found") == true) null else throw e
        }

    /** Past the introduction, which a phone without the app's data shows first. */
    fun openHome() {
        if (
            !engine.prefs.getBoolean(SETUP_DONE, false) &&
                engine.data.value.openingPage() == OpeningPage.WELCOME
        ) {
            val skip = tr("Skip for now", "Ahora no")
            ready(skip)
            choose(skip)
        }
        readyHome()
    }

    /** The seeded Studio calendar with its rule for "Focus", when no earlier test connected it. */
    fun connectStudio() {
        openHome()
        waitFor { engine.data.value.choices.any { it.name == "Studio" } }
        val id = engine.data.value.choices.single { it.name == "Studio" }.id
        if (engine.data.value.sources.any { it.id == id }) return
        val style = PhraseStyle.EVENT_TITLE
        engine.connect(Source(id, Mode.PREFIX, 0, Task.PHRASE, style, prefix = "Focus"))
        waitFor { engine.data.value.alarms.count { it.source == id && it.state != State.DETECTED } == 2 }
    }

    /** The Alarms tab is showing: its header always has the add button. */
    fun readyHome(timeout: Long = 10000) {
        val add = tr("Add alarm", "Añadir alarma")
        ui.waitUntil("Alarms header with $add", timeout) {
            (countWhileResumed { ui.onAllNodesWithContentDescription(add) } ?: 0) > 0
        }
    }

    protected fun awaitMainWindow(activity: MainActivity) =
        awaitWindow("Alarmoment activity is visible and focused") {
            activity.hasWindowFocus() && activity.window.decorView.isShown
        }

    /**
     * Waits for the screen that Android itself opens in place of the current one, for example in
     * another language. Go through here before anything that reads Compose nodes, such as [ready],
     * [choose] or waitForIdle. They ask the window for one more frame. If Android has just removed
     * that window, ui-test 1.10 waits for the frame for ever (fixed in androidx commit b915218).
     * This wait only asks the platform. scenario.recreate() does its own waiting.
     */
    fun awaitNewScreen(what: String, arrived: (MainActivity) -> Boolean) =
        awaitWindow(what) {
            ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<MainActivity>()
                .any { inFront(it) && it.window.decorView.isLaidOut && arrived(it) }
        }

    /**
     * A page that was open over the [screen], such as the alarm editor, opens again with it and takes
     * its focus. Without counting that, a test that stops there reports this wait and not its error.
     */
    private fun inFront(screen: MainActivity) =
        screen.hasWindowFocus() ||
            Build.VERSION.SDK_INT >= 29 &&
                WindowInspector.getGlobalWindowViews().any { it.hasWindowFocus() }

    fun isDark(screen: MainActivity = ui.activity) =
        screen.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    /** Makes a [change] that leaves the app [dark] or light, and waits for the screen it opens. */
    fun changeColors(dark: Boolean, restarts: Boolean = dark != isDark(), change: () -> Unit) {
        val before = ui.activity
        change()
        // Android opens another screen for new colors, and none when they stay the same.
        awaitNewScreen(if (dark) "A dark screen" else "A light screen") {
            isDark(it) == dark && (!restarts || it !== before)
        }
    }

    private fun awaitWindow(what: String, arrived: () -> Boolean) {
        try {
            ui.waitUntil(what, 20000L) { ui.runOnUiThread { arrived() } }
        } catch (timeout: androidx.compose.ui.test.ComposeTimeoutException) {
            // Same limit as before. Name the window in front so a CI failure says what took focus.
            throw AssertionError("${timeout.message}\n${focusedWindows()}", timeout)
        }
    }

    private fun focusedWindows(): String {
        val dump =
            android.os.ParcelFileDescriptor.AutoCloseInputStream(
                    InstrumentationRegistry.getInstrumentation()
                        .uiAutomation
                        .executeShellCommand("dumpsys window displays"),
                )
                .bufferedReader()
                .use { it.readText() }
        return dump.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("mCurrentFocus") || it.startsWith("mFocusedApp") }
            .distinct()
            .joinToString("\n")
            .ifEmpty { "No focus line in dumpsys window" }
    }

    private val cutWords = linkedSetOf<String>()

    fun shot(name: String) {
        ui.waitForIdle()
        Thread.sleep(380)
        captureScreen(name)
        // Another app can be on the screen, and a test can't read that one.
        cutWords += runCatching { brokenWords() }.getOrDefault(emptyList()).map { "$name: $it" }
        viewFor(1100)
    }

    /** Large text cuts long words first. The picture shows it, but only to someone who looks. */
    @After
    fun noPictureShowsACutWord() =
        assertEquals("Lines that end inside a word", emptyList<String>(), cutWords.toList())

    @Before
    fun onlyIsolatedTests() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("isolated") == "yes")
        waitFor { engine.data.value.ready }
    }
}

/** Use a disposable emulator with the six synthetic events in the beta verification script. */
class BridgeFlowsTest : PhoneFlow() {
    @Before fun home() = openHome()

    @Test
    fun calendar() {
        waitFor { engine.data.value.choices.any { it.name == "Studio" } }
        viewFor(850)
        tab("Calendars")
        ready("Categories")
        viewFor()
        if (engine.data.value.categories.none { it.name == "Projects" }) {
            ui.onNodeWithText("Create a category").performClick()
            viewFor()
            fill("Category name", "Projects")
            ui.onNodeWithContentDescription("Leaf").performScrollTo().performClick()
            ui.onNodeWithContentDescription("Mint").performScrollTo().performClick()
            unfold("Calendars")
            ui.onNode(hasText("Studio") and isToggleable()).performScrollTo().performClick()
            shot("category")
            tap("Save category")
            waitFor { engine.data.value.links.isNotEmpty() }
        }
        val id = engine.data.value.choices.single { it.name == "Studio" }.id
        assertEquals("Projects", engine.data.value.category(id)?.name)
        if (engine.data.value.sources.none { it.id == id }) {
            ready("Studio")
            viewFor()
            choose("Studio")
            viewFor()
            choose("Prefix")
            ready("3 matching alarms")
            choose("Phrase")
            ui.onNodeWithText("Event title").performScrollTo().assertIsSelected()
            choose("Private")
            ui.onNodeWithText("I am ready for today").performScrollTo().assertIsDisplayed()
            choose("Event title")
            ui.onNode(hasText("Alarmoment Morning run") and hasAnySibling(hasText("Next event")))
                .performScrollTo()
                .assertIsDisplayed()
            shot("calendar-title")
            viewFor(720)
            choose("Connect calendar")
            ui.onNodeWithText("Add · 3").assertExists()
            ui.onNode(
                    hasText(PhraseStyle.EVENT_TITLE.lockScreenNotice()) and
                        hasAnyAncestor(isDialog()),
                )
                .assertIsDisplayed()
            viewFor()
            tap("Confirm rule")
            waitFor { engine.data.value.alarms.count { it.source == id && it.active } == 3 }
        }
        if (engine.data.value.sources.single { it.id == id }.prefix == null) {
            ready("Edit rules")
            viewFor(780)
            choose("Edit rules")
            fill("Event title prefix", "Focus")
            fill("Test an event title", "Focusing today")
            ui.onNodeWithText("Doesn’t match").performScrollTo().assertIsDisplayed()
            shot("prefix")
            choose("Save rules")
            ui.onNodeWithText("Add · 2").assertExists()
            ui.onNodeWithText("Remove · 3").assertExists()
            shot("confirm")
            tap("Cancel")
            assertEquals(3, engine.data.value.alarms.count { it.source == id && it.active })
            choose("Save rules")
            tap("Confirm rule")
        }
        waitFor { engine.data.value.alarms.count { it.source == id && it.active } == 2 }
        assertEquals(
            PhraseStyle.EVENT_TITLE,
            engine.data.value.sources.single { it.id == id }.phraseStyle,
        )
        assertTrue(
            engine.data.value.alarms
                .filter { it.source == id && it.active }
                .all { it.title.startsWith("Focus ") && it.phrase == it.title },
        )
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        shot("calendars")
        tap("Agenda")
        shot("agenda")
        ui.onNodeWithText("Focus Design review", substring = true).assertIsDisplayed()
    }

    @Test
    fun phrases() {
        viewFor(900)
        ui.onNodeWithContentDescription("Add alarm").performClick()
        viewFor(750)
        fill("Label", "Call Mom")
        pick("Phrase")
        viewFor(600)
        pick("From the name")
        ready("Time to call my mom")
        ui.onNodeWithText("Practice phrase").performScrollTo()
        shot("smart")
        choose("Practice phrase")
        ready("Time to call my mom")
        viewFor(1000)
        tap("Exit practice")
        viewFor(400)
        pick("Fixed phrase")
        fill("Your exact phrase", "   ")
        ui.onNodeWithText("Save").assertIsNotEnabled()
        viewFor(420)
        fill("Your exact phrase", "  Passport, wallet, keys  ")
        ui.onNodeWithText("Passport, wallet, keys").performScrollTo()
        shot("fixed")
        tap("Save")
        waitFor {
            engine.data.value.alarms.any {
                it.title == "Call Mom" &&
                    it.phrase == "Passport, wallet, keys" &&
                    it.phraseMode == ManualPhrase.FIXED
            }
        }
        viewFor(1200)
        shot("personal-home")
    }

    @Test
    fun restoreDefaultsAndCancel() {
        connectStudio()
        val id = engine.data.value.choices.single { it.name == "Studio" }.id
        assertEquals("Focus", engine.data.value.sources.single { it.id == id }.prefix)
        val before =
            engine.data.value.alarms.filter { it.source == id && it.active }.map { it.id }.toSet()
        assertEquals(2, before.size)
        tab("Calendars")
        ready("Edit rules")
        choose("Edit rules")
        choose("Use defaults")
        ready("3 matching alarms")
        choose("Save rules")
        ui.onNodeWithText("Add · 3").assertExists()
        ui.onNodeWithText("Remove · 2").assertExists()
        shot("defaults-confirm")
        tap("Cancel")
        assertEquals("Focus", engine.data.value.sources.single { it.id == id }.prefix)
        assertEquals(
            before,
            engine.data.value.alarms.filter { it.source == id && it.active }.map { it.id }.toSet(),
        )
    }
}
