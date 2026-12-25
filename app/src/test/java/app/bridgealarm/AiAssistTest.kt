package app.bridgealarm

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Before
import org.junit.Test

class AiAssistTest {
    private val zone = ZoneId.of("America/New_York")
    private val previous = Locale.getDefault()

    @Before fun english() = Locale.setDefault(Locale.US)

    @After fun restore() = Locale.setDefault(previous)

    private fun at(day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone)

    private fun millis(day: Int, hour: Int, minute: Int = 0) =
        at(day, hour, minute).toInstant().toEpochMilli()

    private fun drafts(vararg alarms: String) =
        JSONObject("""{"note":"Drafted","alarms":[${alarms.joinToString(",")}]}""")

    private fun draft(
        title: String,
        time: String,
        days: String = "[]",
        date: String = "",
        task: String = "",
        phrase: String = "",
    ) =
        """{"title":"$title","time":"$time","days":$days,"date":"$date","task":"$task","phrase":"$phrase"}"""

    @Test
    fun draftsBecomeReviewableAlarmIdeas() {
        val result =
            AiAssist.drafts(
                drafts(
                    draft("Antibiotic", "08:00", "[1,2,3,4,5,6,7]", task = "MATH", phrase = "Take the antibiotic"),
                    draft("Water the plants", "09:15", date = "2026-12-23", phrase = "Plants need water"),
                ),
                spanish = false,
            )
        assertEquals("Drafted", result.note)
        assertEquals(
            listOf(
                AlarmIdea("Antibiotic", "08:00", 127, Task.MATH, true, phrase = "Take the antibiotic"),
                AlarmIdea(
                    "Water the plants",
                    "09:15",
                    0,
                    Task.SIMPLE,
                    false,
                    scheduledDay = LocalDate.of(2026, 12, 23).toEpochDay(),
                    phrase = "Plants need water",
                ),
            ),
            result.ideas,
        )
    }

    @Test
    fun remindersBecomeDraftsWithTheUsualLook() {
        fun bubble(text: String, every: Int, upTo: Int, from: String = "09:00", until: String = "18:00") =
            """{"text":"$text","every":$every,"upTo":$upTo,"from":"$from","until":"$until"}"""
        val rows =
            listOf(
                bubble("Drink water", 60, 0),
                bubble("Rest your eyes", 20, 40, "00:00", "00:00"),
                bubble("", 60, 0),
                bubble("Too often", 0, 0),
                bubble("Too late", 60, 0, until = "24:00"),
                bubble("Stretch", 90, 90),
                bubble("Stand up", 45, 0),
                bubble("One too many", 45, 0),
            )
        val result =
            AiAssist.drafts(
                JSONObject("""{"alarms":[],"note":"Every hour","bubbles":[${rows.take(6).joinToString(",")}]}"""),
                spanish = false,
            )
        val look = newBubbleRule()
        // Only the first five rows are read, and three of them could never be shown.
        assertEquals(
            listOf(
                look.copy(text = "Drink water", from = 540, until = 1080, frequency = BubbleFrequency.FIXED, every = 60),
                look.copy(
                    text = "Rest your eyes",
                    from = 0,
                    until = 0,
                    frequency = BubbleFrequency.RANDOM,
                    minimum = 20,
                    maximum = 40,
                ),
            ),
            result.bubbles,
        )
        assertFalse(result.empty)
        assertFalse("A draft is never on by itself", result.bubbles.any { it.enabled })
        val all =
            AiAssist.drafts(
                JSONObject("""{"alarms":[],"bubbles":[${(rows.take(2) + rows.drop(5)).joinToString(",")}]}"""),
                spanish = false,
            )
        assertEquals(
            listOf("Drink water", "Rest your eyes", "Stretch", "Stand up", "One too many"),
            all.bubbles.map { it.text },
        )
        assertEquals(BubbleFrequency.FIXED, all.bubbles[2].frequency)
    }

