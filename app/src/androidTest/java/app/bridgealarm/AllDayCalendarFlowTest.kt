package app.bridgealarm

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.provider.CalendarContract as C
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.view.View
import android.widget.TimePicker
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

/** Only the isolated test fixture writes to CalendarContract. The app has read access only. */
class AllDayCalendarFlowTest : ToolFlow() {
    private val account = "allday@example.invalid"
    private val name = "Holidays"

    private fun Uri.asAdapter() =
        buildUpon()
            .appendQueryParameter(C.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(Calendars.ACCOUNT_NAME, account)
            .appendQueryParameter(Calendars.ACCOUNT_TYPE, C.ACCOUNT_TYPE_LOCAL)
            .build()

    private fun <T> writeFixture(block: () -> T): T {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.adoptShellPermissionIdentity(Manifest.permission.WRITE_CALENDAR)
        try {
            return block()
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }

    private fun setTime(hour: Int) {
        onView(isAssignableFrom(TimePicker::class.java))
            .perform(
                object : ViewAction {
                    override fun getDescription() = "Choose $hour:25 on the Android clock"

                    override fun getConstraints() = isAssignableFrom(TimePicker::class.java)

                    override fun perform(controller: UiController, view: View) {
                        val picker = view as TimePicker
                        assertEquals(9, picker.hour)
                        assertEquals(0, picker.minute)
                        picker.hour = hour
                        picker.minute = 25
                        controller.loopMainThreadUntilIdle()
                    }
                },
            )
        onView(withId(android.R.id.button1)).perform(click())
    }

    @Test
    fun configureAllDayAlarmsInEnglishAndSpanish() {
        assertTrue(ui.activity.has(Manifest.permission.READ_CALENDAR))
        val resolver = ui.activity.contentResolver
        val date = LocalDate.now().plusDays(2)
        val calendar = writeFixture {
            checkNotNull(
                resolver.insert(
                    Calendars.CONTENT_URI.asAdapter(),
                    ContentValues().apply {
                        put(Calendars.ACCOUNT_NAME, account)
                        put(Calendars.ACCOUNT_TYPE, C.ACCOUNT_TYPE_LOCAL)
                        put(Calendars.NAME, "holidays")
                        put(Calendars.OWNER_ACCOUNT, account)
                        put(Calendars.CALENDAR_DISPLAY_NAME, name)
                        put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
                        put(Calendars.SYNC_EVENTS, 1)
                        put(Calendars.VISIBLE, 1)
                        put(Calendars.CALENDAR_TIME_ZONE, "UTC")
                    },
                ),
            )
        }
        try {
            writeFixture {
                checkNotNull(
                    resolver.insert(
                        Events.CONTENT_URI.asAdapter(),
                        ContentValues().apply {
                            put(Events.CALENDAR_ID, ContentUris.parseId(calendar))
                            put(Events.TITLE, "Alarmoment School break")
                            put(Events.ALL_DAY, 1)
                            put(Events.EVENT_TIMEZONE, "UTC")
                            put(
                                Events.DTSTART,
                                date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                            )
                            put(
                                Events.DTEND,
                                date
                                    .plusDays(3)
                                    .atStartOfDay(ZoneOffset.UTC)
                                    .toInstant()
                                    .toEpochMilli(),
                            )
                        },
                    ),
                )
            }
            engine.refresh()
            waitFor { engine.data.value.choices.any { it.account == account } }
            val id = engine.data.value.choices.single { it.account == account }.id
            fun source() = engine.data.value.sources.singleOrNull { it.id == id }
            fun alarms() = engine.data.value.alarms.filter { it.source == id && it.active }
            tab("Calendars")
            ready("Categories")
            skipGuide()
            reveal(hasText(name))
            tap(name)
            reveal(hasText("Prefix"))
            tap("Prefix")
            ready("0 matching alarms")
            fun save(action: String, confirm: String) {
                reveal(hasText(action))
                tap(action)
                ready(confirm)
                tap(confirm)
            }
            for (spanish in listOf(false, true)) {
                if (spanish) {
                    reveal(hasText("Edit rules"))
                    tap("Edit rules")
                    reveal(hasText("Ring all-day events"))
                    tap("Ring all-day events")
                    save("Save rules", "Confirm rule")
                    waitFor { source()?.allDayMinutes == -1 && alarms().isEmpty() }
                    switchLocale("es")
                    reveal(hasText("Editar reglas"))
                    tap("Editar reglas")
                }
                val toggle =
                    if (spanish) "Sonar en eventos de todo el día" else "Ring all-day events"
                reveal(hasText(toggle))
                ui.onNodeWithText(toggle).assertIsOff().performClick()
                fits(toggle, 6)
                val clockPrefix = if (spanish) "Todo el día a " else "All-day at "
                val clock = hasText(clockPrefix, substring = true) and hasClickAction()
                reveal(clock)
                fits(
                    ui.onNode(clock).fetchSemanticsNode().config
                        .getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)
                        ?.joinToString("")
                        .orEmpty(),
                    3,
                )
                ui.onNode(clock).assertIsDisplayed().performClick()
                val hour = if (spanish) 14 else 10
                setTime(hour)
                ready(if (spanish) "1 alarma coincidente" else "1 matching alarm")
                reveal(clock)
                shot(if (spanish) "all-day-es" else "all-day-en")
                if (spanish) save("Guardar reglas", "Confirmar regla")
                else save("Connect calendar", "Confirm rule")
                waitFor {
                    source()?.allDayMinutes == hour * 60 + 25 &&
                        alarms().singleOrNull()?.state == State.ARMED
                }
                val expected =
                    date.atTime(hour, 25).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                assertEquals(expected, alarms().single().fire)
                assertEquals(0, engine.data.value.reports.getValue(id).allDay)
                assertTrue(engine.data.value.reports.getValue(id).upcoming.single().allDay)
            }
        } finally {
            runCatching { switchLocale("") }
            val id = engine.data.value.choices.firstOrNull { it.account == account }?.id
            engine.data.value.sources.singleOrNull { it.id == id }?.let {
                engine.disconnect(it)
                waitFor { engine.data.value.sources.none { row -> row.id == id } }
            }
            writeFixture { resolver.delete(calendar.asAdapter(), null, null) }
        }
    }
}
