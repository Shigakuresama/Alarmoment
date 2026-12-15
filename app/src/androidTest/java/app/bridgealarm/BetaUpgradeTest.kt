package app.bridgealarm

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/**
 * Run seedPrevious with the development 0.4.4 APK, then verifyMigrated after installing beta 9 with
 * -r.
 */
class BetaUpgradeTest {
    private val registry = InstrumentationRegistry.getInstrumentation()

    @Test
    fun seedPrevious() {
        org.junit.Assume.assumeTrue(
            InstrumentationRegistry.getArguments().getString("seedPrevious") == "yes",
        )
        val context = registry.targetContext
        val engine = context.engine()
        val previous =
            engine.javaClass.methods.single { it.name == "manual" && it.parameterCount == 6 }
        previous.invoke(engine, "Morning routine", "08:10", 127, Task.PHRASE, null, "")
        val waitUntil = System.currentTimeMillis() + 8000
        while (
            engine.data.value.alarms.none { it.title == "Morning routine" } &&
                System.currentTimeMillis() < waitUntil
        ) Thread.sleep(100)
        val row = engine.data.value.alarms.single { it.title == "Morning routine" }
        val ok =
            context
                .getSharedPreferences("test_fixture", 0)
                .edit()
                .putString("id", row.id)
                .putLong("fire", row.fire)
                .putString("answer", row.phrase)
                .commit()
        assertTrue(ok)
        assertTrue(row.active)
    }

    @Test
    fun verifyMigrated() {
        val ctx = registry.targetContext
        val saved = ctx.getSharedPreferences("test_fixture", 0)
        org.junit.Assume.assumeTrue(saved.contains("id"))
        val engine = ctx.engine()
        engine.load()
        waitFor { engine.data.value.ready }
        val alarm = engine.data.value.alarms.single { it.id == saved.getString("id", null) }
        assertEquals(saved.getLong("fire", 0), alarm.fire)
        assertEquals(ManualPhrase.FIXED, alarm.phraseMode)
        assertEquals(saved.getString("answer", null), alarm.phrase)
        assertEquals(127, alarm.days)
        assertTrue(alarm.active)
        assertEquals("Morning routine", alarm.title)
    }
}
