package app.bridgealarm

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ButtonShapeTest {
    @get:Rule val ui = createComposeRule()

    /** Three lines of large text are this tall. Round ends would cut off the outer letters. */
    @Test
    fun wordsThatWrapKeepTheirEdges() {
        ui.setContent {
            BridgeTheme {
                PlainButton({}) {
                    Box(Modifier.size(200.dp, 120.dp).background(Color.Red).testTag("words"))
                }
            }
        }
        val words =
            ui.onNodeWithTag("words", useUnmergedTree = true).captureToImage().toPixelMap()
        for (x in listOf(2, words.width - 3)) for (y in listOf(2, words.height - 3))
            assertEquals("at $x,$y", Color.Red, words[x, y])
    }
}
