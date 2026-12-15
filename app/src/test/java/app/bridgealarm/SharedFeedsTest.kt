package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class SharedFeedsTest {
    private val now = 1736000000000L
    private val source = Source("Private id", Mode.PREFIX, 10, Task.PHRASE, prefix = "Focus")
    private val g = AlarmGroup("g", "Team", "alex", "sam", 1, 3, true)
    private val grant = CalendarGrant.create(g.id, source, emptyList())
    private val event = Occurrence("id-secret", 0, "Focus: confidential", now + 120000)
    private val report =
        CalendarReport(
            listOf(event, event.copy(event = "other", title = "Focusing today")),
            checkedAt = now,
        )
    private val data =
        ViewData(
            sources = listOf(source),
            choices =
                listOf(
                    CalendarChoice(
                        source.id,
                        3,
                        "My calendar",
                        "sample@example.invalid",
                        true,
                        false,
                    ),
                ),
            calendarReady = true,
            reports = mapOf(source.id to report),
        )

    @Test
    fun onlyOpaqueKeysAndTimesLeaveThePhone() {
        val times = grant.preview(data, now)!!
        assertEquals(1, times.size)
        val request = grant.connect(g, times, false).toString()
        listOf(
                "Focus",
                "confidential",
                "Private id",
                "sample@example.invalid",
                "My calendar",
                "id-secret",
                "phrase",
            )
            .forEach { assertFalse(request.contains(it)) }
        assertEquals(grant, CalendarGrant.parse(grant.encode()))
    }

    @Test
    fun changingAPersonalPrefixCannotBroadenAnExistingAgreement() {
        val wider = source.copy(mode = Mode.TIMED, lead = 0)
        assertTrue(grant.differs(wider, emptyList()))
        assertEquals(1, grant.preview(data.copy(sources = listOf(wider)), now)!!.size)
        assertEquals(
            2,
            CalendarGrant.create("g", wider, emptyList())
                .preview(data.copy(sources = listOf(wider)), now)!!
                .size,
        )
    }

    @Test
    fun changesBetweenReviewAndSaveRequireAFreshReview() {
        val reviewed = grant.preview(data, now)!!
        assertTrue(grant.stillMatches(data, reviewed, now))
        val moved = report.copy(upcoming = listOf(event.copy(start = event.start + 60000)))
        assertFalse(
            grant.stillMatches(data.copy(reports = mapOf(source.id to moved)), reviewed, now),
        )
        assertFalse(
            grant.stillMatches(data.copy(sources = listOf(source.copy(lead = 5))), reviewed, now),
        )
        assertFalse(grant.stillMatches(data.copy(sources = emptyList()), reviewed, now))
        assertFalse(grant.stillMatches(data, reviewed, now + 121000))
        val other = SharedTime("other", 2, event.start, feed = "third-party")
        assertEquals(1, grant.overlappingTimes(g.copy(events = listOf(other)), reviewed))
        assertEquals(
            0,
            grant.overlappingTimes(
                g.copy(events = listOf(other.copy(feed = grant.feed))),
                reviewed,
            ),
        )
    }

    @Test
    fun noFalseCancellationsOnStaleFailedOrTruncatedReads() {
        fun read(r: CalendarReport) = grant.preview(data.copy(reports = mapOf(source.id to r)), now)
        assertNull(read(report.copy(seriesUnavailable = true)))
        assertNull(read(report.copy(reduced = true)))
        assertNull(read(report.copy(checkedAt = 0)))
        assertNull(grant.preview(data.copy(reports = emptyMap()), now))
        assertNull(grant.preview(data.copy(sources = emptyList()), now))
        assertTrue(read(report.copy(upcoming = emptyList()))!!.isEmpty())
    }
}
