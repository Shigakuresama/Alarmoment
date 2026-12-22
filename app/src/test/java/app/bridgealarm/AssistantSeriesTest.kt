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
    fun everyAlarmOfASeriesUsesTheDefaultChallengeUnlessOneIsNamed() {
        fun tasks(text: String) =
            AssistantBatch.read(text, now, false, usual = Task.CODE)!!.drafts.map { it.idea.task }
        assertEquals(List(3) { Task.CODE }, tasks("Antibiotic every 8 hours from 7 am"))
        assertEquals(List(3) { Task.MATH }, tasks("Antibiotic every 8 hours from 7 am with math"))
        assertEquals(List(2) { Task.CODE }, tasks("Tomorrow at 7 am and at 9 pm"))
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

    @Test
    fun aDoseAfterMidnightRingsTheDayAfter() {
        val batch = read("Antibiotic every 8 hours from 4 pm on weekdays")!!
        assertEquals(listOf("16:00", "00:00", "08:00"), batch.clocks())
        // Monday to Friday, then Tuesday to Saturday for the two doses past midnight.
        assertEquals(listOf(31, 62, 62), batch.drafts.map { it.idea.days })
        val night = read("Check the baby every 2 hours from 10 pm to 2 am on Sundays")!!
        assertEquals(listOf("22:00", "00:00", "02:00"), night.clocks())
        assertEquals(listOf(64, 1, 1), night.drafts.map { it.idea.days })
    }

    @Test
    fun anAmountToDrinkIsNotReadAsHours() {
        for ((text, spanish) in
            listOf(
                "Every 2 hours, drink 1 to 8 glasses" to false,
                "Every 2 hours drink 1-2 glasses of water" to false,
                "Cada 2 horas toma de 1 a 8 vasos" to true,
            )) assertNull(text, read(text, spanish))
        assertEquals(
            listOf("09:00", "11:00", "13:00"),
            read("Stretch every 2 hours 9am-1pm")!!.clocks(),
        )
    }

    @Test
    fun anIntervalIsNeverOneAlarm() {
        // A short "h" must not slip through as a single alarm at 7.
        for (text in listOf("Stretch every five h from 7", "Stretch every 5 h at 7 am"))
            assertNull(text, AlarmInterpreter.parse(text, now, false))
    }

    @Test
    fun aQuotedNameIsNotAnInterval() {
        val text = "Set an alarm called \"Every 8 hours\" at 7 am"
        assertFalse(AssistantSeries.mentions(text))
        assertNull(read(text))
        val idea = AlarmInterpreter.parse(text, now, false)!!
        assertEquals("Every 8 hours", idea.title)
        assertEquals("07:00", idea.clock)
        // A real interval still reads, and the name keeps its own words.
        val batch = read("\"Notes from work\" every 8 hours from 7 am")!!
        assertEquals(listOf("07:00", "15:00", "23:00"), batch.clocks())
        assertEquals("Notes from work", batch.drafts.first().idea.title)
    }

    @Test
    fun aSpokenStopTimeEndsTheSeries() {
        assertEquals(listOf("09:00", "13:00", "17:00"),
            read("Drink water every 4 hours from 9 am to five pm")?.clocks())
        assertEquals(listOf("09:00", "11:00", "13:00", "15:00", "17:00"),
            read("Stretch every 2 hours from nine to five")?.clocks())
        assertEquals(listOf("09:00", "11:00", "13:00", "15:00", "17:00"),
            read("Estirar cada 2 horas de nueve a cinco", true)?.clocks())
        // A stop that can't be read is asked again instead of running all day.
        assertNull(read("Stretch every 2 hours from 9 am until lunch"))
    }

    @Test
    fun hoursRightBesideTheIntervalNeedNoFrom() {
        for (text in listOf(
            "Stretch every 2 hours 9 to 5 on weekdays",
            "Stretch 9 to 5 every 2 hours on weekdays",
        )) {
            val batch = read(text)
            assertEquals(text, listOf("09:00", "11:00", "13:00", "15:00", "17:00"), batch?.clocks())
            assertTrue(text, batch!!.drafts.all { it.idea.days == Pattern.WEEKDAYS.days })
        }
        assertNull(read("Every 2 hours, do reps 1 to 8"))
    }

    @Test
    fun aStopNamedAfterAMealOrPartOfTheDayIsAskedAbout() {
        for ((text, spanish) in
            listOf(
                "Stretch every 4 hours from 9 am to lunch" to false,
                "Stretch every 4 hours from 9 to bedtime" to false,
                "Estirar cada 4 horas de 9 a la cena" to true,
                "Stretch every 4 hours from 9 am to my lunch break" to false,
                "Stretch every 4 hours from 9 am to when I leave" to false,
                "Stretch every 4 hours from 9 am to end of day" to false,
                "Stretch every 4 hours from 9 am to sunset" to false,
                "Stretch every 4 hours from 9 am to work" to false,
                "Stretch every 4 hours from 9 am to a meeting" to false,
                "Estirar cada 4 horas de 9 al atardecer" to true,
                "Estirar cada 4 horas de 9 a salir del trabajo" to true,
                // Minutes the range can't take would end the series early.
                "Stretch every 4 hours from 9 am to five twenty pm" to false,
                "Estirar cada 4 horas de 9 a 5 y veinte" to true,
            )) assertNull(text, read(text, spanish))
        // What the alarm is for is not a stop, and "around" doesn't hide the hour.
        assertNotNull(read("Stretch every 4 hours from 9 am to loosen up"))
        for (purpose in listOf("treat the infection", "prevent back pain", "improve my posture", "avoid headaches"))
            assertNotNull(purpose, read("Stretch every 4 hours from 9 am to $purpose"))
        assertNotNull(read("Stretch every 8 hours from 7 am to take a walk"))
        assertNotNull(read("Estirar cada 8 horas de 7 a.m. a caminar", true))
        assertEquals(listOf("09:00", "13:00", "17:00"),
            read("Stretch every 4 hours from 9 am to around 5 pm")?.clocks())
    }

    @Test
    fun spokenMinutesAndNoonKeepTheirTimeInARange() {
        for ((text, spanish, clocks) in
            listOf(
                Triple("Stretch every 4 hours from half past 9 to 5 pm", false, "09:30 13:30"),
                Triple("Stretch every 4 hours from 9 to five thirty pm", false, "09:00 13:00 17:00"),
                Triple("Stretch every 2 hours from 9 am to half past one", false, "09:00 11:00 13:00"),
                Triple("Stretch every 4 hours from 9 o'clock to 5 o'clock", false, "09:00 13:00 17:00"),
                Triple("Estirar cada 4 horas de 9 y media a 5 de la tarde", true, "09:30 13:30"),
                Triple("Estirar cada 2 horas de 9 al mediodía", true, "09:00 11:00"),
                Triple("Stretch every 4 hours from 9:03 am to five oh five pm", false, "09:03 13:03 17:03"),
            )) {
            val batch = read(text, spanish)
            assertEquals(text, clocks, batch?.clocks()?.joinToString(" "))
            assertEquals(text, if (spanish) "Estirar" else "Stretch", batch?.drafts?.first()?.idea?.title)
        }
    }

    @Test
    fun anEarlyAlertAfterARangeIsNotReadAsMoreMinutes() {
        for ((said, seconds) in
            listOf(
                "9 am to 5 pm ten minutes early" to 600,
                "9 am to 5 pm thirty seconds early" to 30,
                "9 am to 5 pm forty five minutes early" to 2700,
                // Without AM or PM the start must not take the number as its own minutes.
                "9 to 5 thirty minutes early" to 1800,
                "9 to 5 fifteen minutes early" to 900,
            )) {
            val batch = read("Stretch every 4 hours from $said")
            assertNotNull(said, batch)
            assertEquals(said, listOf("09:00", "13:00", "17:00"), batch!!.clocks())
            assertTrue(said, batch.drafts.all { it.idea.leadSeconds == seconds })
        }
    }
}
