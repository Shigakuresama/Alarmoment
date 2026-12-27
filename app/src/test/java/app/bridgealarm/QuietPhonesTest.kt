package app.bridgealarm

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Phones stay quiet while nothing changes. The recorded replies are checked against the real request
 * handler on every server test run.
 */
class QuietPhonesTest {
    private val hour = 3_600_000L
    private val examples =
        JSONObject(
            checkNotNull(javaClass.getResourceAsStream("/quiet-phones.json")).bufferedReader().use {
                it.readText()
            },
        )

    private fun reply(stage: String) = examples.getJSONObject(stage)

    private fun view(stage: String) = SharedView.parse(reply(stage))

    @Test
    fun aQuietPhoneCountsUntilItMissesItsNextLook() {
        val slept = view("slept")
        val g = slept.groups.single()
        val e = g.events.single()
        val until = g.receipts.first().until
        assertTrue("Two hours of silence are fine", g.allScheduled(e, slept.now))
        assertTrue(g.allScheduled(e, until))
        assertFalse(g.allScheduled(e, until + 1))

        val missed = view("missed")
        val later = missed.groups.single()
        assertFalse(later.allScheduled(later.events.single(), missed.now))
        val counted = later.activePhones.filter {
            checkNotNull(later.receipt(it, e)).current(e, missed.now)
        }
        assertEquals("Only sam missed the look", listOf("alex"), counted)
    }

    @Test
    fun aReportFromAnOlderServiceStillCountsForHalfAnHour() {
        val report = PhoneReceipt("alex", "run/day1", 1, 9 * hour, "armed", seen = hour)
        assertTrue(report.fresh(hour + 1_800_000))
        assertFalse(report.fresh(hour + 1_800_001))
        assertFalse("A clock that was wrong", report.fresh(hour - 60_001))
    }

    @Test
    fun askingGoogleToForgetAPhoneEndsOnlyAfterATryWithAConnection() {
        val left = 5 * hour
        val month = left + 30 * 24 * hour
        assertFalse(hopeless(left, month, connected = true))
        assertTrue("Google may not know it any more", hopeless(left, month + 1, connected = true))
        assertFalse("It was in a drawer", hopeless(left, month + 1, connected = false))
    }

    @Test
    fun theServiceSaysWhenToLookAgain() {
        // This phone's clock may be a little off. The wait counts, not the hour.
        val here = reply("offer").getLong("now") + 90_000
        assertEquals(here + 3 * hour, nextLook(reply("offer"), here))
        assertEquals(here + 21 * hour, nextLook(reply("missed"), here))
        val now = 1_000_000L
        fun wait(next: Long?) =
            nextLook(payload("now" to 5000L).apply { if (next != null) put("next", next) }, now) - now
        assertEquals("An older service", 3 * hour, wait(null))
        assertEquals("Never at once, or without end", 3 * hour, wait(5000L))
        assertEquals(3 * hour, wait(5000L + 27 * hour))
    }

    @Test
    fun aLookIsDueOnceItsTimeHasCome() {
        val memory = SyncMemory(due = 10 * hour)
        assertFalse(memory.lookDue(10 * hour - 1))
        assertTrue(memory.lookDue(10 * hour))
        assertTrue("The clock went back by days", memory.lookDue(-20 * hour))
        assertTrue("Never looked before", SyncMemory().lookDue(hour))
    }

    @Test
    fun onlyAnOfferForThisAppIsUsed() {
        val offer = checkNotNull(PushOffer.read(reply("offer"), "app.bridgealarm.dev"))
        assertEquals("sample-project", offer.project)
        assertEquals("fictional-public-key-0001", offer.key)
        assertEquals("1:123456789012:android:abcdef0123456789", offer.app)
        assertNull(PushOffer.read(reply("offer"), "com.example.other"))
        assertNull("It already knows how to reach this phone", PushOffer.read(reply("slept"), "app.bridgealarm.dev"))
    }

