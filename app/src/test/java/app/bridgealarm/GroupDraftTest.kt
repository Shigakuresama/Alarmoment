package app.bridgealarm

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GroupDraftTest {
    private val alarm = SharedAlarm("alarm", "alex", "Practice", 1_500_000L, "UTC", 0, 0)
    private val group =
        AlarmGroup("studio", "Work", "alex", "sam", 1, 3, true, alarms = listOf(alarm))
    private val form = GroupForm("alarm", group, alarm)
    private val edit = ReviewChange("Review", "Practice", group.action("edit", "alarm" to alarm.id))

    private fun view(g: AlarmGroup) = SharedView("member", "alex", listOf(g), 1L)

    @Test
    fun aFailedOrOutOfOrderCallbackDoesNotEraseTheEditor() {
        val draft = GroupDraft()
        draft.resetFor("member")
        draft.form = form
        draft.review = edit
        draft.completed(edit, false)
        assertSame(edit, draft.review)
        assertSame(form, draft.form)
        draft.completed(edit.copy(body = group.action("edit")), true)
        assertSame(edit, draft.review)
        draft.completed(edit, true)
        assertNull(draft.review)
        assertNull(draft.form)
    }

    @Test
    fun aLostReplyCannotBeCalledUnsavedAfterTheOperationsRetentionWindow() {
        val now = 1700000000000L
        val pending = PendingReview(edit, now)
        assertFalse(pending.evidenceExpired(now + 6 * 86400000L))
        assertTrue(pending.evidenceExpired(now + 7 * 86400000L))
        assertTrue(pending.evidenceExpired(now - 120001L))
    }

    @Test
    fun anotherAccountNeverInheritsTheDraft() {
        val draft = GroupDraft()
        draft.resetFor("member")
        draft.form = form
        draft.review = edit
        draft.resetFor("new member")
        assertNull(draft.review)
        assertNull(draft.form)
    }

    @Test
    fun reloadChecksOriginalOperationInsteadOfReplayingIt() {
        val pending = PendingReview(edit, 500)
        val restored = PendingReview.parse(JSONObject(pending.encode().toString()))
        val query = restored.checkRequest()
        assertEquals("operationStatus", query.getString("action"))
        assertEquals(edit.operation, query.getJSONObject("candidate").getString("op"))
        assertEquals(edit.prompt, restored.change.prompt)
        assertFalse(restored.change.isStale(view(group)))
        assertTrue(restored.change.isStale(view(group.copy(rev = 2))))
        assertThrows(IllegalArgumentException::class.java) {
            PendingReview(edit.copy(body = group.action("verifyCode", "code" to "123456")), 100)
        }
    }

    @Test
    fun changedRevisionMustBeReviewedAndDeletedItemCannotBecomeAnAddition() {
        val newest = group.copy(rev = 2, alarms = listOf(alarm.copy(title = "New time")))
        val revised = form.withLatest(view(newest))!!
        assertEquals("New time", revised.alarm?.title)
        assertEquals(2L, revised.group?.rev)
        assertNull(form.withLatest(view(newest.copy(alarms = emptyList()))))
        assertNull(form.withLatest(view(newest.copy(id = "other"))))
        assertEquals("Practice", form.alarm?.title)
    }
}
