package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class SharedFeedsTest {
    private val now = 1736000000000L
    private val source = Source("Private id", Mode.PREFIX, 10 * 60, Task.PHRASE, prefix = "Focus")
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
        val duplicate =
            data.choices.single().copy(id = "work", local = 4, account = "work@example.invalid")
        val view = data.copy(choices = data.choices + duplicate)
        assertEquals(
            "My calendar · sample@example.invalid",
            view.calendarLabels.getValue(source.id).full,
        )
        val times = grant.preview(view, now)!!
        assertEquals(1, times.size)
        val request = grant.connect(g, times, false).toString()
        listOf(
                "Focus",
                "confidential",
                "Private id",
                "sample@example.invalid",
                "work@example.invalid",
                "My calendar",
                "id-secret",
                "phrase",
            )
            .forEach { assertFalse(request.contains(it)) }
        assertEquals(grant, CalendarGrant.parse(grant.encode()))
    }

    @Test
    fun aCustomOffsetRequiresAnExplicitSupportedGroupTimeAndPreservesThePhoneTime() {
        val own = source.copy(leadSeconds = 3930)
        val custom = data.copy(sources = listOf(own))
        assertNull(own.sharedMinutePreset())
        assertTrue(runCatching { CalendarGrant.create(g.id, own, emptyList()) }.isFailure)
        val shared = CalendarGrant.create(g.id, own, emptyList(), sharedMinutes = 15)
        val reviewed = checkNotNull(shared.preview(custom, now))
        assertTrue(shared.stillMatches(custom, reviewed, now))
        assertFalse(shared.stillMatches(data, reviewed, now))
        val request = shared.connect(g, reviewed, false)
        assertEquals(15, request.getInt("lead"))
        assertFalse(request.has("personalLeadSeconds"))
        assertEquals(shared, CalendarGrant.parse(shared.encode()))
        val old = grant.encode().apply { remove("personalLeadSeconds") }
        assertEquals(grant, CalendarGrant.parse(old))
    }

    @Test
    fun changingAPersonalPrefixCannotBroadenAnExistingAgreement() {
        val wider = source.copy(mode = Mode.TIMED, leadSeconds = 0)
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
            grant.stillMatches(
                data.copy(sources = listOf(source.copy(leadSeconds = 5 * 60))),
                reviewed,
                now,
            ),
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

    @Test
    fun onlyTimesThatDifferSoonAreNewsForTheGroup() {
        val day = 86400000L
        val soon = event.copy(event = "soon", title = "Focus soon", start = now + 39 * day)
        val far = event.copy(event = "far", title = "Focus far", start = now + 41 * day)
        fun entry(o: Occurrence) = SharedEntry(sharedEvent(g.id, o.eventKey()), o.start)
        fun group(vararg shared: Occurrence) =
            g.copy(
                events =
                    shared.map { SharedTime(grant.feed + "/" + entry(it).key, 1, it.start, feed = grant.feed) },
            )
        fun news(shared: AlarmGroup, vararg calendar: Occurrence, r: CalendarReport = report) =
            grant.moved(
                shared,
                data.copy(reports = mapOf(source.id to r.copy(upcoming = calendar.toList()))),
                now,
            )
        assertFalse(news(group(event, soon), event, soon))
        assertTrue("A new date", news(group(event), event, soon))
        assertTrue("A cancelled one", news(group(event, soon), event))
        assertTrue("A moved one", news(group(event), event.copy(start = event.start + 60000)))
        // The calendar is read 45 days ahead, so a daily event adds one at the far end every day.
        assertFalse(news(group(event), event, far))
        assertFalse("It rang already", news(group(event.copy(event = "rang", start = now)), r = report))
        assertFalse("It can't be read", news(group(event), r = report.copy(reduced = true)))
        val many = List(61) { event.copy(event = "many$it", start = now + day + it) }
        assertFalse("Too many to share", news(group(event), *many.toTypedArray()))
    }
}
