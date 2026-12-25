package app.bridgealarm

import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import org.junit.Assert.*
import org.junit.Test

/** A real alarm that repeats every day, on a phone that sleeps. */
class DailyAlarmTest : AlarmPhone() {
    private val title = "Morning walk"

    private fun ZonedDateTime.millis() = toInstant().toEpochMilli()

    @Test
    fun aDailyAlarmSaysTomorrowAndWaitsForIt() {
        check(app.full() && manager.areNotificationsEnabled())
        val db = Store.open(app.createDeviceProtectedStorageContext())
        val dao = db.records()
        try {
            sleepBeforeScheduling()
            val today = ZonedDateTime.now().plusSeconds(8).truncatedTo(ChronoUnit.SECONDS)
            val tomorrow = today.plusDays(1).millis()
            dao.put(
                Alarm(
                    id,
                    title,
                    today.millis(),
                    Task.PHRASE,
                    phrase = title,
                    clock = today.toLocalTime().toString(),
                    daily = true,
                    days = 127,
                ),
            )
            engine.refresh()
            waitFor(6500) { row()?.state == State.ARMED }
            assertEquals(today.millis(), row()?.fire)
            confirmSleepingAfterScheduling()
            waitForRingingWindow(25_000)
            // The same time as now, so the screen has to say that it means another day.
            val next = "Stop this ring · Next: Tomorrow " + app.time(tomorrow)
            waitFor { liveNode { it.text?.toString() == next } != null }
            captureScreen("daily-alarm")

            enterAnswer(title)
            waitFor(16_000, { "state=${row()?.state}, alarm=${players()}" }) {
                row()?.state == State.ARMED && players() == 0 && !challengeVisible()
            }
            assertEquals(tomorrow, row()?.fire)
        } catch (failure: Throwable) {
            runCatching { captureScreen("failed-daily") }
            throw failure
        } finally {
            if (row()?.state == State.RINGING) engine.complete(id)
            waitFor { row()?.state != State.RINGING }
            engine.enabled(id, false)
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            waitFor { row()?.active != true && players() == 0 }
            dao.get(id)?.let(dao::remove)
            engine.load()
            db.close()
        }
    }
}
