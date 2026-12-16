package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class MoveTest {
    private val t = 12_000_000L
    private val item = Occurrence("uid", 0, "Walk", t, rowId = 11, transfer = "ical")
    private val source = Source("source", Mode.TIMED, 0, Task.PHRASE)
    private val target = Source("target", Mode.TIMED, 15 * 60, Task.RANDOM)
    private val initial =
        Rules.merge(source, item, null, 1, "My old phrase")!!.copy(state = State.ARMED, armed = 2)
    private val fitness = CalendarChoice(target.id, 2, "Fitness", "sample", true, false)

    private fun read(s: Source, vararg events: Occurrence, account: String = "sample") =
        ReadCalendar(
            s,
            fitness.copy(id = s.id, account = account),
            CalendarScan(events.toList()),
        )

    private fun move(newItem: Occurrence = item, account: String = "sample", old: Alarm = initial) =
        CalendarPlanner.changes(
            listOf(
                read(source, item.copy(missing = true)),
                read(target, newItem, account = account),
            ),
            listOf(old),
            100,
        )

    @Test
    fun primaryCalendarAlwaysDefaultsToPrefix() {
        assertEquals(Mode.PREFIX, fitness.copy(primary = true).suggestedMode())
        assertEquals(Mode.TIMED, fitness.suggestedMode())
    }

    @Test
    fun moveAppliesTargetRulesAndKeepsId() {
        val change = move().single()
        assertEquals(initial.id, change.next.id)
        assertEquals(target.id, change.next.source)
        assertEquals(Task.RANDOM, change.next.task)
        assertEquals(t - 900000, change.next.fire)
        assertEquals(State.DETECTED, change.next.state)
        assertEquals(0L, change.next.armed)
        assertNotEquals(initial.phrase, change.next.phrase)
    }

    @Test
    fun moveCanChangeRemoteIdAndPreserveICalendarIdentity() {
        val moved = move(item.copy(event = "new", rowId = 38)).single().next
        assertEquals(initial.id, moved.id)
        assertEquals("new", moved.event)
        assertEquals(38L, moved.rowId)
    }

    @Test
    fun confirmedMoveFromTombstoneDoesNotDependOnSourceOrder() {
        val tomb = read(source, item.copy(excluded = true, cancelled = true))
        val to = read(target, item)
        val plan = CalendarPlanner.changes(listOf(tomb, to), listOf(initial), 10)
        assertEquals(initial.id, plan.single().next.id)
        assertEquals(plan, CalendarPlanner.changes(listOf(to, tomb), listOf(initial), 10))
    }

    @Test
    fun duplicateRefreshIsInert() {
        val armed = move().single().next.copy(state = State.ARMED, armed = 130)
        val delta =
            CalendarPlanner.changes(listOf(read(source), read(target, item)), listOf(armed), 132)
        assertTrue(delta.isEmpty())
    }

    @Test
    fun unrelatedCopiesAreNeverMergedAcrossAccounts() {
        val plan = move(account = "different")
        assertEquals(2, plan.size)
        assertTrue(plan.any { it.next.id == initial.id && it.next.state == State.ARMED })
        assertTrue(plan.any { it.next.source == target.id && it.next.id != initial.id })
    }

    @Test
    fun sameTitleAndTimeNotIdentity() {
        val plan = move(item.copy(event = "other", rowId = 44, transfer = "other-calendar-id"))
        assertEquals(2, plan.size)
        assertNotEquals(initial.id, plan.single { it.next.source == target.id }.next.id)
    }

    @Test
    fun notMovedWhenStillLiveInBoth() {
        val plan =
            CalendarPlanner.changes(
                listOf(read(source, item), read(target, item)),
                listOf(initial),
                125,
            )
        assertNotEquals(initial.id, plan.single { it.next.source == target.id }.next.id)
    }

    @Test
    fun failureInOneSourceNeverRemovesItsAlarms() {
        assertTrue(CalendarPlanner.changes(listOf(read(target)), listOf(initial), 99999).isEmpty())
    }

    @Test
    fun movedFromUnconnectedCalendarSchedulesWithoutPrefix() {
        val next =
            CalendarPlanner.changes(listOf(read(target, item)), emptyList(), 20).single().next
        assertEquals(State.DETECTED, next.state)
        assertEquals(target.id, next.source)
    }

    @Test
    fun excludedByUserStaysExcludedOnMove() {
        val excluded = initial.copy(state = State.SKIP, custom = true)
        assertEquals(State.SKIP, move(old = excluded).single().next.state)
    }

    @Test
    fun inspectPrefixCalendarThenSelectOnlyOneEvent() {
        val prefix = source.copy(mode = Mode.PREFIX)
        val nextItem = item.copy(event = "unrelated", rowId = 88, transfer = "else")
        val scan = read(prefix, item, nextItem)
        assertTrue(CalendarPlanner.changes(listOf(scan), emptyList(), 200).isEmpty())
        val added =
            CalendarPlanner.changes(
                    listOf(scan),
                    emptyList(),
                    200,
                    EventSelection(source.id, item.eventKey()),
                )
                .single()
                .next
        assertEquals(item.event, added.event)
        assertTrue(added.custom)
        assertEquals(State.DETECTED, added.state)
        assertTrue(CalendarPlanner.changes(listOf(scan), listOf(added), 300).isEmpty())
    }

    @Test
    fun cancelledWhileInspectingCantBeArmed() {
        val scan = read(target, item.copy(excluded = true, cancelled = true))
        val added =
            CalendarPlanner.changes(
                listOf(scan),
                emptyList(),
                200,
                EventSelection(target.id, item.eventKey()),
            )
        assertTrue(added.isEmpty())
    }

    @Test
    fun expiredLeadCanBeExplicitlyScheduledAtStart() {
        val next =
            CalendarPlanner.changes(
                    listOf(read(target, item)),
                    emptyList(),
                    t - 5000,
                    EventSelection(target.id, item.eventKey()),
                )
                .single()
                .next
        assertEquals(t, next.fire)
        assertEquals(State.DETECTED, next.state)
    }

    @Test
    fun reportContainsTimedItemsAndExplainsSkippedItems() {
        val report =
            CalendarReport.from(
                CalendarScan(
                    listOf(
                        item,
                        item.copy(excluded = true, allDay = true),
                        item.copy(excluded = true, declined = true),
                        item.copy(cancelled = true),
                        item.copy(missing = true),
                        item.copy(start = 1),
                    ),
                ),
                100,
            )
        assertEquals(listOf(item), report.upcoming)
        assertEquals(1, report.allDay)
        assertEquals(1, report.declined)
    }

    @Test
    fun changingPhraseDoesNotRearmOrChangeClock() {
        val old = initial.copy(phrase = "Old")
        val new =
            CalendarPlanner.changes(listOf(read(source, item)), listOf(old), 500).single().next
        assertEquals(old.copy(phrase = new.phrase), new)
        assertNotEquals(old.phrase, new.phrase)
    }

    @Test
    fun contextPhrasesAreLocalizedAndDoNotReadEventTitles() {
        assertEquals("Time for my appointment", CalendarPhrases.text(source, "Doctor", false))
        assertEquals("Es hora de mi cita", CalendarPhrases.text(source, "Citas médicas", true))
        assertEquals("Time to get moving", CalendarPhrases.text(source, "Fitness", false))
        assertEquals("Revisar mi calendario Piano", CalendarPhrases.text(source, "Piano", true))
        assertEquals(
            "I am ready for today",
            CalendarPhrases.text(source, "local@example.test", false),
        )
        assertEquals("I am ready for today", CalendarPhrases.text(source, "09812345", false))
    }

    @Test
    fun privateOrPersonalPhraseWins() {
        assertEquals(
            "I am ready for today",
            CalendarPhrases.text(source.copy(phraseStyle = PhraseStyle.PRIVATE), "Travel", false),
        )
        assertEquals(
            "Grab the keys",
            CalendarPhrases.text(
                source.copy(phraseStyle = PhraseStyle.CUSTOM, customPhrase = "Grab the keys"),
                "Travel",
                true,
            ),
        )
    }

    @Test
    fun ringingInstanceKeepsItsOriginalPhrase() {
        val ringing = initial.copy(state = State.RINGING)
        assertTrue(
            CalendarPlanner.changes(listOf(read(source, item)), listOf(ringing), 200).isEmpty(),
        )
    }

    @Test
    fun bulkDisappearanceWaitsForProviderRecoveryButCancellationWins() {
        val other = item.copy(event = "second", rowId = 71, transfer = "different")
        val rows =
            listOf(
                initial,
                initial.copy(
                    id = "two",
                    event = other.event,
                    rowId = other.rowId,
                    transfer = other.transfer,
                ),
            )
        val missing = read(source, item.copy(missing = true), other.copy(missing = true))
        val flagged = CalendarPlanner.changes(listOf(missing), rows, 100).map { it.next }
        assertEquals(2, flagged.size)
        assertTrue(CalendarPlanner.changes(listOf(missing), flagged, 10_000).isEmpty())
        val cancelled =
            read(
                source,
                item.copy(cancelled = true, excluded = true),
                other.copy(cancelled = true, excluded = true),
            )
        assertTrue(
            CalendarPlanner.changes(listOf(cancelled), flagged, 11_000).all {
                it.next.state == State.CANCELLED
            },
        )
        assertTrue(
            CalendarPlanner.changes(listOf(read(source, item, other)), flagged, 11_000).all {
                it.next.state == State.ARMED && it.next.missingSince == 0L
            },
        )
        assertTrue(
            CalendarPlanner.changes(listOf(missing), flagged, 901_000).all {
                it.next.state == State.CANCELLED
            },
        )
    }
}
