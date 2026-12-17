package app.bridgealarm

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

/** Real Compose controls with fictitious accounts. No invitations are transmitted. */
class TeamGroupTest : PhoneFlow() {
    private val now = System.currentTimeMillis()
    private val time =
        SharedTime("event", 3, now + 40 * 60000, title = "Meet at the trail", alarm = "walk")
    private val participants = listOf("alex", "river", "robin")
    private val group =
        AlarmGroup(
            "trip",
            "Trail friends",
            "alex",
            "robin",
            3,
            0,
            true,
            alarms =
                listOf(
                    SharedAlarm("walk", "alex", time.title, time.at, "America/Los_Angeles", 0, 0),
                ),
            events = listOf(time),
            receipts = participants.map { PhoneReceipt(it, time.id, 3, time.at, "armed", now) },
            team = true,
            members =
                listOf(
                    GroupMember("river", true),
                    GroupMember("robin", true),
                    GroupMember("sky", false, now + 86400000),
                ),
        )
    private val owner = SharedView("id", "alex", listOf(group), now)

    private fun render(content: @Composable () -> Unit) {
        val activity = ui.activity
        ui.runOnUiThread {
            activity.setContent {
                BridgeTheme {
                    Surface(Modifier.fillMaxSize(), color = colors.background) { content() }
                }
            }
        }
    }

    @Test
    fun addTwoNamesCheckDuplicatesAndReviewInvitations() {
        var review by mutableStateOf<ReviewChange?>(null)
        render {
            InviteEditor(owner.copy(groups = emptyList()), null, {}) { review = it }
            review?.let {
                ConfirmChange(it, false, { review = null }) {
                    fail("No invitations during UI testing")
                }
            }
        }
        ready("New alarm group")
        fill("Group name", "Trail friends")
        fill("Friend’s username", "@robin")
        choose("Add another person")
        fill("Username 2", "ROBIN")
        ready("Already on the list.")
        ui.onNodeWithText("Review").assertIsNotEnabled()
        fill("Username 2", "river")
        ui.onNodeWithText("Review").assertIsEnabled()
        ui.onNodeWithText("Delete group alarms").assertDoesNotExist()
        shot("group-create")
        tap("Review")
        ready("Send invitations")
        shot("group-invite-review")
        ui.runOnIdle {
            val payload = checkNotNull(review).body
            assertEquals("inviteMany", payload.getString("action"))
            assertEquals("river", payload.getJSONArray("guests").getString(1))
            assertEquals("robin", payload.getJSONArray("guests").getString(0))
            review = null
        }
        ui.onNodeWithContentDescription("Remove username 2").performScrollTo().performClick()
        ready("Delete group alarms")
        tap("Review")
        ready("Send invitation")
        ui.runOnIdle { assertEquals("invite", checkNotNull(review).body.getString("action")) }
    }

    @Test
    fun scheduledGroupExplainsLocalScreenAccessWithoutChangingReceipts() {
        val activity = ui.activity
        val readyPhone =
            activity
                .readDeviceStatus()
                .copy(
                    exact = true,
                    full = true,
                    notifications = true,
                    disabledChannel = false,
                )
        var phone by mutableStateOf(readyPhone.copy(full = false))
        render {
            LazyColumn(
                Modifier.safeDrawingPadding().padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 18.dp),
            ) {
                item { Heading(group.name, "Alarmoment") }
                localGroupAccess(activity, phone)
                item { DeliverySummary(activity, group, time) }
            }
        }
        ready("Allow full-screen alarms")
        ready("Scheduled on 3 phones")
        ui.onNodeWithText("On this phone").assertIsDisplayed()
        shot("group-screen-access")
        ui.runOnIdle { phone = readyPhone.copy(disabledChannel = true, full = false) }
        ready("Review alarm alerts")
        ui.onNodeWithText("Default or Alerting", substring = true).assertExists()
        ui.onNodeWithText("Allow full-screen alarms").assertDoesNotExist()
        ui.runOnIdle { phone = readyPhone.copy(notifications = false, disabledChannel = true) }
        ready("Allow notifications")
        ui.runOnIdle { phone = readyPhone.copy(exact = false, full = false) }
        ready("Allow exact alarms")
        ui.runOnIdle { phone = readyPhone.copy(backup = false) }
        ui.waitForIdle()
        ui.onNodeWithText("On this phone").assertDoesNotExist()
        ui.onNodeWithText("Scheduled on 3 phones").assertIsDisplayed()
        assertTrue(group.allScheduled(time, activity.wallTime))
    }

    @Test
    fun oneGroupHasOneAlarmAndSeparateParticipantControls() {
        val activity = ui.activity
        var editor by mutableStateOf<GroupForm?>(null)
        var review by mutableStateOf<ReviewChange?>(null)
        render {
            LazyColumn(
                Modifier.safeDrawingPadding().padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 18.dp),
            ) {
                item { Heading(group.name, "Alarmoment") }
                groupDetails(
                    activity,
                    owner,
                    group,
                    ViewData(),
                    GroupState(ready = true, view = owner),
                    { editor = it },
                    { review = it },
                )
            }
            editor?.let { InviteEditor(owner, it.group, { editor = null }) { review = it } }
        }
        ready("Invite more people")
        val list = ui.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("Scheduled on 3 phones"))
        ui.onNodeWithText("3 joined · 1 pending").assertExists()
        ui.onNodeWithText("Meet at the trail").assertExists()
        shot("group-delivery")
        choose("Invite more people")
        ready("Friend’s username")
        fill("Friend’s username", "river")
        ready("Already on the list.")
        fill("Friend’s username", "sunny")
        tap("Review")
        ui.runOnIdle {
            assertEquals("addMembers", checkNotNull(review).body.getString("action"))
            editor = null
            review = null
        }
        list.performScrollToNode(hasContentDescription("Manage @sky"))
        shot("group-members")
        ui.onNodeWithContentDescription("Manage @sky").performClick()
        ready("Withdraw invitation")
        tap("Withdraw invitation")
        ui.runOnIdle {
            assertEquals("removeMember", checkNotNull(review).body.getString("action"))
            assertEquals("sky", checkNotNull(review).body.getString("member"))
        }
        ui.onNodeWithContentDescription("Manage @river").performClick()
        ready("Remove member")
        tap("Remove member")
        ui.runOnIdle { assertEquals("river", checkNotNull(review).body.getString("member")) }
    }
}
