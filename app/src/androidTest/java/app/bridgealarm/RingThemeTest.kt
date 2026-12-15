package app.bridgealarm

import android.content.ComponentName
import android.graphics.Color
import android.os.Build
import android.util.TypedValue
import android.view.ContextThemeWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class RingThemeTest {
    @Test
    fun ringingUsesTheSameDarkColorBeforeDrawingEvenInDayMode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = ComponentName(context, RingActivity::class.java)
        val activity = context.packageManager.getActivityInfo(name, 0)
        val theme = ContextThemeWrapper(context, activity.themeResource).theme

        fun checkBackground(attribute: Int) {
            val value = TypedValue()
            assertTrue(theme.resolveAttribute(attribute, value, true))
            // System UI can fall back to white when the window color is only an inline literal.
            assertNotEquals(0, value.resourceId)
            assertEquals(Color.rgb(32, 31, 76), context.getColor(value.resourceId))
        }

        checkBackground(android.R.attr.windowBackground)
        if (Build.VERSION.SDK_INT >= 31)
            checkBackground(android.R.attr.windowSplashScreenBackground)
    }
}
