package app.bridgealarm

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

/** Solve the prompts from the visible screen. Never use the app's generator or hidden deck. */
class CompleteChallengeTest : ToolFlow() {
    private val code = Regex("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{6}")
    private val answer = hasText("Your answer") and hasSetTextAction()

    private fun practice(task: Task, solve: () -> Unit) {
        val before = engine.data.value.alarms.associate { it.id to it.fire }
        openTool("Challenge library")
        skipGuide()
        val control = hasContentDescription("Practice " + task.label())
        reveal(control)
        ui.onNode(control).performClick()
        ready("Exit practice")
        skipGuide()
        solve()
        ready("Challenge solved")
        ui.onNodeWithText("Exit practice").assertDoesNotExist()
        assertEquals(before, engine.data.value.alarms.associate { it.id to it.fire })
    }

    private fun question(): String {
        ready("Your answer")
        val prompts =
            ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
                .fetchSemanticsNodes()
                .flatMap { node -> node.config[SemanticsProperties.Text].map { it.text } }
        return prompts.single { code.matches(it) || equation.matches(it) || it == engine.phrase }
    }

    private fun solveText(expected: Task? = null, checkError: Boolean = false) {
        val prompt = question()
        val task =
            when {
                equation.matches(prompt) -> Task.MATH
                code.matches(prompt) -> Task.CODE
                else -> Task.PHRASE
            }
        if (expected != null) assertEquals(expected, task)
        val solution = if (task == Task.MATH) solveEquation(prompt) else prompt
        if (task == Task.MATH) {
            // A sum must not give its answer away while it is typed.
            fill("Your answer", solution.take(solution.length - 1))
            assertEquals(".".repeat(prompt.length), colorsOf(prompt))
        }
        if (checkError) {
            val incorrect = if (task == Task.PHRASE) prompt.dropLast(1) + "!" else "0"
            fill("Your answer", incorrect)
            ui.onNode(answer).performImeAction()
            ready(
                if (task == Task.PHRASE)
                    "Check the letter at the cursor, including accents and spaces."
                else "Try again. Check each character.",
            )
            if (task == Task.PHRASE) shot("challenge-phrase")
            assertEquals(prompt, question())
        }
        fill("Your answer", solution)
    }

    @Test fun copyCodeAfterAnIncorrectAttempt() = practice(Task.CODE) { solveText(Task.CODE, true) }

    @Test
    fun copyPhraseAfterCorrectingOneCharacter() =
        practice(Task.PHRASE) { solveText(Task.PHRASE, true) }

    /** The letters of [prompt] by the color they show: "gg.r" is right, right, waiting, wrong. */
    private fun colorsOf(prompt: String): String {
        val shown =
            ui.onNodeWithText(prompt).fetchSemanticsNode().config[SemanticsProperties.Text].single()
        val tones = letterColors(androidx.compose.ui.graphics.Color.Black)
        return prompt.indices.joinToString("") { at ->
            when (shown.spanStyles.singleOrNull { at in it.start until it.end }?.item?.color) {
                null -> "."
                tones.right -> "g"
                tones.wrong -> "r"
                else -> "?"
            }
        }
    }

    @Test
    fun copiedLettersTurnGreenOrRedWhileTyping() =
        practice(Task.PHRASE) {
            val prompt = question()
            val rest = ".".repeat(prompt.length - 4)
            assertEquals("....$rest", colorsOf(prompt))
            fill("Your answer", prompt.take(3))
            ui.waitUntil(5000) { colorsOf(prompt) == "ggg.$rest" }
            fill("Your answer", prompt.take(3) + "#")
            ui.waitUntil(5000) { colorsOf(prompt) == "gggr$rest" }
            // The phrase, the answer and the button all have to fit while someone types.
            staysAboveKeyboard("Your answer", "Check answer")
            ui.onNodeWithText(prompt).assertIsDisplayed()
            shot("challenge-letters")
            fill("Your answer", prompt.take(4))
            ui.waitUntil(5000) { colorsOf(prompt) == "gggg$rest" }
            fill("Your answer", prompt)
        }

    @Test fun solveVisibleCalculation() = practice(Task.MATH) { solveText(Task.MATH, true) }

    @Test fun randomPicksOneKeyboardChallenge() = practice(Task.RANDOM) { solveText() }

    @Test
    fun combinationKeepsItsSecondStepAcrossRecreation() =
        practice(Task.COMBO) {
            ready("Step 1 / 2")
            solveText(Task.CODE)
            ready("Step 2 / 2")
            val afterCode = question()
            ui.activityRule.scenario.recreate()
            ready("Step 2 / 2")
            assertEquals(afterCode, question())
            shot("challenge-combo")
            solveText(Task.MATH)
        }

    private fun turn(index: Int): String {
        val label = "Card $index · "
        ui.onNodeWithContentDescription(label + "Face down").performScrollTo().performClick()
        val node = ui.onNodeWithContentDescription(label, substring = true).fetchSemanticsNode()
        val name = node.config[SemanticsProperties.ContentDescription].single().removePrefix(label)
        assertNotEquals("Face down", name)
        return name
    }

    @Test
    fun matchAllAnimalPairs() =
        practice(Task.MEMORY) {
            ready("Match the pairs")
            matchVisiblePairs(
                ::turn,
                { last ->
                    ui.onNodeWithContentDescription("Card $last · Face down")
                        .performScrollTo()
                        .performClick()
                },
            ) { first, matched, count ->
                ui.mainClock.advanceTimeBy(1400)
                if (matched) ready("$count / 3")
                else ui.onNodeWithContentDescription("Card $first · Face down").assertIsEnabled()
            }
        }
}
