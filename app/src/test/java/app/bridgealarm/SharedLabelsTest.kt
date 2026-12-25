package app.bridgealarm

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Short labels that several screens show read the same everywhere, in both languages. */
class SharedLabelsTest {
    private val previous = Locale.getDefault()

    @Before fun english() = Locale.setDefault(Locale.US)

    @After fun restore() = Locale.setDefault(previous)

    private fun spanish() = Locale.setDefault(Locale.forLanguageTag("es-MX"))

    @Test
    fun aDateIsWrittenTheSameWayOnTheWholeCard() {
        // Further away than "Today" and "Tomorrow".
        val later = LocalDate.now().plusDays(8)
        val at = later.atTime(LocalTime.NOON).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        for (language in listOf(::english, ::spanish)) {
            language()
            assertEquals(day(at), later.short())
            assertEquals(day(at), receiptDate(at))
            assertEquals(day(at), pauseDateLabel(later.toEpochDay()))
        }
    }

    @Test
    fun eachLanguagePutsTheDayAndTheMonthInItsOwnOrder() {
        val friday = LocalDate.of(2027, 1, 1)
        assertEquals("Fri, Jan 1", friday.short())
        assertEquals("Paused until Fri, Jan 1", pausedLabel(friday.toEpochDay()))
        spanish()
        assertTrue(friday.short(), Regex("vie\\.? 1 ene\\.?").matches(friday.short()))
    }

    @Test
    fun aNextRingOnAnotherDaySaysTheDay() {
        val noon = LocalTime.NOON
        fun noonIn(days: Long) =
            LocalDate.now().plusDays(days).atTime(noon).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("12:00 PM", nextLabel(noonIn(0), "12:00 PM"))
        assertEquals("Tomorrow 12:00 PM", nextLabel(noonIn(1), "12:00 PM"))
        assertEquals(LocalDate.now().plusDays(8).short() + " 12:00 PM", nextLabel(noonIn(8), "12:00 PM"))
        spanish()
        assertEquals("Mañana 12:00", nextLabel(noonIn(1), "12:00"))
    }

    @Test
    fun anAlertOnTheEveningBeforeItsEventSaysItsOwnDay() {
        val event = LocalDate.now().plusDays(9).atTime(6, 0).atZone(ZoneId.systemDefault())
        val start = event.toInstant().toEpochMilli()
        assertEquals("", otherDay(event.minusHours(6).toInstant().toEpochMilli(), start))
        for (language in listOf(::english, ::spanish)) {
            language()
            val evening = LocalDate.now().plusDays(8).short()
            assertEquals(" · $evening", otherDay(event.minusHours(8).toInstant().toEpochMilli(), start))
        }
    }

    @Test
    fun onlyAlarmsShowSeconds() {
        val minute = 1_798_000_020_000L
        assertEquals(minute, minute.wholeMinute())
        assertEquals(minute, (minute + 59_999L).wholeMinute())
        assertEquals(minute + 60_000L, (minute + 60_000L).wholeMinute())
    }

    @Test
    fun aCalendarRuleIsExplainedInWords() {
        assertEquals("Only titles starting with Focus", ruleLabel(Mode.PREFIX, "Focus"))
        assertEquals(
            "Only titles starting with Alarmoment or Alarma Reto",
            ruleLabel(Mode.PREFIX, null),
        )
        // A prefix kept from before says nothing about a rule that ignores titles.
        assertEquals("All timed events", ruleLabel(Mode.TIMED, "Focus"))
        assertEquals("Only the events you pick", ruleLabel(Mode.SELECT, "Focus"))
        spanish()
        assertEquals(
            "Solo títulos que empiezan por Alarmoment o Alarma Reto",
            ruleLabel(Mode.PREFIX, null),
        )
        assertEquals("Todos los eventos con hora", ruleLabel(Mode.TIMED, null))
    }

    @Test
    fun aReminderNamesOnlyTheDetailsThatChanged() {
        val plain = BubbleRule(text = "Drink water")
        assertNull(plain.changedLook())
        assertEquals("Text opacity 75%", plain.copy(textOpacity = 75).changedLook())
        assertEquals("Speed 0.5×", plain.copy(speedPercent = 50).changedLook())
        val both = plain.copy(textOpacity = 75, speedPercent = 50)
        assertEquals("Text opacity 75% · Speed 0.5×", both.changedLook())
        spanish()
        assertEquals("Opacidad del texto 75% · Velocidad 0,5×", both.changedLook())
    }
}
