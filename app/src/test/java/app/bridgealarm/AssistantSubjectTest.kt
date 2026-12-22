package app.bridgealarm

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AssistantSubjectTest {
    private val now: ZonedDateTime =
        ZonedDateTime.of(2026, 12, 15, 19, 5, 0, 0, ZoneId.of("America/Los_Angeles"))

    private fun titles(input: String, spanish: Boolean = false) =
        AssistantBatch.read(input, now, spanish)?.drafts?.map { it.idea.title }

    @Test
    fun theSubjectNamesEveryAlarmOfARequest() {
        for ((input, title) in
            listOf(
                "Three alarms to take antibiotics at 8 am, 4 pm and 11 pm" to "Take antibiotics",
                "Set 3 alarms for antibiotics at 8am, 4pm and 11pm" to "antibiotics",
                "Remind me to take antibiotics at 8am, 2pm and 8pm" to "Take antibiotics",
                "Antibiotics at 8am, 2pm and 8pm" to "Antibiotics",
                "Three antibiotic alarms at 8 am, 2 pm and 8 pm" to "Antibiotic",
                "I need to take antibiotics at 8 am, 2 pm and 8 pm" to "Take antibiotics",
                "take antibiotics at 8am, at 2pm and at 8pm every day" to "Take antibiotics",
                "Create 3 daily alarms called antibiotics at 8 am, 2 pm and 8 pm" to "antibiotics",
                "Set 3 alarms at 8am, 2pm and 8pm to take antibiotics" to "Take antibiotics",
                "At 8am, 2pm and 8pm remind me to take antibiotics" to "Take antibiotics",
                "Set alarms at 8am, 2pm and 8pm to take antibiotics every day" to "Take antibiotics",
                "Set alarms at 8am, 2pm and 8pm take antibiotics" to "Take antibiotics",
                "Set three alarms for my antibiotics, 8am, 2pm and 8pm" to "my antibiotics",
            )) assertEquals(input, List(3) { title }, titles(input))
    }

    @Test
    fun spanishRequestsKeepTheirSubject() {
        for ((input, title) in
            listOf(
                "Tres alarmas para tomar antibióticos a las 8, a las 14 y a las 20" to
                    "tomar antibióticos",
                "Recuérdame tomar antibióticos a las 8, a las 14 y a las 20" to
                    "Tomar antibióticos",
                "Antibióticos a las 8, a las 14 y a las 20" to "Antibióticos",
                "3 alarmas de antibióticos a las 8, a las 14 y a las 20" to "Antibióticos",
                "Pon tres alarmas de la medicina a las 8, a las 14 y a las 20" to "Medicina",
                "Recuérdame a las 8, a las 14 y a las 20 tomar antibióticos" to "Tomar antibióticos",
            )) assertEquals(input, List(3) { title }, titles(input, true))
    }

    @Test
    fun commandsAndDaysNeverBecomeATitle() {
        for (input in
            listOf(
                "Set 3 alarms at 7 am, 8 am and 9 am",
                "Can you set alarms at 7 am, 8 am and 9 am",
                "Tomorrow at 7 am, 8 am and 9 am",
                "Weekdays 6:00, 6:15 and 6:30 with memory",
                "I need alarms at 7 am, 8 am and 9 am",
                "Alarms every day at 7 am, 8 am and 9 am",
                "Morning at 7 am, 8 am and 9 am",
            )) assertEquals(input, List(3) { "My alarm" }, titles(input))
        for (input in
            listOf(
                "Necesito alarmas a las 7, a las 8 y a las 9",
                "Mañana a las 7, a las 8 y a las 9",
            )) assertEquals(input, List(3) { "Mi alarma" }, titles(input, true))
    }

    @Test
    fun aTimeOrAFillerAfterTheTimeIsNotASubject() {
        for (input in
            listOf(
                "Set an alarm at quarter to nine",
                "Alarm at 7 to ring every day",
                "Alarm from 9 to 5",
                "Alarm at 7 please",
                "Alarm at 7 with math",
            )) {
            val idea = AlarmInterpreter.parse(input, now, false)
            if (idea != null) assertEquals(input, "My alarm", idea.title)
        }
        assertEquals("Check the oven", AlarmInterpreter.parse("In 20 minutes to check the oven", now, false)!!.title)
        assertEquals("Meds", AlarmInterpreter.parse("Remind me at 8 am about the meds", now, false)!!.title)
    }

    @Test
    fun followUpEditsKeepTheDraftTitle() {
        val first = AlarmInterpreter.parse("Gym at 6 am", now, false)!!
        assertEquals("Gym", first.title)
        for (change in listOf("no, 7 am", "make it 7:15 am", "change it to 8 am", "actually 9 am"))
            assertEquals(change, "Gym", AlarmInterpreter.parse(change, now, false, first)!!.title)
    }

    @Test
    fun anHourAfterADayOrStartWordIsNotACountOfAlarms() {
        for (input in
            listOf(
                "Every day from 8 medication reminders",
                "Monday 8 gym alarms",
                "Tomorrow 7 exam alarms",
                "Cada día desde las 8 recordatorios",
                "El lunes 8 alarmas del gimnasio",
            )) assertEquals(input, input, AssistantSubject.withoutCount(input))
        for (input in listOf("Set 3 alarms for antibiotics", "I need 3 antibiotic alarms", "3 alarmas de antibióticos"))
            assertFalse(input, AssistantSubject.withoutCount(input).contains('3'))
    }

    @Test
    fun aNumberInsideAQuotedNameIsPartOfTheName() {
        val idea = AlarmInterpreter.parse("Alarm called \"Stop 3 alarms\" at 7 am", now, false)!!
        assertEquals("Stop 3 alarms", idea.title)
    }
}
