package app.bridgealarm

import android.app.NotificationManager
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** All accounts and calendar data are synthetic on a disposable pair of emulators. */
class GroupFlowsTest : PhoneFlow() {
    private val args = InstrumentationRegistry.getArguments()

    @org.junit.Before
    fun requireDisposableService() {
        val origin = args.getString("testOrigin")
        check(origin != null && pinned(origin)) {
            "Use a dedicated hosted test service and supply its testOrigin"
        }
        if (!engine.prefs.getBoolean(SETUP_DONE, false)) {
            ready("Skip for now")
            choose("Skip for now")
        }
    }

    private val person
        get() = args.getString("person") ?: "alex"

    private val member
        get() = args.getString("other") ?: "sam"

    private val service
        get() = ui.activity.groups()

    private val group
        get() = service.state.value.view?.groups?.find { it.name == "Morning crew" }

    private fun awaitSync(condition: () -> Boolean) {
        val groups = service
        waitFor(22000) {
            val state = groups.state.value
            check(state.issue.isEmpty()) { "Sync error " + state.issue }
            !state.saving && condition()
        }
        ui.waitForIdle()
    }

    private fun login() {
        tab("Groups")
        if (service.access.mode.value == SharingMode.ASK) {
            ready("When were you born?")
            fill("Month", "3")
            fill("Day", "12")
            fill("Year", "1991")
            choose("Continue")
            ready("Before you connect")
            shot("safety")
            choose("Continue to Groups")
        }
        waitFor { service.state.value.ready }
        if (service.state.value.view == null) {
            ready("Create Alarmoment account")
            if (args.getString("login") == "yes") tap("Sign in")
            if (person == "alex") shot("signup")
            fill("Username", person)
            val password =
                if (person.startsWith("qa_")) {
                    val login = java.io.File(ui.activity.noBackupFilesDir, "synthetic-passphrase")
                    check(login.isFile)
                    login.readText().trim()
                } else "Disposable test login 593"
            fill("Password", password)
            if (args.getString("login") != "yes") choose("I accept the group terms")
            choose(
                if (args.getString("login") == "yes") "Sign in to Alarmoment"
                else "Create Alarmoment account",
            )
            if (args.getString("login") == "yes") tap("Confirm")
        }
        awaitSync { service.state.value.view?.me == person && !service.state.value.offline }
    }

    private fun reveal(label: String) {
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
        ui.onNodeWithText(label).performScrollTo()
    }

    private fun openGroup() {
        login()
        awaitSync { group != null }
        ready("Open group")
        choose("Open group")
        ready("Morning crew")
        ui.waitForIdle()
    }

    @Test
    fun account() {
        login()
        ready("New group")
        shot("account")
    }

    @Test
    fun invite() {
        login()
        if (group == null) {
            ready("New group")
            tap("New group")
            fill("Group name", "Morning crew")
            fill("Friend’s username", member)
            ui.onNodeWithText("Delete group alarms").performScrollTo()
            shot("grant")
            tap("Review")
            ready("Send invitation")
            shot("invite")
            tap("Send invitation")
            awaitSync { group != null }
        }
        assertFalse(group!!.joined)
        assertEquals(Rights.DEFAULT, group!!.grants)
        shot("waiting")
    }

    @Test
    fun join() {
        login()
        awaitSync { group != null }
        if (!group!!.joined) {
            assertTrue(engine.data.value.alarms.none { it.shared })
            val manager = ui.activity.getSystemService(NotificationManager::class.java)
            assertTrue(manager.activeNotifications.any { it.id == GroupNotices.GROUP })
            ready("Join group")
            shot("invitation")
            choose("Join group")
            shot("join")
            tap("Confirm join")
            awaitSync { group?.joined == true }
        }
        shot("joined")
    }

