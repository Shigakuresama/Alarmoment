package app.bridgealarm

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

fun waitFor(
    timeout: Long = 10000,
    details: () -> String = { "" },
    match: () -> Boolean,
) {
    val start = SystemClock.elapsedRealtime()
    // Read each snapshot once. A second call can see a different state before the deadline.
    while (!match()) {
        val elapsed = SystemClock.elapsedRealtime() - start
        if (elapsed >= timeout) error("Timed out after $elapsed ms ${details()}".trimEnd())
        Thread.sleep(minOf(100L, timeout - elapsed))
    }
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

/** Override the app language for this process only, and put it back afterwards. */
internal fun <T> inLanguage(code: String, block: () -> T): T {
    val field = BridgeLanguage::class.java.getDeclaredField("active").apply { isAccessible = true }
    val saved = field.get(null)
    field.set(null, code)
    try {
        return block()
    } finally {
        field.set(null, saved)
    }
}
