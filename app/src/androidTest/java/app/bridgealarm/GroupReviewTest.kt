package app.bridgealarm

import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

/** Drive the real panels with fictitious service responses. Never contact a live account. */
class GroupReviewTest : PhoneFlow() {
    private fun screen(body: @Composable () -> Unit) {
        val a = ui.activity
        ui.runOnUiThread {
            a.setContent {
                BridgeTheme {
                    Surface(Modifier.fillMaxSize(), color = colors.background) {
                        Column(
                            Modifier.safeDrawingPadding()
                                .verticalScroll(rememberScrollState())
                                .padding(18.dp),
                        ) {
                            body()
                        }
                    }
                }
            }
        }
    }

    @Test
    fun accountCreationNeedsAgreementAndGoogleIsOptional() {
        val a = ui.activity
        var google by mutableStateOf(false)
        screen { AccountForm(a, GroupState(ready = true), ServiceHealth(google)) }
        ready("Create Alarmoment account")
        ui.onNodeWithText("Continue with Google").assertDoesNotExist()
        fill("Username", "studio_demo")
        val submit = ui.onNodeWithText("Create Alarmoment account")
        submit.assertIsNotEnabled()
        ui.runOnIdle { google = true }
        ui.onNodeWithText("Continue with Google").assertIsNotEnabled()
        choose("I accept the group terms")
        submit.assertIsNotEnabled()
        ui.onNodeWithText("Continue with Google").performScrollTo().assertIsEnabled().performClick()
        ready("Continue with Google?")
        tap("Cancel")
        fill("Password", "Synthetic example only")
        submit.assertIsEnabled()
        ui.onNodeWithText("Continue with Google").performScrollTo().assertIsEnabled()
        ui.onNode(hasSetTextAction() and hasText("Password")).performImeAction()
        ui.waitForIdle()
        shot("consent")
        choose("Group terms")
        ready("Close")
        ui.onNodeWithText("Close").performClick()
        waitFor { ui.onAllNodesWithText("Close").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("Sign in").performScrollTo().performClick()
        ready("Sign in to Alarmoment")
        ui.onNodeWithText("I accept the group terms").assertDoesNotExist()
        fill("Username", "")
        ui.onNodeWithText("Continue with Google").assertIsEnabled()
        ui.onNodeWithText("Sign in to Alarmoment").assertIsNotEnabled()
        fill("Username", "studio_demo")
        ui.onNodeWithText("Sign in to Alarmoment").assertIsEnabled()
        ui.onNodeWithText("Continue with Google").assertIsEnabled()
    }

    @Test
    fun sharingRestrictionLeavesAccountControlsAvailable() {
        val a = ui.activity
        val view = SharedView("u", "alex", emptyList(), 1L, restricted = true)
        var account by mutableStateOf(false)
        screen {
            RestrictedAccount { account = true }
            if (account)
                AccountSheet(a, GroupState(ready = true, view = view), view) { account = false }
        }
        ready("Sharing restricted")
        choose("Manage account")
        ready("Delete account")
        ui.onNodeWithText("Mute new invitations").assertDoesNotExist()
        choose("Delete account")
        ready("Delete account?")
        tap("Cancel")
        choose("Sign out")
        ready("Sign out?")
        tap("Cancel")
        tap("Close")
    }

    @Test
    fun restoredIdentityMustReauthenticateForAccountChanges() {
        val a = ui.activity
        val view = SharedView("u", "alex", emptyList(), 1L, google = true, restored = true)
        screen {
            AccountSheet(a, GroupState(ready = true, view = view), view) {}
        }
        ready("Sign out")
        ui.onNodeWithText("Android restored", substring = true).assertExists()
        ui.onNodeWithText("Continue with Google").assertDoesNotExist()
        ui.onNodeWithText("Delete account").assertDoesNotExist()
        choose("Sign out")
        ready("Sign out?")
        tap("Cancel")
    }

    @Test
    fun uncertainSubmissionAndRevisionConflictKeepTheReviewedEdit() {
        val a = ui.activity
        val alarm =
            SharedAlarm(
                "a",
                "alex",
                "Studio visit",
                System.currentTimeMillis() + 86400000L,
                "UTC",
                0,
                0,
            )
        val group = AlarmGroup("g", "Studio", "alex", "sam", 1, 3, true, alarms = listOf(alarm))
        val form = GroupForm("alarm", group, alarm)
        val edit =
            ReviewChange(
                "Review schedule",
                "Morning session",
                group.action("edit", "alarm" to alarm.id),
            )
        var view by
            mutableStateOf(SharedView("u", "alex", listOf(group), System.currentTimeMillis()))
        val draft =
            GroupDraft().apply {
                resetFor(view.uid)
                this.form = form
                review = edit
            }
        var state by mutableStateOf(GroupState(ready = true))
        var uncertain by mutableStateOf<PendingReview?>(null)
        val submissions = mutableListOf<String>()
        screen {
            GroupConfirmation(
                a,
                view,
                state,
                draft,
                uncertain,
                { state = state.copy(issue = "") },
            ) {
                submissions.add(it.operation)
                state = state.copy(saving = true)
            }
        }
        ready("Review schedule")
        tap("Confirm")
        ready("Saving…")
        ui.onNodeWithText("Cancel").assertIsNotEnabled()
        ui.onNodeWithText("Saving…").assertIsNotEnabled()
        ui.runOnIdle {
            draft.completed(edit, false)
            state = state.copy(issue = "offline", saving = false)
            uncertain = PendingReview(edit, view.now)
        }
        ready("Check result")
        ui.onNodeWithText("Morning session").assertExists()
        ui.onNodeWithText("Confirm").assertDoesNotExist()
        shot("check-result")
        tap("Check result")
        assertEquals(listOf(edit.operation, edit.operation), submissions)
        ui.runOnIdle {
            uncertain = null
            state = state.copy(saving = false, issue = "not_saved")
            view =
                view.copy(
                    groups =
                        listOf(
                            group.copy(
                                rev = 2,
                                alarms = listOf(alarm.copy(title = "Updated visit")),
                            ),
                        ),
                )
        }
        ready("The group changed")
        ui.onNodeWithText("Updated visit", substring = true).assertExists()
        shot("stale-review")
        tap("Back to draft")
        ui.runOnIdle {
            assertEquals(2L, draft.form?.group?.rev)
            assertEquals(alarm.id, draft.form?.alarm?.id)
            assertEquals(2, submissions.size)
        }
    }
}
