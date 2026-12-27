package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class GroupNoticesTest {
    private val now = 1_820_000_000_000L

    private fun group(joined: Boolean = true, vararg checks: SharedCheck) =
        AlarmGroup("walks", "Walks", "alex", "sam", 1, 0, joined, checks = checks.toList())

    private fun check(by: String, state: String) =
        SharedCheck("check", by, "Early start", now + 3_600_000, state, 1)

    /** What sam's phone shows after notices of these [kinds], oldest first and numbered from 1. */
    private fun shown(
        group: AlarmGroup?,
        vararg kinds: String,
        before: Long = 0,
        covered: Long = 0,
    ): String? {
        val news = kinds.mapIndexed { index, kind -> Incoming(index + 1L, kind, "walks", now) }
        val view = SharedView("id", "sam", listOfNotNull(group), now, news)
        return GroupNotices.choose(view, news, before, covered)?.kind
    }

    @Test
    fun anOpenQuestionComesFirst() {
        assertEquals("invitation", shown(group(joined = false), "invitation", "add"))
        val asked = group(true, check("alex", "pending"))
        assertEquals("check_invite", shown(asked, "check_invite", "add"))
        assertEquals("edit", shown(group(), "add", "edit"))
        assertNull(shown(group()))
    }

    @Test
    fun aQuestionWithAnAnswerIsOver() {
        assertNull(shown(group(), "invitation"))
        assertEquals("add", shown(group(), "add", "invitation"))
        assertNull("The group is gone", shown(null, "invitation"))
        for (state in listOf("accepted", "declined", "cancelled", "expired")) {
            assertNull(state, shown(group(true, check("alex", state)), "check_invite"))
        }
        assertNull("Alex has to answer", shown(group(true, check("sam", "pending")), "check_invite"))
    }

    @Test
    fun whatHappenedBeforeTheSignInIsNoNews() {
        assertNull(shown(group(), "join", "add", before = 2))
        assertEquals("edit", shown(group(), "add", "edit", before = 1))
        val open = group(joined = false)
        assertEquals("Still open", "invitation", shown(open, "invitation", "add", before = 2))
    }

    @Test
    fun aLossThatThePhoneAnnouncedIsNotRepeated() {
        assertNull(shown(group(), "remove", covered = 1))
        assertEquals("add", shown(group(), "add", "remove", covered = 2))
        assertEquals("A later one", "remove", shown(group(), "remove", "remove", covered = 1))
    }
}