    @Test
    fun answersCanListWhatIsSavedOrOpenAPage() {
        fun read(fields: String) = AiAssist.drafts(JSONObject("""{"alarms":[],$fields}"""), spanish = false)
        val tomorrow = read(""""note":"These are your alarms for tomorrow.","list":"alarms","day":"2026-12-22"""")
        assertEquals(SavedList.ALARMS, tomorrow.list)
        assertEquals(LocalDate.of(2026, 12, 22), tomorrow.day)
        assertTrue(tomorrow.empty)
        assertEquals(SavedList.BUBBLES, read(""""note":"Here they are.","list":"bubbles"""").list)
        assertEquals(Destination.SOUNDS, read(""""note":"${"a ".repeat(400)}","open":"SOUNDS"""").open)
        assertEquals(599, read(""""note":"${"a ".repeat(400)}"""").note.length)
        // Words this version doesn't know are left out, and so is the page it is on.
        val odd = read(""""note":"Hello","list":"groups","day":"soon","open":"ASSISTANT"""")
        assertEquals(AiDrafts(emptyList(), "Hello"), odd)
        // A service from before 0.5.15 sends only alarms and a note.
        assertEquals(AiDrafts(emptyList(), "I set alarms"), read(""""note":"I set alarms""""))
    }

    @Test
    fun draftsWithoutAPhraseUseTheDefaultChallengeAndBadTimesAreDropped() {
        fun read(usual: Task) =
            AiAssist.drafts(
                    drafts(draft("Study session", "14:00", "[1,3]"), draft("Broken", "25:00")),
                    spanish = false,
                    usual = usual,
                )
                .ideas
        for (usual in listOf(Task.SIMPLE, Task.MEMORY))
            assertEquals(listOf(AlarmIdea("Study session", "14:00", 5, usual, false)), read(usual))
    }

    @Test
    fun typingTheAiPhraseIsOneTapFromTheDefaultChallenge() {
        val draft = AlarmIdea("Run", "07:00", 127, Task.SIMPLE, false, phrase = "Shoes on")
        assertTrue(draft.offersTyping(Task.SIMPLE))
        val typed = draft.typing(true, Task.SIMPLE)
        assertEquals(draft.copy(task = Task.PHRASE, explicitTask = true), typed)
        assertTrue(typed.offersTyping(Task.SIMPLE))
        assertEquals(draft, typed.typing(false, Task.SIMPLE))
        // Nothing to offer without a phrase, over a named challenge, or when typing is the default.
        assertFalse(draft.copy(phrase = "").offersTyping(Task.SIMPLE))
        assertFalse(draft.copy(task = Task.MATH, explicitTask = true).offersTyping(Task.SIMPLE))
        assertFalse(draft.copy(task = Task.PHRASE).offersTyping(Task.PHRASE))
    }

    @Test
    fun draftsWithOneNameKeepTheirOwnEarlyAlerts() {
        val current =
            listOf(
                AlarmIdea("Run", "07:00", 127, Task.MEMORY, false, leadSeconds = 45),
                AlarmIdea("Run", "18:00", 127, Task.MEMORY, false),
            )
        fun leads(vararg times: String): List<Int> {
            val reply = drafts(*times.map { draft("Run", it, task = "MEMORY") }.toTypedArray())
            return AiAssist.drafts(reply, false, current).ideas.map { it.leadSeconds }
        }
        assertEquals(listOf(45, 0), leads("08:00", "19:00"))
        // Returned in another order, the unchanged time says which is which.
        assertEquals(listOf(0, 45), leads("18:00", "21:00"))
    }

    @Test
    fun changingOneDraftKeepsItsEarlyAlert() {
        val before = AlarmIdea("Run", "06:30", 0, Task.MEMORY, false, leadSeconds = 45)
        val reply = drafts(draft("Run", "06:15", task = "MEMORY"))
        assertEquals(45, AiAssist.drafts(reply, false, listOf(before)).ideas.single().leadSeconds)
    }

    @Test
    fun requestsSendOnlyWhatTheServiceReads() {
        val request =
            AiAssist.draftRequest(
                "diez minutos antes",
                spanish = true,
                tone = AiTone.FUNNY,
                now = at(21, 12, 5),
                next = listOf(AiEvent("Studio review", millis(22, 9))),
                current = listOf(AlarmIdea("Pills", "07:00", 5, Task.MATH, true, phrase = "Pills first")),
                bubbles =
                    listOf(
                        newBubbleRule().copy(text = "Bebe agua", frequency = BubbleFrequency.FIXED, every = 90),
                        newBubbleRule().copy(text = "Camina", from = 0, until = 0, minimum = 15, maximum = 45),
                    ),
            )
        assertEquals("aiAssist", request.getString("action"))
        assertEquals(2, request.getInt("version"))
        fun floating(index: Int) =
            request.getJSONArray("bubbles").getJSONObject(index).let { row ->
                listOf("text", "every", "upTo", "from", "until").map { row.get(it) }
            }
        assertEquals(listOf<Any>("Bebe agua", 90, 0, "09:00", "18:00"), floating(0))
        assertEquals(listOf<Any>("Camina", 15, 45, "00:00", "00:00"), floating(1))
        assertEquals("The look of a reminder stays on the phone", 5, request.getJSONArray("bubbles").getJSONObject(0).length())
        assertEquals("es", request.getString("lang"))
        assertEquals("funny", request.getString("tone"))
        assertEquals("2026-12-21T12:05", request.getString("now"))
        val event = request.getJSONArray("next").getJSONObject(0)
        assertEquals("Studio review", event.getString("title"))
        assertEquals("2026-12-22T09:00", event.getString("start"))
        val sent = request.getJSONArray("current").getJSONObject(0)
        assertEquals("[1,3]", sent.getJSONArray("days").toString())
        assertEquals("07:00", sent.getString("time"))
        assertEquals("", sent.getString("date"))
        assertEquals("MATH", sent.getString("task"))
        assertEquals("Pills first", sent.getString("phrase"))

        val phrases =
            checkNotNull(AiAssist.phrasesRequest("  Practice\npiano ", spanish = false, AiTone.GENTLE))
        assertEquals("aiPhrases", phrases.getString("action"))
        assertEquals("Practice piano", phrases.getString("title"))
        assertEquals("en", phrases.getString("lang"))

        val day =
            AiAssist.dayRequest(
                spanish = false,
                tone = AiTone.STRICT,
                date = LocalDate.of(2026, 12, 22),
                events = listOf(AiEvent("Studio review", millis(22, 9))),
                now = ZonedDateTime.of(2026, 12, 22, 2, 5, 0, 0, zone),
            )
        assertEquals("2026-12-22", day.getString("date"))
        assertEquals("2026-12-22T02:05", day.getString("now"))
        assertEquals("09:00", day.getJSONArray("events").getJSONObject(0).getString("time"))

        val report = AiAssist.reportRequest("phrase", "offensive", "x".repeat(600))
        assertEquals("aiReport", report.getString("action"))
        assertEquals(500, report.getString("content").length)
    }

    @Test
    fun aTitleWithACodeNeverLeavesThePhone() {
        fun asked(title: String, spanish: Boolean = false) =
            AiAssist.phrasesRequest(title, spanish, AiTone.GENTLE)?.getString("title")
        assertNull(asked("Door code ABCD"))
        assertNull(asked("OTP 12AB34"))
        assertNull(asked("https://example.com/room"))
        assertEquals("Team call", asked("Team call 555 010 9921"))
        assertEquals("Cita", asked("Psicóloga a las 5", spanish = true))

        // The assistant and the day plan still learn that something is on then.
        val events =
            listOf("Cabin check in, door code ABCD", "Pass\u200Bword falcon", "Code review")
                .mapIndexed { index, title ->
                    Alarm("$index", title, millis(22, 9 + index), Task.PHRASE, "open")
                }
        assertEquals(
            listOf("", "", "Code review"),
            AiAssist.events(events, listOf(Source("open", Mode.TIMED, 0, Task.PHRASE)), emptySet(), at(21, 18))
                .map { it.title },
        )
    }

    @Test
    fun aDayPlanIsForTodayOnlyBeforeFourInTheMorning() {
        assertEquals(LocalDate.of(2026, 12, 21), AiAssist.planDay(at(21, 3, 59)))
        assertEquals(LocalDate.of(2026, 12, 22), AiAssist.planDay(at(21, 4)))
    }

    @Test
    fun onlyThatDaysVisibleOwnEventsAreSent() {
        fun row(id: String, title: String, source: String, start: Long) =
            Alarm(id, title, start, Task.PHRASE, source)
        val alarms =
            listOf(
                row("1", "Secret appointment", "private", millis(22, 12, 30)),
                row("2", "Studio review", "open", millis(22, 9)),
                row("3", "Hidden", "hidden", millis(22, 10)),
                row("4", "Group trip", "group:abc", millis(22, 11)),
                row("5", "Birthday", CONTACT_BIRTHDAYS, millis(22, 9)),
                row("6", "My alarm", "", millis(22, 8)),
                row("7", "Next week", "open", millis(28, 9)),
            )
        val sources =
            listOf(
                Source("open", Mode.TIMED, 0, Task.PHRASE),
                Source("private", Mode.TIMED, 0, Task.PHRASE, PhraseStyle.PRIVATE),
            )
        assertEquals(
            listOf(AiEvent("Studio review", millis(22, 9)), AiEvent("", millis(22, 12, 30))),
            AiAssist.events(alarms, sources, setOf("hidden"), at(21, 18), LocalDate.of(2026, 12, 22)),
        )
        assertEquals(
            listOf("Studio review", "", "Next week"),
            AiAssist.events(alarms, sources, setOf("hidden"), at(21, 18)).map { it.title },
        )
    }

    @Test
    fun aWakeUpSuggestionBecomesADatedAlarm() {
        val date = LocalDate.of(2026, 12, 22)
        assertEquals(
            AlarmIdea("Studio review at 9", "07:30", 0, Task.QR, false, date.toEpochDay()),
            AiAssist.wake(
                JSONObject("""{"wake":"07:30","line":"Studio review at 9"}"""),
                date,
                usual = Task.QR,
            ),
        )
        assertNull(AiAssist.wake(JSONObject("""{"wake":"soon","line":"Studio review"}"""), date))
    }

    @Test
    fun onlyPhrasesThatCanBeTypedAreOffered() {
        val reply =
            JSONObject(
                """{"phrases":["Good morning studio","   ","${"x".repeat(70)}","Good morning studio","One two"]}""",
            )
        assertEquals(listOf("Good morning studio", "One two"), AiAssist.phrases(reply))
    }

    @Test
    fun changedListsKeepEarlyAlertsAndChosenChallenges() {
        val before =
            listOf(
                AlarmIdea("Run", "06:30", 0, Task.MATH, true, leadSeconds = 45),
                AlarmIdea("Stretch", "07:00", 0, Task.CODE, false, leadSeconds = 45),
            )
        val reply = drafts(draft("Run", "06:15", phrase = "Time to run"), draft("Stretch", "07:15"))
        val changed = AiAssist.drafts(reply, false, before).ideas
        assertEquals(listOf(45, 45), changed.map { it.leadSeconds })
        assertEquals(Task.MATH, changed.first().task)
        assertEquals(true, changed.first().explicitTask)
    }

    @Test
    fun anEarlyAlertInTheWordsIsAppliedToEveryDraft() {
        val reply = drafts(draft("Run", "06:30"), draft("Stretch", "07:00"))
        assertEquals(listOf(600, 600), AiAssist.drafts(reply, false, lead = 600).ideas.map { it.leadSeconds })
        val before = listOf(AlarmIdea("Run", "06:30", 0, Task.MEMORY, false, leadSeconds = 45))
        val one = drafts(draft("Run", "06:30"))
        assertEquals(0, AiAssist.drafts(one, false, before, lead = 0).ideas.single().leadSeconds)
    }

    @Test
    fun contactBirthdaysAreNeverTheNextEvent() {
        fun row(id: String, source: String, start: Long) = Alarm(id, id, start, Task.PHRASE, source)
        fun choice(id: String) =
            CalendarChoice(id, 1L, id, "This phone", sync = true, primary = false)
        val view =
            ViewData(
                alarms = listOf(row("birthday", CONTACT_BIRTHDAYS, millis(22, 9)), row("meeting", "work", millis(22, 15))),
                choices = listOf(choice(CONTACT_BIRTHDAYS), choice("work")),
                calendarReady = true,
            )
        assertEquals(millis(22, 15), view.nextAssistantEvent(emptySet(), millis(21, 12)))
    }

    @Test
    fun aWakeUpTimeAlreadyGoneIsRefused() {
        val today = LocalDate.of(2026, 12, 21)
        fun idea(clock: String) = AlarmIdea("Studio", clock, 0, Task.MATH, false, today.toEpochDay())
        assertTrue(AiAssist.passed(idea("01:30"), at(21, 2)))
        assertTrue(AiAssist.passed(idea("02:00"), at(21, 2)))
        assertFalse(AiAssist.passed(idea("07:30"), at(21, 2)))
    }

    @Test
    fun theCourseNoteMatchesTheDaysThatRepeat() {
        fun batch(days: Int) =
            AlarmBatch(
                listOf(BatchDraft(AlarmIdea("Meds", "07:00", days, Task.MATH, false))),
                course = "for 7 days",
            )
        assertTrue(courseNote(batch(127)).contains("every day"))
        assertTrue(courseNote(batch(127)).contains("last day"))
        assertFalse(courseNote(batch(31)).contains("every day"))
        assertFalse(courseNote(batch(31)).contains("last day"))
        assertTrue(courseNote(batch(31)).contains("for 7 days"))
    }

    @Test
    fun aRandomChallengeOnlyMayAskForThePhrase() {
        fun idea(task: Task) = AlarmIdea("Run", "07:00", 0, task, false, phrase = "Shoes on")
        assertEquals("Type “Shoes on”", idea(Task.PHRASE).phraseHint)
        assertEquals("If it asks for a phrase, type “Shoes on”", idea(Task.RANDOM).phraseHint)
        assertNull(idea(Task.MATH).phraseHint)
    }
}
