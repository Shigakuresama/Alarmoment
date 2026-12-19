package app.bridgealarm

import androidx.compose.runtime.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*

class NavigationTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun groupCountFollowsTheSelectedDestinationOnFoldAndUnfold() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("isolated") == "yes")
        val layout = mutableIntStateOf(0)
        ui.setContent {
            var page by remember { mutableStateOf(Destination.SETTINGS) }
            BridgeTheme {
                Destinations(page, 2, rail = layout.intValue == 2, stacked = layout.intValue == 1) {
                    page = it
                }
            }
        }
        for (mode in listOf(0, 1, 2, 0)) {
            ui.runOnIdle { layout.intValue = mode }
            val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
            for (item in Destination.tabs) ui.onNode(tab and hasText(item.tabLabel))
                .assertIsDisplayed()
            ui.onNode(tab and hasText("Bubbles")).performClick().assertIsSelected()
            val groups = ui.onNode(tab and hasText(Destination.GROUPS.label) and hasText("2"))
            groups.performClick().assertIsSelected()
            captureScreen("badge-" + mode)
        }
    }
}
