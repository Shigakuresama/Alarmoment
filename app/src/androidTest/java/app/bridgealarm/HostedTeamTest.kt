package app.bridgealarm

import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Opt-in, isolated HTTPS test only. Use three disposable emulators and a disposable Neon branch.
 * Create the three synthetic accounts with GroupFlowsTest.account first. No real contacts.
 */
class HostedTeamTest : ToolFlow() {
    private val arguments = InstrumentationRegistry.getArguments()
    private val service
        get() = ui.activity.groups()

    private val name
        get() = arguments.getString("person")

    private val team
        get() = service.state.value.view?.groups?.singleOrNull { it.name == "Trail friends" }

    private val organizer = "qa_alex"
    private val guests = listOf("qa_river", "qa_robin")
    private val title = "Meet at the trail"

    @Before
    fun requireDisposableService() {
        val origin = arguments.getString("testOrigin")
        check(arguments.getString("hostedTeam") == "yes" && origin != null && pinned(origin))
        check(name in guests + organizer)
        check(File(ui.activity.noBackupFilesDir, "synthetic-passphrase").isFile)
        if (service.access.allowed) waitFor(16000) { service.state.value.ready }
        else assertEquals(SharingMode.ASK, service.access.mode.value)
        val account = service.state.value.view
        if (account != null) check(account.me == name)
    }

    private fun synced(wait: () -> Boolean) {
        waitFor(40000) {
            val state = service.state.value
            check(state.issue.isBlank()) { "Service returned " + state.issue }
            !state.offline && !state.saving && state.view?.me == name && wait()
        }
        ui.waitForIdle()
    }

    private fun openGroups() {
        tab("Groups")
        synced { true }
        skipGuide()
    }

    private fun openDetails() {
        openGroups()
        synced { team != null }
        ready("Open group")
        choose("Open group")
        ready("Trail friends")
    }

    @Test
    fun inviteAndSchedule() {
        check(name == organizer)
        openGroups()
        if (team == null) {
            choose("New group")
            fill("Group name", "Trail friends")
            fill("Friend’s username", guests[0])
            choose("Add another person")
            fill("Username 2", guests[1])
            tap("Review")
            ready("Send invitations")
            tap("Send invitations")
            synced { team?.members?.size == 2 }
        }
        ready("Open group")
        choose("Open group")
        ready("Add group alarm")
        if (team!!.alarms.isEmpty()) {
            tap("Add group alarm")
            fill("Shared label", title)
            tap("Review")
            ready("Add for the group?")
            tap("Confirm")
            synced { team?.alarms?.singleOrNull()?.title == title }
        }
        assertTrue(team!!.team)
        assertFalse(team!!.joined)
        assertTrue(engine.data.value.alarms.none { it.shared && it.active })
        shot("hosted-pending")
    }

    @Test
    fun acceptAndArm() {
        check(name in guests)
        openGroups()
        synced { team?.alarms?.singleOrNull()?.title == title }
        if (!team!!.joined) {
            assertTrue(engine.data.value.alarms.none { it.shared })
            reveal(hasText("Join group"))
            shot("hosted-consent")
            tap("Join group")
            ready("Confirm join")
            tap("Confirm join")
            synced { team?.joined == true }
        }
        assertTrue(team!!.members.isEmpty())
        assertTrue(team!!.zones.keys.all { it == organizer || it == name })
        waitFor(22000) { engine.data.value.alarms.any { it.shared && it.state == State.ARMED } }
        assertEquals(
            team!!.events.single().at,
            engine.data.value.alarms.single { it.shared && it.active }.fire,
        )
        shot("hosted-guest")
    }

    @Test
    fun verifyEveryPhone() {
        openDetails()
        val expected = checkNotNull(arguments.getString("phones")).toInt()
        synced {
            val g = checkNotNull(team)
            g.activePhones.size == expected &&
                g.allScheduled(g.events.single(), System.currentTimeMillis())
        }
        val row = engine.data.value.alarms.single { it.shared && it.active }
        assertEquals(State.ARMED, row.state)
        assertEquals(team!!.events.single().at, row.fire)
        assertEquals(1, team!!.alarms.size)
        val copy = File(ui.activity.noBackupFilesDir, "qa-shared-id")
        if (copy.exists()) assertEquals(copy.readText(), row.id) else copy.writeText(row.id)
        val label =
            if (name == organizer) "Scheduled on $expected phones"
            else "You and the organizer are scheduled"
        reveal(hasText(label))
        shot("hosted-ready")
        if (name == organizer) {
            reveal(hasText("End group"))
            shot("hosted-members")
        }
    }

