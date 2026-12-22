package app.bridgealarm

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** The small pictures and words under an alarm's name, with fictitious alarms. */
class AlarmFactsTest {
    private val before = Locale.getDefault()
    private val today = LocalDate.now()
    private val walk =
        Alarm(
            "walk",
            "Park walk",
            at(today.plusDays(1).atTime(15, 30)),
            Task.SIMPLE,
            clock = "15:30",
            state = State.ARMED,
        )
    private val lesson = walk.copy(id = "lesson", title = "Guitar lesson", source = "7", clock = "")

    @Before fun english() = Locale.setDefault(Locale.US)

    @After fun restore() = Locale.setDefault(before)

    private fun at(time: LocalDateTime) =
        time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun Alarm.early(seconds: Int) = copy(leadSeconds = seconds, fire = start - seconds * 1000L)

    private fun Alarm.shown() =
        facts { if (it == start) "3:30 PM" else "?" }.map { it.art to it.text }

    @Test
    fun aPlainAlarmHasNothingToAdd() {
        assertTrue(walk.shown().isEmpty())
        assertTrue(lesson.shown().isEmpty())
    }

    @Test
    fun anEventSaysWhenItStartsAndHowEarlyThePhoneRings() {
        assertEquals(
            listOf(Artwork.EVENT to "Event at 3:30 PM", Artwork.HOURGLASS to "3 h early"),
            lesson.early(3 * 3600).shown(),
        )
        assertEquals("Target 3:30 PM", walk.early(45).shown().first().second)
        assertEquals("Group time 3:30 PM", walk.copy(source = "group:run").early(45).shown().first().second)
        Locale.setDefault(Locale.forLanguageTag("es"))
        assertEquals(
            listOf("Evento a las 3:30 PM", "3 h antes"),
            lesson.early(3 * 3600).shown().map { it.second },
        )
    }

    @Test
    fun theDayAppearsOnlyWhenTheEventIsOnAnotherOne() {
        val dawn = lesson.copy(start = at(today.plusDays(1).atTime(0, 30))).early(3600)
        assertEquals("Event at Tomorrow · 3:30 PM", dawn.shown().first().second)
    }

    @Test
    fun repeatsAreSaidForPersonalAndCalendarAlarms() {
        val hourly = lesson.early(3600).copy(hours = 1, anchor = lesson.start)
        assertEquals(
            listOf("Event at 3:30 PM", "1 h early", "Every hour"),
            hourly.shown().map { it.second },
        )
        assertEquals(Artwork.REPEAT to "Every 3 h", hourly.copy(hours = 3).shown().last())
        assertEquals("Daily", walk.copy(daily = true, days = 127).shown().single().second)
        assertEquals("Mon · Wed", walk.copy(daily = true, days = 5).shown().single().second)
        // A repeat that was stopped no longer happens.
        assertTrue(hourly.copy(stopped = true).shown().none { it.first == Artwork.REPEAT })
        Locale.setDefault(Locale.forLanguageTag("es"))
        assertEquals("Cada hora", hourly.shown().last().second)
    }

    @Test
    fun aMissedReminderExplainsWhyItRingsAtTheStart() {
        assertEquals(
            listOf(Artwork.EVENT to "At start · The 15 min reminder had passed"),
            lesson.copy(leadSeconds = 900, fire = lesson.start).shown(),
        )
    }

    @Test
    fun aSnoozeOrAFinishedAlarmHidesTheOldPlan() {
        assertTrue(lesson.early(900).copy(snoozes = 1).shown().isEmpty())
        assertTrue(lesson.early(900).copy(state = State.DONE).shown().isEmpty())
        // An excluded event can still be turned back on, so its plan stays.
        assertEquals(2, lesson.early(900).copy(state = State.SKIP).shown().size)
    }

    @Test
    fun theDetailsOnlyMentionWhatIsUnusual() {
        assertEquals("Tomorrow", walk.cardDetails(null, null))
        assertEquals("Tomorrow · Music", lesson.cardDetails(null, "Music"))
        assertEquals("Tomorrow · Snoozed · Music", lesson.copy(snoozes = 1).cardDetails(null, "Music"))
        assertEquals("Tomorrow · Shared", walk.copy(source = "group:run").cardDetails(null, null))
        // The date of a paused alarm is old. A repeating one says how it repeats just below.
        val paused = walk.copy(state = State.PAUSED)
        assertEquals("Once · Paused", paused.cardDetails(null, null))
        assertEquals("Paused", paused.copy(daily = true, days = 127).cardDetails(null, null))
        Locale.setDefault(Locale.forLanguageTag("es"))
        assertEquals("Mañana · Música", lesson.cardDetails(null, "Música"))
    }

    @Test
    fun thePictureOnTheLeftIsTheCategoryUnlessItsHeadingShowsIt() {
        assertEquals(Artwork.CLOCK, walk.kindArt)
        assertEquals(Artwork.CALENDAR, lesson.kindArt)
        assertEquals(Artwork.CAKE, lesson.copy(source = CONTACT_BIRTHDAYS).kindArt)
        assertEquals(Artwork.PEOPLE, walk.copy(source = "group:run").kindArt)
        assertEquals(Artwork.HIGH_FIVE, walk.copy(source = "check:sam").kindArt)
    }

    @Test
    fun theCornerNamesTheChallengeAndTheAi() {
        assertEquals("Challenge: Simple dismiss", walk.challengeName(ai = false))
        val typed = walk.copy(task = Task.PHRASE)
        assertEquals("Challenge: Phrase", typed.challengeName(ai = false))
        assertEquals("Challenge: Phrase · AI phrasing", typed.challengeName(ai = true))
        // The surprise is kept: a random challenge is not revealed ahead of time.
        assertEquals("Challenge: Random", walk.copy(task = Task.RANDOM).challengeName(ai = false))
        assertEquals("Challenge: Friend code", walk.copy(source = "check:sam").challengeName(ai = false))
        Locale.setDefault(Locale.forLanguageTag("es"))
        assertEquals("Reto: Frase · Frases con IA", typed.challengeName(ai = true))
    }

    @Test
    fun theStarsTakeTurnsAndRestTogether() {
        for (turn in listOf(0f, .22f, .44f)) {
            assertEquals(0f, twinkle(0f, turn), .001f)
            assertEquals(1f, twinkle(turn + .28f, turn), .001f)
            // The jump back to the start must not be visible.
            assertEquals(0f, twinkle(1f, turn), .001f)
        }
    }
}
