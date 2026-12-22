package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AssistantSeriesTest {
    // A Tuesday evening, as in AlarmInterpreterTest.
    private val now: ZonedDateTime =
        ZonedDateTime.of(2026, 12, 15, 19, 5, 0, 0, ZoneId.of("America/Los_Angeles"))

    private fun read(input: String, spanish: Boolean = false) =
        AssistantBatch.read(input, now, spanish)

    private fun AlarmBatch.clocks() = drafts.map { it.idea.clock }

    @Test
    fun everyEightHoursBecomesThreeDailyAlarmsWithTheTitleInEitherLanguage() {
        for ((text, spanish, title) in
            listOf(
                Triple("Antibiotic every 8 hours from 7 am", false, "Antibiotic"),
                Triple("Antibiótico cada ocho horas desde las 7 de la mañana", true, "Antibiótico"),
            )) {
            val batch = read(text, spanish)
            assertNotNull(text, batch)
            assertEquals(text, listOf("07:00", "15:00", "23:00"), batch!!.clocks())
            assertTrue(text, batch.drafts.all { it.idea.title == title })
            assertTrue(text, batch.drafts.all { it.idea.days == 127 && it.idea.scheduledDay == 0L })
            assertTrue(text, batch.drafts.none { it.assumedMorning })
            assertTrue(text, batch.unclear.isEmpty() && batch.leftOut.isEmpty() && batch.course.isEmpty())
        }
    }

    @Test
    fun aStartWithoutAmOrPmIsMorningAndSaysSoOnThatAlarm() {
        val batch = read("Take my medicine every 6 hours starting at 8")!!
        assertEquals(listOf("08:00", "14:00", "20:00", "02:00"), batch.clocks())
        assertEquals(listOf(true, false, false, false), batch.drafts.map { it.assumedMorning })
        assertEquals("Take my medicine", batch.drafts.first().idea.title)
    }

    @Test
    fun aStopTimeAndWorkDaysLimitTheSeries() {
        for ((text, spanish) in
            listOf(
                "Drink water every 2 hours from 9 to 5 on weekdays" to false,
                "Beber agua cada 2 horas de 9 a 17 de lunes a viernes" to true,
            )) {
            val batch = read(text, spanish)
            assertNotNull(text, batch)
            assertEquals(text, listOf("09:00", "11:00", "13:00", "15:00", "17:00"), batch!!.clocks())
            assertTrue(text, batch.drafts.all { it.idea.days == Pattern.WEEKDAYS.days })
        }
    }

    @Test
    fun startingNowCountsFromTheCurrentTime() {
        val batch = read("Ice my knee every 12 hours starting now")!!
        assertEquals(listOf("19:05", "07:05"), batch.clocks())
    }

    @Test
    fun aCourseLengthIsNamedInsteadOfDropped() {
        val batch = read("Antibiotic every 8 hours from 7 am for 7 days")!!
        assertEquals(listOf("07:00", "15:00", "23:00"), batch.clocks())
        assertEquals("for 7 days", batch.course)
        assertEquals("Antibiotic", batch.drafts.first().idea.title)
    }

    @Test
    fun aSeriesThatCannotRepeatDailyIsNotGuessed() {
        for (text in
            listOf(
                "Antibiotic every 8 hours",
                "Stretch every 5 hours from 7 am",
                "Drink water every 2 hours from 8 am",
                "Antibiotic every 8 hours from 7 am tomorrow",
                "Antibiotic every 8 hours from 7 am until Friday",
            )) assertNull(text, read(text))
    }

    @Test
    fun anIntervalIsNotAQuestionAboutMorningOrEvening() {
        assertNull(AlarmInterpreter.choices("Drink water every two hours from 7"))
        assertTrue(AssistantSeries.mentions("cada 8 h desde las 7"))
        assertFalse(AssistantSeries.mentions("every other day at 7"))
    }
}
