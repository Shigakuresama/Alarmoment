package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AssistantBatchTest {
    // A Tuesday evening, as in AlarmInterpreterTest.
    private val now: ZonedDateTime =
        ZonedDateTime.of(2026, 12, 15, 19, 5, 0, 0, ZoneId.of("America/Los_Angeles"))
    private val tomorrow = now.toLocalDate().plusDays(1).toEpochDay()

    private fun read(input: String, spanish: Boolean = false) =
        AssistantBatch.read(input, now, spanish)

    private fun AlarmBatch.ideas() = drafts.map { it.idea }

    @Test
    fun oneRequestWithThreeTimesMakesThreeAlarmsInEitherLanguage() {
        for ((text, spanish) in
            listOf(
                "Weekdays 6:00 with math, 6:15 with QR and 6:30 with memory" to false,
                "De lunes a viernes 6:00 con matemáticas, 6:15 con QR y 6:30 con memoria" to true,
            )) {
            val batch = read(text, spanish)
            assertNotNull(text, batch)
            val ideas = batch!!.ideas()
            assertEquals(text, listOf("06:00", "06:15", "06:30"), ideas.map { it.clock })
            assertEquals(text, listOf(Task.MATH, Task.QR, Task.MEMORY), ideas.map { it.task })
            assertTrue(text, ideas.all { it.days == Pattern.WEEKDAYS.days && it.explicitTask })
            assertTrue(text, batch.drafts.none { it.assumedMorning })
            assertTrue(text, batch.unclear.isEmpty() && batch.leftOut.isEmpty())
        }
    }

    @Test
    fun sharedDayAndChallengeApplyToEveryClauseWithoutTheirOwn() {
        // The challenge is said once at the end; it applies to both. Both are tomorrow.
        val batch = read("Tomorrow at 7 and 7:30 with memory")!!
        val (first, second) = batch.drafts
        assertEquals("07:00", first.idea.clock)
        assertTrue("No AM or PM was given", first.assumedMorning)
        assertEquals("07:30", second.idea.clock)
        assertFalse(second.assumedMorning)
        assertTrue(batch.ideas().all { it.scheduledDay == tomorrow && it.days == 0 })
        assertTrue(batch.ideas().all { it.task == Task.MEMORY && it.explicitTask })
        // A clause with its own challenge keeps it; later clauses follow the nearest earlier one.
        val mixed = read("Weekends 8:00 with QR, 8:30 and 9:00 with math")!!.ideas()
        assertEquals(listOf(Task.QR, Task.QR, Task.MATH), mixed.map { it.task })
        assertTrue(mixed.all { it.days == 96 })
        // Days stated in one clause do not override another clause's own days.
        val own = read("Weekdays at 7 am and weekends at 9 am")!!.ideas()
        assertEquals(listOf(31, 96), own.map { it.days })
    }

    @Test
    fun amOrPmSaidOnceAppliesToTheOthers() {
        val evening = read("Tomorrow at 8 and 9 pm with math")!!
        assertEquals(listOf("20:00", "21:00"), evening.ideas().map { it.clock })
        assertTrue(evening.drafts.none { it.assumedMorning })
        val spanish = read("Mañana a las 6 y a las 7 de la tarde", spanish = true)!!
        assertEquals(listOf("18:00", "19:00"), spanish.ideas().map { it.clock })
        val label = read("Weekdays at 6:30 am for work, 7:00 and 7:30")!!.ideas()
        assertEquals(listOf("work", "work", "work"), label.map { it.title })
        val early = read("Tomorrow at 6 am and 7 am, 5 minutes early")!!.ideas()
        assertEquals(listOf(300, 300), early.map { it.leadSeconds })
    }

    @Test
    fun anythingThatIsNotOneClearTimePerClauseIsNamedNotDropped() {
        val batch = read("Tomorrow at 7 am with math and memory, 8 am with QR")!!
        assertEquals(listOf("08:00"), batch.ideas().map { it.clock })
        assertEquals(listOf("Tomorrow at 7 am with math and memory"), batch.unclear)
        // Today at 7 am has already passed at 19:05.
        val past = read("Today at 7 am and 9 pm")!!
        assertEquals(listOf("21:00"), past.ideas().map { it.clock })
        assertEquals(listOf("Today at 7 am"), past.unclear)
        assertNull(read("at 27:50 and at 29:00"))
    }

    @Test
    fun atMostTenAlarmsAndTheRestAreListed() {
        val times = (1..12).joinToString(", ") { "%02d:%02d".format(5 + it / 6, (it % 6) * 10) }
        val batch = read("Weekdays $times")!!
        assertEquals(AssistantBatch.LIMIT, batch.drafts.size)
        assertEquals(2, batch.leftOut.size)
        assertTrue(batch.ideas().all { it.days == Pattern.WEEKDAYS.days })
    }

    @Test
    fun singleAlarmPhrasingsAreNotBatches() {
        for (text in
            listOf(
                "Weekdays at 7 am with memory",
                "Tomorrow at half past eight with memory",
                "Mañana a las ocho y media con memoria",
                "a las 8 y media",
                "in 1 hour and 20 minutes",
                "en una hora y media",
                "Despiértame every lunes, miércoles, and viernes at 7:15 AM",
                "at 10 am with math and memory",
                "7 pm or 8 pm",
                "De lunes a viernes a las 7 de la mañana con memoria",
                "Weekdays at 7:30 AM, 10 minutes early",
                "Set an alarm for December 20 at 06:30 for gardening",
                "a las 7 y 15",
            )) {
            assertNull(text, read(text))
            assertEquals(text, 1, AssistantBatch.clauses(text).size)
        }
        assertEquals(
            listOf("Weekdays 6:00 with math", "6:15 with QR", "6:30 with memory"),
            AssistantBatch.clauses("Weekdays 6:00 with math, 6:15 with QR and 6:30 with memory"),
        )
        assertEquals(
            listOf("a las 7", "a las 9"),
            AssistantBatch.clauses("a las 7 y luego a las 9"),
        )
        // Quoted labels are never split.
        assertEquals(1, AssistantBatch.clauses("At 7 am for “6 and 7”").size)
    }

    @Test
    fun aBeforeEventClauseIsItsOwnAlarm() {
        val event = now.plusDays(2).withHour(11).withMinute(0).toInstant().toEpochMilli()
        for ((text, spanish) in
            listOf(
                "Tomorrow at 7 am and 15 minutes before my next event" to false,
                "Mañana a las 7 de la mañana y 15 minutos antes de mi próxima reunión" to true,
            )) {
            val batch = AssistantBatch.read(text, now, spanish, event)
            assertNotNull(text, batch)
            val (first, second) = batch!!.ideas()
            assertEquals(text, "07:00", first.clock)
            assertEquals(text, tomorrow, first.scheduledDay)
            assertEquals(text, "10:45", second.clock)
            assertTrue(text, second.fromEvent)
            assertEquals(text, now.toLocalDate().plusDays(2).toEpochDay(), second.scheduledDay)
        }
    }

    @Test
    fun spanishMinutesAfterYStayWithTheirHour() {
        assertEquals(
            listOf("Mañana a las 7 y 15 con cálculo", "a las 8 con memoria"),
            AssistantBatch.clauses("Mañana a las 7 y 15 con cálculo y a las 8 con memoria"),
        )
        // Digits after "y" are not a time the reader knows, so that clause is named as unclear.
        val digits = read("Mañana a las 7 y 15 con cálculo y a las 8 con memoria", spanish = true)!!
        assertEquals(listOf("Mañana a las 7 y 15 con cálculo"), digits.unclear)
        assertEquals(listOf("08:00"), digits.ideas().map { it.clock })
        val words =
            read("Mañana a las 7 y quince con cálculo y a las 8 con memoria", spanish = true)!!
        assertEquals(listOf("07:15", "08:00"), words.ideas().map { it.clock })
        assertEquals(listOf(Task.MATH, Task.MEMORY), words.ideas().map { it.task })
        assertTrue(words.ideas().all { it.scheduledDay == tomorrow })
        // English "and" between two hours still makes two alarms.
        assertEquals(2, AssistantBatch.clauses("Tomorrow at 7 and 15 with math").size)
    }

    @Test
    fun spokenAmPmAndNightCarryToTheOtherClauses() {
        val english = read("Tomorrow at seven pm and at eight")!!
        assertEquals(listOf("19:00", "20:00"), english.ideas().map { it.clock })
        assertTrue(english.drafts.none { it.assumedMorning })
        val spanish = read("Mañana a las 8 por la noche y a las 9", spanish = true)!!
        assertEquals(listOf("20:00", "21:00"), spanish.ideas().map { it.clock })
        assertTrue(spanish.drafts.none { it.assumedMorning })
        // A single request with "por la noche" no longer needs the AM or PM question.
        assertEquals("20:00", AlarmInterpreter.parse("Mañana a las 8 por la noche", now, true)!!.clock)
    }

    @Test
    fun halfPastAndQuarterNeedNoAt() {
        val english = read("Tomorrow at half past seven pm and half past eight")!!
        assertEquals(listOf("19:30", "20:30"), english.ideas().map { it.clock })
        val quarter = read("Tomorrow at quarter past seven am and quarter to eight")!!
        assertEquals(listOf("07:15", "07:45"), quarter.ideas().map { it.clock })
        val spanish = read("Mañana a las siete y media y a las ocho y cuarto", spanish = true)!!
        assertEquals(listOf("07:30", "08:15"), spanish.ideas().map { it.clock })
        assertTrue(spanish.drafts.all { it.assumedMorning })
    }
}
