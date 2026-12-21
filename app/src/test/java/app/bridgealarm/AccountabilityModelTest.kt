package app.bridgealarm

import java.util.Locale
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountabilityModelTest {
    private val examples =
        JSONObject(
            checkNotNull(javaClass.getResourceAsStream("/friend-check.json")).bufferedReader().use {
                it.readText()
            },
        )

    private fun accepted(edit: (JSONObject, JSONObject) -> Unit = { _, _ -> }): SharedView {
        val root = JSONObject(examples.getJSONObject("accepted").toString())
        val check = root.getJSONArray("groups").getJSONObject(0).getJSONArray("checks").getJSONObject(0)
        edit(root, check)
        return SharedView.parse(root)
    }

    private fun <T> inLanguage(tag: String, block: () -> T): T {
        val saved = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag(tag))
        try {
            return block()
        } finally {
            Locale.setDefault(saved)
        }
    }

    @Test
    fun anOlderServiceParsesWithSafeDefaults() {
        val view = accepted()
        val c = view.groups.single().checks.single()
        assertFalse(c.strict)
        assertEquals(0L, c.checkinIntervalMs)
        assertEquals(0L, c.responseWindowMs)
        assertEquals(0L, c.lockEditsBeforeMs)
        assertEquals(0L, c.nextCheckinAt)
        assertEquals(0L, c.checkinDeadlineAt)
        assertFalse(c.checkinDue)
        assertEquals("", c.cheatReason)
        assertEquals(0L, view.cheatedUntil)
        assertFalse(c.cancelLocked(view.now))
    }

    @Test
    fun strictFieldsAndTheCheatBannerDateAreRead() {
        val view = accepted { root, check ->
            root.put("cheatedUntil", 1_797_955_200_000L)
            check
                .put("strict", true)
                .put("checkinIntervalMs", 3_600_000L)
                .put("responseWindowMs", 600_000L)
                .put("lockEditsBeforeMs", 1_800_000L)
                .put("nextCheckinAt", 1_797_354_000_000L)
                .put("checkinDeadlineAt", 1_797_354_600_000L)
                .put("checkinDue", true)
                .put("cheatReason", "reboot")
        }
        val c = view.groups.single().checks.single()
        assertTrue(c.strict)
        assertEquals(3_600_000L, c.checkinIntervalMs)
        assertEquals(600_000L, c.responseWindowMs)
        assertEquals(1_800_000L, c.lockEditsBeforeMs)
        assertEquals(1_797_354_000_000L, c.nextCheckinAt)
        assertEquals(1_797_354_600_000L, c.checkinDeadlineAt)
        assertTrue(c.checkinDue)
        assertEquals("reboot", c.cheatReason)
        assertEquals(1_797_955_200_000L, view.cheatedUntil)
        // Inside the lock window the requester can no longer cancel once accepted.
        assertFalse(c.cancelLocked(c.at - 1_800_001L))
        assertTrue(c.cancelLocked(c.at - 1_800_000L))
        assertFalse(c.copy(state = "pending").cancelLocked(c.at - 1_800_000L))
    }

    @Test
    fun strictDraftsFollowTheServiceLimits() {
        assertNull(StrictCheckDraft().problem())
        val ok = StrictCheckDraft(strict = true, intervalMinutes = 60, windowMinutes = 10)
        assertNull(ok.problem())
        assertNull(ok.copy(intervalMinutes = 2, windowMinutes = 1).problem())
        assertNull(ok.copy(intervalMinutes = 24 * 60, windowMinutes = 60).problem())
        assertNotNull(ok.copy(intervalMinutes = 0).problem())
        assertNotNull(ok.copy(intervalMinutes = 24 * 60 + 1).problem())
        assertNotNull(ok.copy(windowMinutes = 0).problem())
        assertNotNull(ok.copy(windowMinutes = 61, intervalMinutes = 120).problem())
        // The window must be strictly shorter than the interval.
        assertNotNull(ok.copy(intervalMinutes = 10, windowMinutes = 10).problem())
        assertNotNull(ok.copy(lockMinutes = 7 * 24 * 60 + 1).problem())
        assertNotNull(ok.copy(lockInvalid = true).problem())
        assertNull(ok.copy(lockMinutes = 7 * 24 * 60).problem())
    }

    @Test
    fun aStrictRequestCarriesTheExactWireFields() {
        val relaxed = StrictCheckDraft().applyTo(JSONObject().put("action", "requestCheck"))
        assertFalse(relaxed.has("strict"))
        val body =
            StrictCheckDraft(true, intervalMinutes = 90, windowMinutes = 15, lockMinutes = 30)
                .applyTo(JSONObject().put("action", "requestCheck"))
        assertTrue(body.getBoolean("strict"))
        assertEquals(5_400_000L, body.getLong("checkinIntervalMs"))
        assertEquals(900_000L, body.getLong("responseWindowMs"))
        assertEquals(1_800_000L, body.getLong("lockEditsBeforeMs"))
    }

    @Test
    fun customDurationsAcceptMinutesOrHours() {
        assertEquals(45L, typedMinutes("45", hours = false))
        assertEquals(180L, typedMinutes(" 3 ", hours = true))
        assertNull(typedMinutes("0", hours = false))
        assertNull(typedMinutes("", hours = true))
        assertNull(typedMinutes("abc", hours = false))
    }

    @Test
    fun theBannerCountsWholeDaysLeft() {
        val now = 1_800_000_000_000L
        assertEquals(7, cheatDaysLeft(now + CHEAT_BANNER_MS, now))
        assertEquals(1, cheatDaysLeft(now + 1, now))
        assertEquals(0, cheatDaysLeft(now, now))
        assertEquals(10, minutesToDeadline(now + 600_000L, now))
        assertEquals(1, minutesToDeadline(now + 1, now))
        assertEquals(0, minutesToDeadline(now - 1, now))
    }

    @Test
    fun theBannerAndNewStatesReadInEnglishAndSpanish() {
        inLanguage("en") {
            assertEquals(
                "You have cheated your way out of the alarm. Do you feel proud? Be accountable.",
                cheatBannerMessage(),
            )
            assertEquals("7 days left", cheatDaysLabel(7))
            assertEquals("Partner timed out · unlocked fairly", checkLabel("partner_timeout"))
            assertEquals("Bypassed (cheat recorded)", checkLabel("cheated"))
        }
        inLanguage("es") {
            assertEquals(
                "Hiciste trampa para salir de la alarma. ¿Te sientes orgulloso? Sé responsable.",
                cheatBannerMessage(),
            )
            assertEquals("7 días restantes", cheatDaysLabel(7))
            assertEquals("Tu amigo no respondió · desbloqueado", checkLabel("partner_timeout"))
            assertEquals("Evadido (trampa registrada)", checkLabel("cheated"))
        }
    }
}
