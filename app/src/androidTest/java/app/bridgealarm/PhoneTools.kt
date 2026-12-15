package app.bridgealarm

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

fun waitFor(timeout: Long = 10000, match: () -> Boolean) {
    val end = System.currentTimeMillis() + timeout
    while (!match() && System.currentTimeMillis() < end) Thread.sleep(100)
    check(match()) { "Timed out after $timeout ms" }
}

fun captureScreen(name: String) {
    val i = InstrumentationRegistry.getInstrumentation()
    i.waitForIdleSync()
    val b = checkNotNull(i.uiAutomation.takeScreenshot())
    File(i.targetContext.filesDir, "$name.png").outputStream().use {
        check(b.compress(Bitmap.CompressFormat.PNG, 100, it))
    }
    b.recycle()
}
