package app.bridgealarm

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

/** Exercise a real package replacement on a new emulator, never a tester’s own alarms. */
class BetaUpgradeTest {
    private val registry = InstrumentationRegistry.getInstrumentation()
    private val context
        get() = registry.targetContext

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(
                registry.uiAutomation.executeShellCommand(command),
            )
            .bufferedReader()
            .use { it.readText().trim() }

    private fun requireDisposablePhone() {
        check(InstrumentationRegistry.getArguments().getString("isolated") == "yes")
        check(
            context.packageName == "app.bridgealarm.dev" && shell("getprop ro.kernel.qemu") == "1",
        )
        check(shell("dumpsys account").contains("Accounts: 0"))
    }

    @Test
    fun seedBeta10() {
        requireDisposablePhone()
        val engine = context.engine()
        // Beta 10 has the eight-argument editor. Invoke the installed APK's actual save path.
        val oldSave =
            engine.javaClass.methods.single { it.name == "manual" && it.parameterCount == 8 }
        val morning = LocalTime.now().plusHours(3).withSecond(0).withNano(0)
        for ((index, title) in listOf("Morning walk", "Studio meeting").withIndex()) {
            oldSave.invoke(
                engine,
                title,
                morning.plusHours(index.toLong()).toString(),
                127,
                Task.PHRASE,
                null,
                "",
                ManualPhrase.FIXED,
                "Ready for today",
            )
        }
        fun current() = engine.data.value.alarms
        waitFor { current().size == 2 && current().all { it.state == State.ARMED } }
        val daily = current().single { it.title == "Morning walk" }.id
        val paused = current().single { it.title == "Studio meeting" }.id
        engine.skipNext(daily)
        engine.enabled(paused, false)
        waitFor {
            current().any { it.id == daily && it.skippedDay != 0L && it.state == State.ARMED } &&
                current().any { it.id == paused && it.state == State.PAUSED }
        }
        val row = current().single { it.id == daily }
        // Beta 10 kept one schedule in the top level of this preference file.
        assertTrue(
            context
                .getSharedPreferences("gentle_reminders", 0)
                .edit()
                .putString("text", "Look away from the screen")
                .putBoolean("enabled", true)
                .putString("frequency", "FIXED")
                .putInt("every", 42)
                .putInt("alpha", 78)
                .putLong("shown", 1200L)
                .putLong("next", row.fire)
                .commit(),
        )
        assertTrue(
            context
                .getSharedPreferences("beta10_fixture", 0)
                .edit()
                .putString("daily", daily)
                .putString("paused", paused)
                .putLong("fire", row.fire)
                .putLong("skip", row.skippedDay)
                .commit(),
        )
    }

    @Test
    fun verifyBeta10() {
        requireDisposablePhone()
        val saved = context.getSharedPreferences("beta10_fixture", 0)
        assertTrue(saved.contains("daily"))
        val engine = context.engine()
        engine.refresh()
        waitFor { engine.data.value.ready }
        val rows = engine.data.value.alarms
        assertEquals(2, rows.size)
        val daily = rows.single { it.id == saved.getString("daily", null) }
        assertEquals(State.ARMED, daily.state)
        assertEquals("Morning walk", daily.title)
        assertEquals(saved.getLong("fire", 0), daily.fire)
        assertEquals(saved.getLong("skip", 0), daily.skippedDay)
        assertEquals(127, daily.days)
        assertEquals(ManualPhrase.FIXED, daily.phraseMode)
        assertEquals("Ready for today", daily.phrase)
        val paused = rows.single { it.id == saved.getString("paused", null) }
        assertEquals(State.PAUSED, paused.state)
        assertEquals("Studio meeting", paused.title)
        val reminder = BubbleStore(context).reminders.value.single()
        assertEquals("Look away from the screen", reminder.rule.text)
        assertTrue(reminder.active)
        assertEquals(BubbleFrequency.FIXED, reminder.rule.frequency)
        assertEquals(42, reminder.rule.every)
        assertEquals(78, reminder.rule.opacity)
        assertEquals(BubbleHistory(daily.fire, 1200L), reminder.history)
        assertEquals(listOf(reminder), BubbleStore(context).reminders.value)
    }

    // Retain the original 0.4.4 schema fixture for older upgrades.
    @Test
    fun seedPrevious() {
        org.junit.Assume.assumeTrue(
            InstrumentationRegistry.getArguments().getString("seedPrevious") == "yes",
        )
        requireDisposablePhone()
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
