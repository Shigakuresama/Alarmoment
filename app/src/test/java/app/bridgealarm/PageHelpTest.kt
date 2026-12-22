package app.bridgealarm

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class PageHelpTest {
    @Test
    fun everyPageAndEditorHasCompleteHelpInBothLanguages() {
        val original = Locale.getDefault()
        try {
            assertEquals(Destination.entries.toSet(), pageHelpCatalog.keys)
            for (page in Destination.entries) assertEquals(page, pageHelp(page).page)

            Locale.setDefault(Locale.ENGLISH)
            val enTopics = tipTopics()
            val enKeys = enTopics.flatMap { it.tips }.map { it.key }.toSet()

            val editors = mapOf("alarm editor" to alarmEditorHelp, "bubble editor" to bubbleEditorHelp)
            val pages = Destination.entries.associate { it.name to pageHelp(it) }
            for ((page, help) in pages + editors) {
                Locale.setDefault(Locale.ENGLISH)
                assertBilingual("$page.summary", help.summary)
                assertTrue("$page should have at least 2 features", help.features.size >= 2)
                help.features.forEachIndexed { i, feature ->
                    assertBilingual("$page.features[$i]", feature.text)
                }

                assertTrue(
                    "$page should have 2 or 3 examples, got ${help.examples.size}",
                    help.examples.size in 2..3,
                )
                help.examples.forEachIndexed { i, example ->
                    assertBilingual("$page.examples[$i].title", example.title)
                    assertBilingual("$page.examples[$i].detail", example.detail)
                }

                for (key in help.tipKeys) {
                    assertTrue("$page references unknown tip key '$key'", key in enKeys)
                }
                val enTips = help.resolveTips(enTopics)
                assertEquals(help.tipKeys.size, enTips.size)
                assertTrue(
                    "$page should show at least one tip",
                    enTips.isNotEmpty() || help.extraTips.isNotEmpty(),
                )
                help.extraTips.forEachIndexed { i, tip ->
                    assertBilingual("$page.extraTips[$i].title", tip.title)
                    assertBilingual("$page.extraTips[$i].body", tip.body)
                }

                val enSteps = help.allStepTexts()
                assertTrue("$page should have at least one step", enSteps.isNotEmpty())
                assertTrue("$page EN steps must be non-blank", enSteps.all { it.isNotBlank() })

                Locale.setDefault(Locale.forLanguageTag("es"))
                val esSteps = help.allStepTexts()
                assertEquals(enSteps.size, esSteps.size)
                assertTrue("$page ES steps must be non-blank", esSteps.all { it.isNotBlank() })
                assertNotEquals("$page steps should differ by language", enSteps, esSteps)

                val esTips = help.resolveTips()
                assertEquals(enTips.size, esTips.size)
                enTips.zip(esTips).forEach { (enTip, esTip) ->
                    assertNotEquals("${page}.tip(${enTip.key}).title", enTip.title, esTip.title)
                    assertNotEquals("${page}.tip(${enTip.key}).body", enTip.body, esTip.body)
                }
            }
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun anEditorExplainsItselfInsteadOfThePageBehindIt() {
        for (help in listOf(alarmEditorHelp, bubbleEditorHelp)) {
            assertBilingual("${help.page} editor title", checkNotNull(help.title))
            assertNotEquals(pageHelp(help.page).summary, help.summary)
            assertTrue(help.features.none { it in pageHelp(help.page).features })
            // The page's own guide explains the list, which isn't on screen here.
            assertTrue(help.resolveLessons().none { it.key == help.page.lesson().key })
        }
    }

    @Test
    fun alarmsAndChallengesHelpMentionSimpleDismissAndAiPhrasingStars() {
        val alarmsText =
            (pageHelp(Destination.ALARMS).features.map { it.text.en } +
                    pageHelp(Destination.ALARMS).features.map { it.text.es })
                .joinToString(" ")
        assertTrue("Simple dismiss missing in ALARMS EN", alarmsText.contains("Simple dismiss"))
        assertTrue("Apagado simple missing in ALARMS ES", alarmsText.contains("Apagado simple"))
        assertTrue("moving stars missing in ALARMS EN", alarmsText.contains("moving stars"))
        assertTrue("estrellitas missing in ALARMS ES", alarmsText.contains("estrellitas"))

        val challengesText =
            (pageHelp(Destination.CHALLENGES).features.map { it.text.en } +
                    pageHelp(Destination.CHALLENGES).features.map { it.text.es })
                .joinToString(" ")
        assertTrue("Simple dismiss missing in CHALLENGES EN", challengesText.contains("Simple dismiss"))
        assertTrue("Apagado simple missing in CHALLENGES ES", challengesText.contains("Apagado simple"))
    }

    private fun assertBilingual(label: String, text: BilingualText) {
        assertTrue("$label EN is blank", text.en.isNotBlank())
        assertTrue("$label ES is blank", text.es.isNotBlank())
        assertNotEquals("$label EN and ES must differ", text.en.trim(), text.es.trim())
    }
}