    @Test
    fun aFriendsAnswerIsAskedForUntilRightBeforeTheAlarm() {
        val minute = 60_000L
        fun due(left: Long, by: String = "sam", state: String = "pending") =
            SharedView(
                    "id",
                    "sam",
                    listOf(
                        AlarmGroup(
                            "g", "Study", "alex", "sam", 1, 0, true,
                            checks = listOf(SharedCheck("c", by, "Morning", now + left, state, 1)),
                        ),
                    ),
                    now,
                )
                .answerDue(now)
        assertEquals(now + 50 * minute, due(60 * minute))
        assertEquals("Asked for late", now + minute, due(9 * minute))
        assertEquals(now + 2 * minute, due(8 * minute))
        assertEquals(now + 1, due(2 * minute + 1))
        assertNull("Too late to set an alarm", due(2 * minute))
        assertNull("It rings on the other phone", due(60 * minute, by = "alex"))
        assertNull(due(60 * minute, state = "accepted"))
    }

    private fun line(event: String, state: String, at: Long = hour) =
        payload("group" to "g", "event" to event, "revision" to 1L, "at" to at, "state" to state)

    @Test
    fun onlyWhatTheServiceHasNotHeardIsNews() {
        val report = JSONArray(listOf(line("run/day1", "armed"), line("run/day2", "armed")))
        val memory = SyncMemory(told = report.lines())
        assertEquals(2, report.lines().size)
        assertFalse(memory.unheard(report))
        assertFalse("A date that has passed", memory.unheard(JSONArray(listOf(line("run/day2", "armed")))))
        assertTrue(memory.unheard(JSONArray(listOf(line("run/day1", "stopped"), line("run/day2", "armed")))))
        assertTrue(memory.unheard(JSONArray(listOf(line("run/day2", "armed", 2 * hour)))))
        assertTrue(SyncMemory().unheard(report))
        assertFalse(SyncMemory().unheard(JSONArray()))
    }

    @Test
    fun whatWasToldSurvivesARestart() {
        val memory =
            SyncMemory(
                due = 9 * hour,
                told = setOf("a", "b"),
                toldAt = hour,
                zone = "Europe/Madrid",
                held = true,
                behind = true,
                address = "synthetic-phone-address",
                reachable = true,
            )
        assertEquals(memory, SyncMemory.parse(JSONObject(memory.encode().toString())))
        assertEquals("Saved by an earlier version", SyncMemory(), SyncMemory.parse(null))
    }

    private val now = 100 * hour

    private fun event(id: String, at: Long) = SharedTime(id, 1, at, alarm = id.substringBefore('/'))

    @Test
    fun aSavedViewDropsWhatTheServiceWouldHaveDropped() {
        val ago = now - 2 * hour
        val run = SharedAlarm("run", "alex", "Trail run", ago - 1, "UTC", 0, 0)
        val swim = SharedAlarm("swim", "alex", "Morning swim", now - 72 * hour, "UTC", 127, 0)
        val g =
            AlarmGroup(
                "club",
                "Saturday club",
                "alex",
                "sam",
                1,
                0,
                true,
                alarms = listOf(run, run.copy(id = "walk", at = ago), swim),
                events = listOf(event("run/once", ago - 1), event("walk/once", ago), event("swim/x", now + hour)),
            )
        val settled = SharedView("id", "sam", listOf(g), now).settled(now).groups.single()
        assertEquals(listOf("walk", "swim"), settled.alarms.map { it.id })
        assertEquals(listOf("walk/once", "swim/x"), settled.events.map { it.id })
        // Without this, a phone that looks once a day would list last week's alarm as missed again.
        val rows = SharedPlan.forPhone(
            SharedView("id", "sam", listOf(g), now).settled(now), emptyList(), now, Task.MATH, "Practice")
        assertEquals(setOf("walk/once", "swim/x"), rows.write.map { it.event }.toSet())
    }

    @Test
    fun aSavedCheckEndsOnTimeButAStrictOneNeverEndsByItself() {
        fun state(state: String, at: Long, strict: Boolean = false) =
            SharedView(
                    "id",
                    "sam",
                    listOf(
                        AlarmGroup(
                            "g", "Study", "alex", "sam", 1, 0, true,
                            checks = listOf(SharedCheck("c", "sam", "Morning", at, state, 1, strict = strict)),
                        ),
                    ),
                    now,
                )
                .settled(now)
                .groups.single().checks.single().state
        assertEquals("accepted", state("accepted", now - 1_800_000 + 1))
        assertEquals("expired", state("accepted", now - 1_800_000))
        assertEquals("pending", state("pending", now + 1))
        assertEquals("expired", state("pending", now))
        assertEquals("accepted", state("accepted", now - 80 * hour, strict = true))
        assertEquals("confirmed", state("confirmed", now - hour))
    }
}
