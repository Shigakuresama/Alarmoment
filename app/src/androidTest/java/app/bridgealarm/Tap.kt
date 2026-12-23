package app.bridgealarm

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performClick as tapNow
import androidx.compose.ui.test.performScrollTo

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
    var before = Rect.Zero
    var still = 0
    // On a busy phone the keyboard starts late and stops on its way, so a few looks are not enough.
    while (still < 20) {
        val now = fetchSemanticsNode().boundsInRoot
        still = if (now == before) still + 1 else 0
        before = now
        if (now.isEmpty) {
            still = 0
            // Not every button is on a page that scrolls.
            runCatching { performScrollTo() }
        }
        if (SystemClock.uptimeMillis() > limit) {
            Log.w("PhoneFlow", "Tapped a button that did not come to rest: $now")
            break
        }
        Thread.sleep(10)
    }
    return tapNow()
}