    @Test
    fun memberAdds() {
        openGroup()
        if (group!!.alarms.none { it.title == "Walk the dog" }) {
            ready("Add group alarm")
            tap("Add group alarm")
            fill("Shared label", "Walk the dog")
            choose("Daily")
            shot("alarm-editor")
            tap("Review")
            ready("Add for both?")
            shot("review")
            ui.onAllNodesWithText("Cancel").onLast().performClick()
            assertTrue(group!!.alarms.isEmpty())
            tap("Review")
            tap("Confirm")
            awaitSync { group?.alarms?.any { it.title == "Walk the dog" } == true }
        }
        waitFor {
            engine.data.value.alarms.any {
                it.shared && it.title.contains("Walk the dog") && it.state == State.ARMED
            }
        }
        reveal("Walk the dog")
        ui.onAllNodesWithText("Delete series").assertCountEquals(0)
        shot("member-alarm")
    }

    @Test
    fun bothScheduled() {
        openGroup()
        awaitSync {
            val g = group!!
            val alarm = g.alarms.find { it.title == "Walk the dog" }
            val next =
                g.events.firstOrNull { it.alarm == alarm?.id && it.at > System.currentTimeMillis() }
            next != null && g.allScheduled(next, System.currentTimeMillis())
        }
        reveal("Walk the dog")
        ui.onNodeWithText("Scheduled on both").assertExists()
        shot("both-scheduled")
    }

