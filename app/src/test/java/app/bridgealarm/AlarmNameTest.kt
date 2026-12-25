package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class AlarmNameTest {
    private val walk = Alarm("id", "Morning walk", 1000, Task.SIMPLE, clock = "07:30")
    private val lesson = walk.copy(title = "Piano lesson", source = "studio")

    private fun rule(style: PhraseStyle, task: Task = Task.PHRASE) =
        Source("studio", Mode.TIMED, 0, task, style)

    private fun Alarm.locked(vararg rules: Source) = nameOnScreen(true, true, rules.toList())

    @Test
    fun onlyANameThatSomeoneGaveIsShown() {
        assertEquals("Morning walk", givenName(" Morning walk "))
        // What an alarm without a name is saved as.
        for (title in listOf("Alarmoment", "", "  ")) {
            assertNull(givenName(title))
            assertNull(walk.copy(title = title).nameOnScreen(false, true, emptyList()))
        }
    }

    @Test
    fun theSwitchOnlyCountsWhileThePhoneIsLocked() {
        assertEquals("Morning walk", walk.nameOnScreen(true, true, emptyList()))
        assertNull(walk.nameOnScreen(true, false, emptyList()))
        assertEquals("Morning walk", walk.nameOnScreen(false, false, emptyList()))
    }

    @Test
    fun aLockedPhoneNeverShowsANameThatMayHoldACode() {
        for (title in listOf("Door code 4821", "Contraseña del wifi: luna2026")) {
            val alarm = walk.copy(title = title)
            assertNull(title, alarm.locked())
            assertEquals(title, alarm.nameOnScreen(false, true, emptyList()))
        }
    }

    @Test
    fun aPrivatePhraseHidesTheNameToo() {
        val private = walk.copy(task = Task.PHRASE, phraseMode = ManualPhrase.PRIVATE)
        assertNull(private.locked())
        assertEquals("Morning walk", private.nameOnScreen(false, true, emptyList()))
        for (mode in ManualPhrase.entries - ManualPhrase.PRIVATE)
            assertEquals("Morning walk", walk.copy(phraseMode = mode).locked())
    }

    @Test
    fun aCalendarKeepsWhatItsPhraseSaysAboutTitles() {
        val hidden = setOf(PhraseStyle.PRIVATE, PhraseStyle.CALENDAR)
        for (style in PhraseStyle.entries) {
            val name = "Piano lesson".takeUnless { style in hidden }
            assertEquals(style.name, name, lesson.locked(rule(style)))
            assertEquals(style.name, name, lesson.locked(rule(style, Task.RANDOM)))
            assertEquals("Piano lesson", lesson.nameOnScreen(false, true, listOf(rule(style))))
        }
        // Without a phrase to type, By topic is only the value that a new calendar is saved with.
        assertEquals("Piano lesson", lesson.locked(rule(PhraseStyle.CALENDAR, Task.SIMPLE)))
        assertNull(lesson.locked(rule(PhraseStyle.PRIVATE, Task.SIMPLE)))
        assertEquals("Piano lesson", lesson.locked(birthdaySource().copy(id = "studio")))
        // Another challenge for one event doesn't undo the calendar's choice.
        assertNull(lesson.copy(task = Task.MATH, custom = true).locked(rule(PhraseStyle.CALENDAR)))
    }

    @Test
    fun aCalendarWithoutItsRuleStaysHidden() {
        assertNull(lesson.locked())
        assertNull(lesson.locked(rule(PhraseStyle.EVENT_TITLE).copy(id = "other")))
    }

    @Test
    fun aGroupAlarmShowsItsName() {
        val dinner = walk.copy(title = "Family · Dinner", source = "group:1:2")
        assertEquals("Family · Dinner", dinner.locked())
        assertNull(dinner.nameOnScreen(true, false, emptyList()))
    }

    @Test
    fun theSwitchIsOnUntilSomeoneTurnsItOff() {
        val prefs = MemoryPrefs()
        assertTrue(OptionStore(prefs).read().nameWhenLocked)
        OptionStore(prefs).save(WakeOptions(nameWhenLocked = false))
        assertFalse(OptionStore(prefs).read().nameWhenLocked)
    }
}