    @Test
    fun leaveOnlyThisPhone() {
        check(name == guests[1])
        openDetails()
        reveal(hasText("Leave group"))
        tap("Leave group")
        ready("Confirm")
        tap("Confirm")
        synced { team == null && service.state.value.leaving == 0 }
        assertTrue(engine.data.value.alarms.none { it.shared && it.active })
    }

    @Test
    fun expandExistingSchedule() {
        check(name == organizer)
        openDetails()
        check(team!!.members.single().name == guests[0])
        val existing = engine.data.value.alarms.single { it.shared && it.active }
        choose("Invite more people")
        fill("Friend’s username", guests[1])
        tap("Review")
        ready("Send invitation")
        tap("Send invitation")
        synced {
            team!!.members.size == 2 && team!!.members.single { it.name == guests[1] }.joined.not()
        }
        val current = engine.data.value.alarms.single { it.shared && it.active }
        assertEquals(existing.id, current.id)
        assertEquals(existing.fire, current.fire)
    }

    /**
     * Start all three on the same disposable deployment. Only the organizer creates a real test.
     */
    @Test
    fun ringIndependently() {
        openDetails()
        val account = service
        val local = engine
        val audio = ui.activity.getSystemService(android.media.AudioManager::class.java)
        fun players() =
            audio.activePlaybackConfigurations.count {
                it.audioAttributes.usage == android.media.AudioAttributes.USAGE_ALARM
            }
        val groupId = checkNotNull(team).id
        fun current() = checkNotNull(account.state.value.view?.group(groupId))
        if (name == organizer) {
            check(current().members.size == 2 && current().members.all { it.joined })
            check(
                current().events.none {
                    it.title == "One-minute test" && it.at > System.currentTimeMillis()
                },
            )
            choose("Test group in 1 minute")
            ready("Test the group?")
            tap("Confirm")
        }
        fun test() =
            local.data.value.alarms.singleOrNull {
                it.shared && it.active && "One-minute test" in it.title
            }
        waitFor(48000) { test()?.state == State.ARMED }
        val row = checkNotNull(test())
        waitFor(35000) {
            val g = current()
            g.events
                .singleOrNull { it.id == row.event }
                ?.let { g.allScheduled(it, System.currentTimeMillis()) } == true
        }
        val event = current().events.single { it.id == row.event }
        assertEquals(0, players())
        println("Scheduled at ${row.fire}")
        waitFor(92000) { local.data.value.ringing.any { it.id == row.id } }
        val delay = System.currentTimeMillis() - row.fire
        assertTrue("Delay $delay ms", delay in -700L..8000L)
        waitFor(9000) { players() == 1 }
        ready("Stop mine", 14000)
        shot("hosted-ring")
        val snooze = name == guests.first()
        if (snooze) {
            ui.onNodeWithText("Snooze mine", substring = true).performScrollTo().performClick()
            waitFor { test()?.snoozes == 1 && test()?.state == State.ARMED }
        } else {
            if (name == organizer) {
                val until = System.currentTimeMillis() + 25000
                while (
                    System.currentTimeMillis() < until &&
                        (current().receipt(guests.first(), event)?.state != "snoozed" ||
                            current().receipt(guests.last(), event)?.state != "stopped")
                ) {
                    account.refresh()
                    Thread.sleep(1300)
                }
                assertEquals("snoozed", current().receipt(guests.first(), event)?.state)
                assertEquals("stopped", current().receipt(guests.last(), event)?.state)
                assertEquals(1, players())
                assertTrue(local.data.value.ringing.any { it.id == row.id })
            }
            ui.onNode(hasSetTextAction() and hasText("Your answer"))
                .performTextReplacement(row.phrase)
            waitFor { local.data.value.alarms.any { it.id == row.id && it.state == State.DONE } }
        }
        waitFor(12000) { players() == 0 }
        val state = if (snooze) "snoozed" else "stopped"
        waitFor(24000) { current().receipt(checkNotNull(name), event)?.state == state }
        println("One active alarm stream, delay $delay ms, final state $state")
    }