    @Test
    fun repeatOverview() {
        waitFor { engine.data.value.alarms.comingUp().let { it.size > it.nextPerSeries().size } }
        val future = engine.data.value.alarms.comingUp()
        val count = homeSchedule(future).summary.size
        val list = ui.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("Show all repeat dates"))
        if (count > 0) ui.onNodeWithContentDescription("$count upcoming").assertIsDisplayed()
        shot("dates-collapsed")
        choose("Show all repeat dates")
        ready("Show next date only")
        ui.onNodeWithContentDescription("${homeSchedule(future).later.size} upcoming")
            .assertIsDisplayed()
        shot("dates-expanded")
        list.performScrollToNode(hasText(day(future.last().fire), substring = true))
        shot("dates-later")
        list.performScrollToNode(hasText("Show next date only"))
        choose("Show next date only")
        ready("Show all repeat dates")
        if (count > 0) ui.onNodeWithContentDescription("$count upcoming").assertExists()
        assertEquals(future.map { it.id }, engine.data.value.alarms.comingUp().map { it.id })
    }

    @Test
    fun fromIPhone() {
        openGroup()
        awaitSync {
            val g = group!!
            g.owner == "rio" &&
                g.guest == person &&
                g.feeds.isNotEmpty() &&
                g.events.any { it.title == "Sunrise walk" }
        }
        val g = group!!
        val personal = g.events.single { it.title == "Sunrise walk" }
        val event = g.events.single { it.feed.isNotEmpty() }
        assertEquals("", event.title)
        assertEquals("Calendar reminder", event.caption())
        assertFalse(g.can(person, Rights.DELETE, g.alarms.first { it.title == "Walk the dog" }))
        for (slot in listOf(personal, event)) {
            waitFor {
                engine.data.value.alarms.count {
                    it.shared && it.event == slot.id && it.state == State.ARMED
                } == 1
            }
            awaitSync { group!!.allScheduled(slot, System.currentTimeMillis()) }
        }
        reveal("Sunrise walk")
        shot("from-iphone")
        reveal("Calendar reminder")
        shot("from-iphone-calendar")
    }

    @Test
    fun removedFromIPhone() {
        openGroup()
        awaitSync { group!!.events.none { it.title == "Sunrise walk" } }
        waitFor {
            engine.data.value.alarms.none {
                it.shared && it.title.contains("Sunrise walk") && it.active
            }
        }
        assertTrue(
            engine.data.value.alarms.any {
                it.shared && it.title.contains("Walk the dog") && it.active
            },
        )
        assertTrue(engine.data.value.alarms.any { !it.shared && it.active })
        shot("after-iphone-delete")
    }

    @Test
    fun groupEnded() {
        login()
        awaitSync { group == null }
        waitFor { engine.data.value.alarms.none { it.shared && it.active } }
        assertTrue(engine.data.value.alarms.any { !it.shared && it.active })
        shot("after-iphone-leave")
    }

    @Test
    fun share() {
        openGroup()
        waitFor { engine.data.value.reports.values.any { it.upcoming.isNotEmpty() } }
        if (group!!.feeds.isEmpty()) {
            reveal("Share a calendar")
            tap("Share a calendar")
            ready("2 matches")
            shot("calendar-preview")
            tap("Review")
            shot("calendar-consent")
            tap("Confirm")
            awaitSync { group?.feeds?.size == 1 }
        }
        val calendarTimes = group!!.events.filter { it.feed.isNotBlank() }
        assertEquals(2, calendarTimes.size)
        val times = calendarTimes.map { it.at }
        val rows = engine.data.value.alarms.filter { it.active && it.start in times }
        assertEquals(2, rows.size)
        assertTrue(rows.all { !it.shared })
        reveal("Disconnect calendar")
        shot("shared-calendar")
    }

    @Test
    fun receivedCalendar() {
        openGroup()
        awaitSync { group?.events?.count { it.feed.isNotEmpty() } == 2 }
        val reminders =
            engine.data.value.alarms.filter {
                it.shared && it.title.contains("Calendar reminder") && it.state == State.ARMED
            }
        assertEquals(2, reminders.size)
        assertTrue(reminders.none { it.title.contains("Focus") || it.title.contains("Studio") })
        reveal("Calendar reminder")
        shot("private-calendar")
    }

    @Test
    fun moveDaily() {
        openGroup()
        val g = group!!
        val r = g.alarms.single { it.title == "Walk the dog" }
        val at = r.at + 25 * 60000
        service.mutate(
            g.action(
                "edit",
                "alarm" to r.id,
                "at" to at,
                "days" to r.days,
                "zone" to r.zone,
                "others" to r.others,
                "title" to r.title,
            ),
        )
        awaitSync { group?.alarms?.singleOrNull { it.id == r.id }?.at == at }
        val event = group!!.events.first { it.alarm == r.id }
        assertTrue(
            engine.data.value.alarms.any {
                it.shared && it.event == event.id && it.fire == at && it.state == State.ARMED
            },
        )
        assertNotEquals(group!!.receipt(member, event)?.revision, event.revision)
        reveal("Walk the dog")
        shot("awaiting-update")
    }

    @Test
    fun rights() {
        openGroup()
        reveal("Member permissions")
        tap("Member permissions")
        choose("Add alarms")
        tap("Review")
        tap("Confirm")
        awaitSync { group?.grants == Rights.CONNECT }
        shot("rights-off")
    }

    @Test
    fun checkReadOnly() {
        openGroup()
        awaitSync { group!!.grants == Rights.CONNECT }
        ui.onAllNodesWithText("Add group alarm").assertCountEquals(0)
        ui.onAllNodesWithText("Delete series").assertCountEquals(0)
        shot("no-add")
    }

    @Test
    fun twoTimeZones() {
        openGroup()
        waitFor { group?.zones?.size == 2 }
        val pair = group!!
        val event =
            pair.events.first { it.alarm.isNotEmpty() && it.at > System.currentTimeMillis() }
        assertTrue(pair.zones.values.toSet().size == 2)
        val preview = ui.activity.bothTimes(pair, person, event.at)
        assertTrue(preview.contains("@alex") && preview.contains("@sam"))
        assertTrue(preview.contains("\n"))
        tap("Add group alarm")
        fill("Shared label", "Morning walk")
        tap("Review")
        ready("Add for both?")
        shot("zone-review")
        ui.onAllNodesWithText("Cancel").onLast().performClick()
        tap("Cancel")
        assertEquals(pair.alarms, group!!.alarms)
    }

    @Test
    fun muteAndRestore() {
        login()
        val original = service.state.value.view!!.muted
        fun toggle(label: String, confirm: Boolean) {
            ui.onNodeWithContentDescription("Account").performClick()
            choose(label)
            tap(if (confirm) "Confirm" else "Cancel")
        }
        assertFalse(original)
        toggle("Mute new invitations", false)
        tap("Close")
        assertFalse(service.state.value.view!!.muted)
        toggle("Mute new invitations", true)
        awaitSync { service.state.value.view!!.muted }
        shot("muted")
        toggle("Allow new invitations", true)
        awaitSync { !service.state.value.view!!.muted }
    }

    @Test
    fun leaveWhileOffline() {
        tab("Groups")
        waitFor { service.state.value.offline && group != null }
        choose("Open group")
        val id = checkNotNull(group).id
        val local =
            engine.data.value.alarms.filter { !it.shared && it.active }.map { it.id }.toSet()
        assertTrue(engine.data.value.alarms.any { it.shared && it.active })
        reveal("Leave group")
        tap("Leave group")
        shot("exit-review")
        tap("Cancel")
        assertNotNull(group)
        tap("Leave group")
        tap("Confirm")
        waitFor { service.state.value.leaving == 1 && group == null }
        waitFor {
            engine.data.value.alarms.none { it.shared && it.source.endsWith(id) && it.active }
        }
        assertEquals(
            local,
            engine.data.value.alarms.filter { !it.shared && it.active }.map { it.id }.toSet(),
        )
        shot("offline-left")
    }

    @Test
    fun stayGoneAfterRestart() {
        tab("Groups")
        waitFor { service.state.value.ready && service.state.value.leaving == 1 }
        assertNull(group)
        assertTrue(engine.data.value.alarms.none { it.shared && it.active })
        shot("offline-restart")
    }

    @Test
    fun removalSynced() {
        login()
        awaitSync { service.state.value.leaving == 0 && group == null }
        waitFor { engine.data.value.alarms.none { it.shared && it.active } }
        shot("after-exit")
    }

    @Test
    fun helperNumber() {
        openGroup()
        val id = checkNotNull(group).id
        val number = "+12025550123"
        if (service.state.value.contacts[id] == null) {
            reveal("Add a phone number")
            tap("Add a phone number")
            fill("Phone number", "+1 (202) 555-0123")
            shot("helper-number")
            tap("Save on this phone")
            awaitSync { service.state.value.contacts[id] == number }
        }
        assertEquals(number, service.state.value.contacts[id])
        reveal("Change phone for @sam")
    }

    @Test
    fun skipDate() {
        openGroup()
        val pair = checkNotNull(group)
        val r = pair.alarms.single { it.title == "Walk the dog" }
        val dates = pair.events.filter { it.alarm == r.id && it.at > System.currentTimeMillis() }
        val date = dates.first()
        reveal("Skip this date")
        tap("Skip this date")
        shot("skip-date")
        tap("Cancel")
        assertTrue(group!!.events.any { it.id == date.id })
        tap("Skip this date")
        tap("Confirm")
        awaitSync { group!!.events.none { it.id == date.id } }
        assertTrue(group!!.events.any { it.id == dates[1].id })
        assertTrue(engine.data.value.alarms.none { it.event == date.id && it.active })
    }

    @Test
    fun friendRequest() {
        openGroup()
        val g = group!!
        val at = System.currentTimeMillis() + (args.getString("seconds")?.toLong() ?: 100) * 1000L
        service.mutate(g.action("requestCheck", "title" to "Up for a walk", "at" to at))
        awaitSync { group!!.checks.any { it.at == at && it.state == "pending" } }
        assertTrue(engine.data.value.alarms.none { it.friend && it.start == at })
        reveal("Cancel check-in")
        shot("friend-request")
    }

    @Test
    fun friendAccept() {
        openGroup()
        awaitSync { group!!.checks.any { it.state == "pending" } }
        val id = group!!.checks.single { it.state == "pending" }.id
        reveal("Agree to help")
        shot("friend-ask")
        tap("Agree to help")
        tap("Confirm")
        awaitSync { group!!.checks.any { it.id == id && it.state == "accepted" } }
        assertTrue(engine.data.value.alarms.none { it.friend && it.event == id })
        assertTrue(group!!.checks.single { it.id == id }.code.isEmpty())
        shot("friend-accepted")
    }

    @Test
    fun friendReply() {
        openGroup()
        awaitSync { group!!.checks.any { it.asked && it.state == "accepted" } }
        reveal("Send code")
        val check = group!!.checks.single { it.asked && it.state == "accepted" }
        assertEquals(6, check.code.length)
        tap("Send code")
        tap("Confirm")
        awaitSync { group!!.checks.any { it.id == check.id && it.sent } }
    }

    @Test
    fun friendRingAndVerify() {
        openGroup()
        val s = service
        val bridge = engine
        val id = checkNotNull(group).id
        fun accepted() =
            s.state.value.view?.group(id)?.checks?.singleOrNull { it.state == "accepted" }
        ui.waitUntil(30000) { accepted() != null }
        val check = checkNotNull(accepted())
        assertTrue(check.code.isEmpty())
        ui.waitUntil(140000) { bridge.data.value.ringing.any { it.friend && it.event == check.id } }
        ready("Message my friend", 25000)
        choose("Message my friend")
        tap("Send request")
        ready("Your friend replied", 75000)
        val answer = checkNotNull(accepted()).code
        assertTrue(answer.length == 6 && answer.all(Char::isDigit))
        fill("Six-digit code", answer)
        choose("Verify and stop")
        ui.waitUntil(30000) {
            val result = s.state.value.view?.group(id)?.checks?.find { it.id == check.id }
            result?.state == "confirmed" &&
                result.code.isEmpty() &&
                bridge.data.value.ringing.none { it.event == check.id }
        }
        println("Friend confirmed and requester stopped")
    }

    @Test
    fun testMinute() {
        openGroup()
        ready("Test both phones in 1 minute")
        choose("Test both phones in 1 minute")
        tap("Confirm")
        awaitSync {
            group!!.events.any {
                it.title == "One-minute test" && it.at > System.currentTimeMillis()
            }
        }
        shot("test-armed")
        observeTest(false)
    }

    @Test
    fun observeMinute() {
        openGroup()
        observeTest(true)
    }

    private fun observeTest(snooze: Boolean) {
        val bridge = engine
        val s = service
        ui.waitUntil(110000) {
            bridge.data.value.alarms.any { it.title.contains("One-minute test") && it.active }
        }
        val row =
            bridge.data.value.alarms.first { it.title.contains("One-minute test") && it.active }
        // Room can publish the newly armed alarm before the membership view is updated.
        // Observe the same occurrence in both streams before reading its two receipts.
        val pair = checkNotNull(group).id
        ui.waitUntil(40000) {
            val current = s.state.value.view?.group(pair) ?: return@waitUntil false
            val slot = current.events.find { it.id == row.event } ?: return@waitUntil false
            current.allScheduled(slot, System.currentTimeMillis()) &&
                bridge.data.value.alarms.any { it.id == row.id && it.state == State.ARMED }
        }
        val g = checkNotNull(s.state.value.view?.group(pair))
        val event = g.events.single { it.id == row.event }
        waitFor(90000) { bridge.data.value.ringing.any { it.id == row.id } }
        val difference = System.currentTimeMillis() - row.fire
        assertTrue("Ring delay $difference ms", difference in -700..8000)
        ui.waitUntil(18000) {
            ui.onAllNodesWithText("Stop mine").fetchSemanticsNodes().isNotEmpty()
        }
        shot(if (snooze) "sam-ringing" else "alex-ringing")
        if (snooze) {
            ui.onNodeWithText("Snooze mine", substring = true).performScrollTo().performClick()
            waitFor {
                bridge.data.value.alarms.any {
                    it.id == row.id && it.state == State.ARMED && it.snoozes == 1
                }
            }
        } else {
            // Leave this phone ringing while the other participant snoozes.
            val end = System.currentTimeMillis() + 25000
            while (
                System.currentTimeMillis() < end &&
                    s.state.value.view?.group(g.id)?.receipt(member, event)?.state != "snoozed"
            ) {
                s.refresh()
                Thread.sleep(1400)
            }
            assertEquals("snoozed", s.state.value.view?.group(g.id)?.receipt(member, event)?.state)
            assertTrue(bridge.data.value.ringing.any { it.id == row.id })
            ui.onNode(hasSetTextAction() and hasText("Your answer"))
                .performTextReplacement(row.phrase)
            waitFor { bridge.data.value.alarms.any { it.id == row.id && it.state == State.DONE } }
        }
        val target = if (snooze) "snoozed" else "stopped"
        waitFor(20000) { s.state.value.view?.group(g.id)?.receipt(person, event)?.state == target }
        println("Ring observed for $person after $difference ms, final state $target")
    }
}
