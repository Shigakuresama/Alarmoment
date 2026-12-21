package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class CalendarStatusTest {
    private val choice =
        CalendarChoice("active-id", 17L, "Appointments", "lab@example.test", true, false)
    private val source = Source(choice.id, Mode.TIMED, 15 * 60, Task.PHRASE)
    private val event = Occurrence("private-identifier", 0, "Confidential note", 1999123456000L)
    private val alarm =
        Alarm(
            "secret-row",
            event.title,
            event.start,
            Task.PHRASE,
            choice.id,
            event.event,
            state = State.ARMED,
        )
    private val read = CalendarReport(listOf(event), 1, 2, checkedAt = 1999123450000L)

    private fun status(
        report: CalendarReport? = read,
        sync: Boolean = true,
        auto: Boolean? = true,
        alarms: List<Alarm> = listOf(alarm),
    ): CalendarStatus {
        val reports = if (report == null) emptyMap() else mapOf(source.id to report)
        return CalendarStatus.from(
            ViewData(alarms = alarms, reports = reports, automaticSync = auto),
            choice.copy(sync = sync),
            source,
        )
    }

    @Test
    fun unreadableIsNotEmpty() {
        val failure = status(null)
        assertEquals(CalendarRead.UNAVAILABLE, failure.read)
        assertNull(failure.events)
        assertEquals(1, failure.scheduled)
        val empty = status(read.copy(upcoming = emptyList()))
        assertEquals(CalendarRead.EMPTY, empty.read)
        assertEquals(0, empty.events)
    }

    @Test
    fun disabledSyncNeverShowsCachedDataAsFresh() {
        val disabled = status(sync = false)
        assertEquals(CalendarRead.DISABLED, disabled.read)
        assertNull(disabled.events)
        assertTrue(disabled.needsHelp)
        assertEquals(1, disabled.scheduled)
    }

    @Test
    fun partialSeriesAreNotReportedAsAnEmptyCalendar() {
        assertEquals(
            CalendarRead.PARTIAL,
            status(read.copy(upcoming = emptyList(), seriesUnavailable = true)).read,
        )
        assertTrue(status(read.copy(reduced = true)).needsHelp)
    }

    @Test
    fun globalSwitchIsAdvisory() {
        val paused = status(auto = false)
        assertEquals(CalendarRead.READY, paused.read)
        assertEquals(1, paused.scheduled)
        assertTrue(paused.needsHelp)
        assertFalse(status(auto = null).needsHelp)
    }

    @Test
    fun localCheckIncludesOnlyThisCalendar() {
        val check =
            status(
                alarms =
                    listOf(
                        alarm.copy(missingSince = 100),
                        alarm.copy(id = "alt", state = State.ERROR),
                        alarm.copy(source = "another"),
                    ),
            )
        assertEquals(1, check.rechecking)
        assertEquals(1, check.errors)
        assertEquals(1, check.scheduled)
        assertTrue(check.needsHelp)
    }

    @Test
    fun statusContainsNoAccountLabelIdentifierTitleTimeOrPhrase() {
        val value = status().compact("test-version", "16")
        assertTrue(value.contains("test-version"))
        for (secret in
            listOf(
                choice.account,
                choice.name,
                choice.id,
                alarm.title,
                alarm.phrase,
                alarm.event,
                alarm.id,
                alarm.start.toString(),
                read.checkedAt.toString(),
            )) {
            assertFalse(value.contains(secret))
        }
    }

    @Test
    fun assistantUsesTheLinkedDestination() {
        val connected =
            voiceExample(
                listOf(choice.copy(id = "other", name = "Alarmas Reto"), choice),
                listOf(source),
            )
        assertTrue(connected.example.contains(choice.name))
        assertFalse(connected.example.contains("Alarmas Reto"))
        assertFalse(connected.example.contains(choice.account))
    }

    @Test
    fun primaryExampleRespectsPrefixAndHidesAccount() {
        val example =
            voiceExample(
                listOf(choice.copy(primary = true, name = choice.account)),
                listOf(source.copy(mode = Mode.PREFIX)),
            )
        assertTrue(example.example.contains("Alarmoment "))
        assertFalse(example.example.contains(choice.account))
    }

    @Test
    fun assistantDoesNotSendPeopleToAnUnlinkedCalendar() {
        val unavailable = voiceExample(emptyList(), listOf(source))
        assertFalse(unavailable.example.contains("Alarmas Reto"))
        val email = voiceExample(listOf(choice.copy(name = choice.account)), listOf(source))
        assertFalse(email.example.contains(choice.account))
    }

    @Test
    fun twoSourcesRequireAnExplicitChoiceEvenWhenOneIsAutomatic() {
        val other = choice.copy(id = "auto", name = "Work")
        val choices = listOf(choice, other)
        val sources = listOf(source.copy(mode = Mode.SELECT), source.copy(id = "auto"))
        val undecided = voiceExample(choices, sources)
        assertFalse(undecided.example.contains("Work"))
        assertFalse(undecided.example.contains("Appointments"))
        assertFalse(voiceExample(listOf(other), sources, choice.id).example.contains("Work"))
        assertFalse(voiceExample(emptyList(), emptyList()).example.contains("Alarmas Reto"))
        val example =
            voiceExample(
                choices,
                sources,
                "auto",
            )
        assertTrue(example.example.contains("Work"))
        assertFalse(example.example.contains("Appointments"))
        val manual = voiceExample(listOf(choice), listOf(source.copy(mode = Mode.SELECT)))
        assertNotEquals(example.note, manual.note)
    }

    @Test
    fun lockedBootUsesLastAppLanguageOnlyUntilFirstUnlock() {
        assertEquals("es", BridgeLanguage.choose(false, "en", "es"))
        assertEquals("en", BridgeLanguage.choose(false, "es", "en"))
        assertEquals("es", BridgeLanguage.choose(false, "es", null))
        assertEquals("en", BridgeLanguage.choose(true, "en", "es"))
        assertEquals("es", BridgeLanguage.choose(true, "es", "en"))
        assertEquals("en", BridgeLanguage.choose(false, "fr", "fr"))
    }

    @Test
    fun discoveryReportsOnlyCounts() {
        val view =
            ViewData(
                choices =
                    listOf(
                        choice.copy(duplicateCopies = 1),
                        choice.copy(
                            id = "off",
                            sync = false,
                            syncState = CalendarSyncState.SYNC_OFF,
                            accountTypeBucket = AccountTypeBucket.LOCAL,
                        ),
                        choice.copy(
                            id = "copies",
                            sync = false,
                            syncState = CalendarSyncState.AMBIGUOUS_COPIES,
                            duplicateCopies = 2,
                            accountTypeBucket = AccountTypeBucket.OTHER,
                        ),
                    ),
                skippedCalendars = 4,
            )
        val found = CalendarDiscovery.from(view)
        assertEquals(CalendarDiscovery(3, 1, 1, 3, 4, 1, 1, 1), found)
        val text = CalendarStatus.from(view, choice, source).compact("test-version", "16")
        for (line in found.lines()) assertTrue(text.contains(line))
        assertFalse(text.contains(choice.name))
        assertFalse(text.contains(choice.account))
    }
}