    @Test
    fun closeDisposableOrganizer() {
        check(arguments.getString("closeOwnFixture") == "yes" && name == organizer)
        openGroups()
        check(service.state.value.view?.me == organizer && team?.owner == organizer)
        val own = engine.data.value.alarms.filter { !it.shared }.map { it.id }
        assertTrue(own.isNotEmpty())
        ui.onNodeWithContentDescription("Account").performClick()
        ready("Delete account")
        choose("Delete account")
        ready("Delete account?")
        tap("Confirm")
        waitFor(22000) { !service.state.value.saving && service.state.value.view == null }
        assertTrue(engine.data.value.alarms.none { it.shared && it.active })
        assertEquals(own, engine.data.value.alarms.filter { !it.shared }.map { it.id })
    }

    @Test
    fun organizerEndedGroup() {
        check(name in guests)
        openGroups()
        synced { team == null }
        waitFor(16000) { engine.data.value.alarms.none { it.shared && it.active } }
    }

    private fun backupPassphrase(): String =
        File(ui.activity.noBackupFilesDir, "synthetic-backup-key")
            .also { check(it.isFile) }
            .readText()
            .trim()

    @Test
    fun storePersonalExample() {
        check(name == organizer && service.state.value.view?.me == organizer)
        val id = "qa-garden-alarm"
        if (engine.data.value.alarms.none { it.id == id }) {
            engine.manual(
                id,
                "Water the garden",
                "06:30",
                31,
                Task.MEMORY,
                null,
                "",
                ManualPhrase.FIXED,
                "A fresh start",
            )
            waitFor { engine.data.value.alarms.any { it.id == id && it.state == State.ARMED } }
        }
        openTool("Cloud backup")
        skipGuide()
        choose("Check backup status")
        ready("Back up to account", 20000)
        choose("Back up to account")
        fill("Backup passphrase", backupPassphrase())
        fill("Repeat passphrase", backupPassphrase())
        tap("Encrypt & save")
        ready("Account backup saved.", 60000)
        choose("Restore from account")
        ready("Unlock backup", 20000)
        tap("Cancel")
        ui.onNodeWithText("Restore from account").performScrollTo()
        shot("hosted-saved")
    }

    @Test
    fun restoreOnCleanInstallation() {
        check(name == organizer)
        openTool("Cloud backup")
        skipGuide()
        if (service.access.mode.value == SharingMode.ASK) {
            fill("Month", "3")
            fill("Day", "12")
            fill("Year", "1991")
            choose("Continue")
            choose("Enable account tools")
        }
        if (service.state.value.view == null) {
            ready("Sign in or create an account")
            choose("Sign in or create an account")
            ready("Create Alarmoment account", 25000)
            choose("Sign in")
            ready("Sign in to Alarmoment")
            ui.onNodeWithText("Continue with Google").assertIsEnabled()
            fill("Username", organizer)
            fill(
                "Password",
                File(ui.activity.noBackupFilesDir, "synthetic-passphrase").readText().trim(),
            )
            choose("Sign in to Alarmoment")
            ready("Confirm")
            tap("Confirm")
            synced { true }
        }
        ready("Check backup status")
        choose("Check backup status")
        ready("Restore from account", 22000)
        choose("Restore from account")
        ready("Unlock backup", 22000)
        fill("Backup passphrase", backupPassphrase())
        tap("Review restore")
        ready("Restore paused", 60000)
        assertTrue(engine.data.value.alarms.none { it.manual && !it.shared })
        shot("hosted-restore-review")
        tap("Restore paused")
        waitFor {
            engine.data.value.alarms.any {
                it.title == "Water the garden" && it.state == State.PAUSED
            }
        }
        val restored = engine.data.value.alarms.single { it.title == "Water the garden" }
        assertEquals("06:30", restored.clock)
        assertEquals(31, restored.days)
        assertEquals(Task.MEMORY, restored.task)
        assertEquals("A fresh start", restored.phrase)
        assertEquals(0L, restored.armed)
        assertFalse(restored.active)
        assertEquals(1, engine.data.value.alarms.count { it.shared && it.active })
        shot("hosted-restored")
    }
}
