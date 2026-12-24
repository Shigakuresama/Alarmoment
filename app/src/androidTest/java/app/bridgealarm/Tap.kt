package app.bridgealarm

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performClick as tapNow
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.FutureTask

/**
 * Taps a button once it rests, like someone who sees the page move. The keyboard opens or closes a
 * moment after the step that caused it, and slides the page along. A tap on a button that has just
 * moved away, or gone behind the keyboard, does nothing.
 *
 * All phone tests get this one when they call performClick: what is in their own package comes
 * before what a * import brings in.
 */
internal fun SemanticsNodeInteraction.performClick(): SemanticsNodeInteraction {
    val limit = SystemClock.uptimeMillis() + 10_000
    var before = Rect.Zero to false
    var still = 0
    // On a busy phone the keyboard stops on its way, so a few looks are not enough.
    while (still < 20) {
        val button = fetchSemanticsNode()
        val now = onMain { button.boundsInRoot to button.seesKeyboard() }
        val (bounds, keyboard) = now
        still = if (now == before) still + 1 else 0
        before = now
        if (bounds.isEmpty) {
            still = 0
            scrollCloser()
        }
        // A page also rests while its keyboard has yet to start. Only typing brings a keyboard.
        val typing = still == 20 && (keyboard || onMain { button.isBesideTyping() })
        if (typing && keyboardIsWanted() != keyboard) still = 0
        if (SystemClock.uptimeMillis() > limit) {
            Log.w("PhoneFlow", "Tapped a button that did not come to rest: $now")
            break
        }
        Thread.sleep(10)
    }
    return tapNow()
}

/**
 * Whether Android has been told to show the keyboard. The page only learns of it when the keyboard
 * starts to move, and that takes up to four seconds on GitHub.
 */
internal fun keyboardIsWanted(): Boolean {
    val answer =
        InstrumentationRegistry.getInstrumentation()
            .uiAutomation
            .executeShellCommand("dumpsys input_method")
    return ParcelFileDescriptor.AutoCloseInputStream(answer).bufferedReader().use {
        "mInputShown=true" in it.readText()
    }
}

/** Reads the page on the main thread, like the test library does, so it cannot change meanwhile. */
private fun <T> onMain(read: () -> T): T =
    FutureTask(read)
        .also { InstrumentationRegistry.getInstrumentation().runOnMainSync(it) }
        .get()

private fun SemanticsNode.seesKeyboard() =
    ViewCompat.getRootWindowInsets((root as ViewRootForTest).view)
        ?.isVisible(WindowInsetsCompat.Type.ime()) == true

private fun SemanticsNode.isBesideTyping() =
    (root as ViewRootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).any {
        SemanticsActions.SetText in it.config &&
            it.config.getOrNull(SemanticsProperties.Focused) == true
    }

/** One step of performScrollTo, which itself goes on for ever if the page cannot show the button. */
private fun SemanticsNodeInteraction.scrollCloser() {
    val button = fetchSemanticsNode()
    onMain {
        val page =
            generateSequence(button.parent) { it.parent }
                .find { SemanticsProperties.VerticalScrollAxisRange in it.config } ?: return@onMain
        val above = button.positionInRoot.y - page.boundsInRoot.top
        val below = button.positionInRoot.y + button.size.height - page.boundsInRoot.bottom
        page.config[SemanticsActions.ScrollBy].action?.invoke(0f, if (above < 0) above else below)
    }
}
