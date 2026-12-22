package app.bridgealarm

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RingPhrasesTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val day = 24 * hour
    private val studio = Source("studio", Mode.TIMED, 0, Task.PHRASE, PhraseStyle.SMART)

    private fun personal(id: String, title: String, after: Long = hour, days: Int = 127) =
        Alarm(
            id,
            title,
            now + after,
            Task.PHRASE,
            days = days,
            daily = days > 0,
            state = State.ARMED,
            phraseMode = ManualPhrase.SMART,
        )

    private fun event(id: String, title: String, after: Long = hour, source: String = "studio") =
        Alarm(id, title, now + after, Task.PHRASE, source, state = State.ARMED)

    private fun needs(
        vararg alarms: Alarm,
        sources: List<Source> = listOf(studio),
        calendar: String = "Studio",
        tone: AiTone = AiTone.GENTLE,
        pool: (String) -> PhrasePool = { PhrasePool() },
    ) =
        PhraseNeeds.find(
            ViewData(
                alarms.toList(),
                sources,
                listOf(CalendarChoice("studio", 1, calendar, "tester", true, false)),
            ),
            tone,
            spanish = false,
            now,
            pool,
        )

    private fun seen(
        vararg titles: Wanted,
        tone: AiTone = AiTone.GENTLE,
        pool: (String) -> PhrasePool = { PhrasePool() },
    ) = PhraseNeeds.look(titles.toList(), tone, spanish = false, now, pool)

    private fun PhrasePool.rings(count: Int): List<String?> {
        var pool = this
        return List(count) { pool.next(tone).also { pool = pool.take(tone, now) } }
    }

    @Test
    fun everyRingTakesANewPhraseThenTheOldestOne() {
        val pool = PhrasePool().add(listOf("One", "Two", "Three"), AiTone.GENTLE, now)
        assertEquals(
            listOf("One", "Two", "Three", "One", "Two", "Three", "One"),
            pool.rings(7),
        )
    }

    @Test
    fun aPhraseIsNeverRepeatedOnTheVeryNextRing() {
        val single = PhrasePool().add(listOf("One"), AiTone.GENTLE, now).take(AiTone.GENTLE, now)
        assertNull(single.next(AiTone.GENTLE))
        assertEquals(single, single.take(AiTone.GENTLE, now))
        assertEquals(listOf("Two", "One", "Two"), single.add(listOf("Two"), AiTone.GENTLE, now).rings(3))
    }

    @Test
    fun newPhrasesSkipTheOnesAlreadySeen() {
        val pool =
            PhrasePool()
                .add(listOf("Take it now", "Water first"), AiTone.GENTLE, now)
                .take(AiTone.GENTLE, now)
        val filled = pool.add(listOf("take IT now", "WATER first", "Half way there"), AiTone.GENTLE, now)
        assertEquals(listOf("Water first", "Half way there"), filled.waiting)
        assertEquals(listOf("Take it now"), filled.used)
    }

    @Test
    fun anotherToneReplacesWhatIsWaitingWhenItArrives() {
        val gentle = PhrasePool().add(listOf("One", "Two"), AiTone.GENTLE, now)
        // Until then neither the screen nor the alarm uses the ones in the earlier tone.
        assertNull(gentle.next(AiTone.STRICT))
        assertEquals(gentle, gentle.take(AiTone.STRICT, now))
        assertEquals("One", gentle.next(AiTone.GENTLE))
        val need = needs(personal("a", "Antibiotic"), tone = AiTone.STRICT, pool = { gentle }).single()
        assertEquals(8, need.count)
        assertEquals(listOf("Up", "Now"), gentle.add(listOf("Up", "Now"), AiTone.STRICT, now).waiting)
    }

    @Test
    fun aPoolSurvivesBeingSaved() {
        val pool =
            PhrasePool()
                .add(listOf("Señal", "Dos \"tres\""), AiTone.FUNNY, now)
                .take(AiTone.FUNNY, now + 5)
        assertEquals(pool, PhrasePool.read(pool.encode()))
        assertEquals(PhrasePool(), PhrasePool.read("not json"))
        assertEquals(PhrasePool(), PhrasePool.read(null))
        var long = PhrasePool()
        repeat(60) {
            long = long.add(listOf("Phrase $it"), AiTone.FUNNY, now).take(AiTone.FUNNY, now)
        }
        assertEquals(24, long.used.size)
        assertEquals("Phrase 59", long.used.last())
    }

    @Test
    fun onlySmartPhrasesOnThisPhoneAreWrittenByTheAi() {
        val private = studio.copy(id = "private", phraseStyle = PhraseStyle.PRIVATE)
        val birthdays = studio.copy(id = CONTACT_BIRTHDAYS)
        val alarms =
            arrayOf(
                personal("smart", "Antibiotic"),
                personal("random", "Stretch").copy(task = Task.RANDOM),
                event("event", "Studio review"),
                personal("fixed", "Fixed").copy(phraseMode = ManualPhrase.FIXED),
                personal("hidden", "Hidden").copy(phraseMode = ManualPhrase.PRIVATE),
                personal("math", "Math").copy(task = Task.MATH),
                event("private", "Private event", source = "private"),
                event("birthday", "Dana’s birthday", source = CONTACT_BIRTHDAYS),
                event("unknown", "No rule", source = "gone"),
                event("group", "Group wake up", source = "group:1"),
                event("friend", "Friend check", source = "check:1"),
                personal("done", "Done").copy(state = State.DONE),
                personal("off", "Paused").copy(state = State.PAUSED),
                personal("later", "Next week", after = 4 * day),
            )
        val found = needs(*alarms, sources = listOf(studio, private, birthdays))
        assertEquals(listOf("Antibiotic", "Stretch", "Studio review"), found.map { it.topic })
    }

    @Test
    fun aCalendarPrefixIsNotPartOfTheTitle() {
        val rule = studio.copy(mode = Mode.PREFIX, prefix = "Wake")
        assertEquals("Studio review", needs(event("a", "Wake: Studio review"), sources = listOf(rule)).single().topic)
    }

    @Test
    fun codesLinksAndMedicalSpecialtiesStayOnThePhone() {
        fun topic(title: String, calendar: String = "Studio", spanish: Boolean = false) =
            PhraseNeeds.topic(title, calendar, spanish)
        assertEquals("Take 2 pills", topic("Take 2 pills"))
        assertEquals("Antibiotic", topic("Antibiotic"))
        assertEquals("吃药", topic("吃药"))
        assertEquals("Team call", topic("Team call 555 010 9921"))
        assertEquals("Front door", topic("Front door 4471"))
        assertEquals("Bus to town", topic("Bus 4471 to town"))
        assertEquals("Lock the shed", topic("Lock the shed 44-71 - 2"))
        assertEquals("Portón", topic("Portón 4471#", spanish = true))
        assertEquals("Gym 6:30", topic("Gym 6:30"))
        assertEquals("Review", topic("Review https://example.com/a?b=1"))
        assertNull(topic("https://example.com/room"))
        // A link can be in any alphabet. What is around it is still the topic.
        assertEquals("visita", topic("visita ejemplo.中国", spanish = true))
        assertEquals("Mirar mañana", topic("Mirar пример.рф/горы mañana", spanish = true))
        assertEquals("Yoga 6:30", topic("Yoga 6:30 उदाहरण.भारत"))
        assertEquals("Pay rent", topic("Pay rent ejemplo。中国"))
        assertEquals("Review y", topic("Review https://example.com/a y ejemplo.中国"))
        assertNull(topic("例え.テスト"))
        assertEquals("Llamar a las 6.30 p.m.", topic("Llamar a las 6.30 p.m.", spanish = true))
        assertEquals("Comprar pan...queso", topic("Comprar pan...queso", spanish = true))
        assertEquals("Appointment", topic("Therapy with Dana"))
        assertEquals("Cita", topic("Psicóloga a las 5", spanish = true))
        assertEquals("Appointment", topic("Follow up", calendar = "Doctor"))
        assertEquals(70, topic("x".repeat(120))?.length)
    }

    @Test
    fun aTitleThatMentionsACodeOrPasswordIsNeverSent() {
        fun topic(title: String) = PhraseNeeds.topic(title, "Studio", spanish = false)
        listOf(
                "Door code ABCD",
                "DOOR CODE ABCD",
                "Gate code: blue falcon",
                "Code for the front door KEYS",
                "Code for the cabin falcon",
                "Code WXYZ",
                "Code: falcon",
                "Wi-Fi code falcon",
                "Cabin check in lockbox code KEYS",
                "Cabin check in, use code falcon",
                "Studio code WXYZ",
                "Airbnb code falcon",
                "Get the code falcon from Dana",
                "Change to code falcon",
                "Promo code SAVE20",
                "door_code_falcon",
                "Doorcode falcon",
                "Code44 falcon",
                "Ｇａｔｅ ｃｏｄｅ falcon",
                "Team call 555 010 9921 passcode 7781",
                "Team call access code review-blue",
                "Team call access code review blue",
                "Security code review-blue",
                "Security code falcon",
                "Lock combo falcon",
                "Locker combination 7 3 9",
                "Cabin, wifi: falcon",
                "Zoom ID falcon",
                "Passwd falcon",
                "OTP 12AB34",
                "2FA A1B2C3",
                "MFA for the bank falcon",
                "Bank token falcon",
                "Card CVV 771",
                "Licence key falcon",
                "Recovery keys falcon",
                "Seed phrase falcon river",
                "Frase de recuperación halcón",
                // The secret can come first.
                "KEYS is the door code",
                "Bluebird wifi password",
                "Falcon, Dana's passwords",
                "Halcón es la clave",
                "Código del portón halcón",
                "NIP halcón",
                "Contraseñas halcón",
                "CÓDIGO HALCÓN",
                "CONTRASEÑA HALCÓN",
            )
            .forEach { assertNull(it, topic(it)) }
    }

    /** Nothing names them, but few other words look like this. */
    @Test
    fun aMixOfLettersAndDigitsIsLeftOut() {
        fun topic(title: String) = PhraseNeeds.topic(title, "Studio", spanish = false)
        assertEquals("Check in", topic("Check in XK7T9Q"))
        assertEquals("Locker by the pool", topic("Locker 12ab34 by the pool"))
        assertNull(topic("A1B2C3"))
        for (everyday in
            listOf(
                "Vitamin B12",
                "Run 1h30min",
                "Row 10x100m",
                "Squats 3x12reps",
                "CS101 homework",
                "Gate B12B",
                "Buy a PS5",
                "Yoga 6:30pm",
                "Take 500mg",
                "1on1 with Dana",
            )) assertEquals(everyday, topic(everyday))
    }

    @Test
    fun everydayCodesArentSecrets() {
        listOf(
                "Studio review",
                "Code review",
                "CODE REVIEW",
                "Code reviews with Dana",
                "Security code review",
                "Dress code for the gala",
                "Dress code: formal",
                "Learn to code",
                "Learn to code HTML",
                "Time to code",
                "Write code for the demo",
                "QR code stickers",
                "Coding class",
                "Lock the door",
                "Spin class",
            )
            .forEach { assertEquals(it, PhraseNeeds.topic(it, "Studio", spanish = false)) }
    }

    @Test
    fun invisibleCharactersDontHideWhatATitleIsAbout() {
        for (hidden in listOf("\u200B", "\u200C", "\u200D", "\u00AD", "\u2060", "\uFEFF")) {
            fun topic(title: String) = PhraseNeeds.topic(title, "Studio", spanish = false)
            assertEquals("Appointment", topic("Ther${hidden}apy with Dana"))
            assertNull(topic("Pass${hidden}word falcon"))
            assertEquals("Studio review", topic("Studio${hidden} review"))
        }
    }

    @Test
    fun thePhoneAsksAgainOnceHalfAreGone() {
        val daily = personal("a", "Antibiotic")
        val first = needs(daily).single()
        assertEquals(8, first.count)
        assertTrue(first.avoid.isEmpty())
        var pool = PhrasePool().add(List(8) { "Phrase $it" }, AiTone.GENTLE, now - 2 * hour)
        repeat(4) {
            assertTrue(needs(daily, pool = { pool }).isEmpty())
            pool = pool.take(AiTone.GENTLE, now)
        }
        assertTrue(needs(daily, pool = { pool }).isEmpty())
        pool = pool.take(AiTone.GENTLE, now)
        val next = needs(daily, pool = { pool }).single()
        assertEquals(5, next.count)
        assertEquals(8, next.avoid.size)
    }

    @Test
    fun aOneTimeAlarmNeedsFewPhrases() {
        assertEquals(3, needs(event("a", "Studio review")).single().count)
        val same = needs(event("a", "Standup"), event("b", "Standup", after = day), event("c", "Standup", after = 2 * day))
        assertEquals(5, same.single().count)
    }

    @Test
    fun aTitleWithNothingNewIsLeftAloneForADay() {
        fun asked(phrases: List<String>, ago: Long) = PhrasePool().add(phrases, AiTone.GENTLE, now - ago)
        val daily = personal("a", "Antibiotic")
        assertTrue(needs(daily, pool = { asked(emptyList(), 23 * hour) }).isEmpty())
        assertEquals(1, needs(daily, pool = { asked(emptyList(), 25 * hour) }).size)
        assertTrue(needs(daily, pool = { asked(listOf("One"), hour / 2) }).isEmpty())
        assertEquals(7, needs(daily, pool = { asked(listOf("One"), 2 * hour) }).single().count)
    }

    @Test
    fun anUntitledAlarmStillGetsPhrases() {
        assertEquals("Start the day", needs(personal("a", "Alarmoment")).single().topic)
    }

    @Test
    fun aDraftsOwnPhraseRingsFirst() {
        val pool = PhrasePool().add(listOf("One", "Two"), AiTone.GENTLE, now)
        assertEquals(
            listOf("Draft", "One", "Two"),
            pool.lead("Draft", AiTone.GENTLE, now).rings(3),
        )
        assertEquals(listOf("Two", "One"), pool.lead("Two", AiTone.GENTLE, now).rings(2))
    }

    @Test
    fun aDraftsOwnPhraseStaysFirstInEveryTone() {
        for (tone in AiTone.entries) {
            val draft = PhrasePool().lead("Draft", tone, now)
            assertEquals(7, needs(personal("a", "Antibiotic"), tone = tone, pool = { draft }).single().count)
            assertEquals(listOf("Draft", "One"), draft.add(listOf("One"), tone, now).rings(2))
        }
    }

    /** Saved by 0.5.13, when the AI could still answer with a line that fits any title. */
    @Test
    fun phrasesFromEarlierInstructionsAreReplacedOnceNewOnesArrive() {
        val old =
            PhrasePool.read(
                """{"waiting":["One","Two","Three","Four","Five"],"used":["Zero"],
                "tone":"GENTLE","rest":${now + hour},"touched":$now}""",
            )
        assertNull("They could fit any alarm", old.next(AiTone.GENTLE))
        assertEquals(8, needs(personal("a", "Antibiotic"), pool = { old }).single().count)
        val new = old.add(listOf("The antibiotic goes first"), AiTone.GENTLE, now)
        assertEquals(listOf("The antibiotic goes first"), new.waiting)
        assertEquals(emptyList<String>(), new.used)
        assertEquals("The antibiotic goes first", new.next(AiTone.GENTLE))
        assertEquals(new, PhrasePool.read(new.encode()))
    }

    @Test
    fun titlesOnScreenGetTheirPhrasesDaysAhead() {
        val found = seen(Wanted("Flight to Rome"), Wanted("Studio review"), Wanted("Flight to Rome"))
        assertEquals(listOf("Flight to Rome", "Studio review"), found.map { it.topic })
        assertEquals(listOf(3, 3), found.map { it.count })
        assertEquals(PhraseNeeds.key("Flight to Rome", false), found.first().key)
    }

    @Test
    fun titlesOnScreenAreNotAskedForTwice() {
        fun asked(phrases: List<String>, ago: Long) = PhrasePool().add(phrases, AiTone.GENTLE, now - ago)
        val flight = Wanted("Flight to Rome")
        // One is enough to show.
        assertTrue(seen(flight, pool = { asked(listOf("One"), 2 * hour) }).isEmpty())
        assertTrue(seen(flight, pool = { asked(emptyList(), 23 * hour) }).isEmpty())
        assertEquals(1, seen(flight, pool = { asked(emptyList(), 25 * hour) }).size)
        val gentle = asked(listOf("One"), 0)
        assertEquals(3, seen(flight, tone = AiTone.FUNNY, pool = { gentle }).single().count)
    }

    @Test
    fun titlesOnScreenKeepTheSameSecrets() {
        assertTrue(seen(Wanted("Door code ABCD"), Wanted("https://example.com/room"), Wanted(" ")).isEmpty())
        assertEquals("Appointment", seen(Wanted("Follow up", "Doctor")).single().topic)
        assertEquals("Start the day", seen(Wanted("Alarmoment")).single().topic)
    }

    @Test
    fun automaticRequestsLeaveRoomForThePersonsOwn() {
        var limit = AskLimit()
        repeat(20) {
            assertTrue(limit.allows(now))
            limit = limit.sent(now)
        }
        assertFalse(limit.allows(now))
        assertTrue(limit.allows(now + day))
        assertEquals(limit, AskLimit.read(limit.encode()))
        assertEquals(AskLimit(), AskLimit.read("x"))
    }

    @Test
    fun aFailureWaitsBeforeTheNextRequest() {
        val limit = AskLimit().sent(now)
        assertFalse(limit.failed("offline", now).allows(now + 30_000))
        assertTrue(limit.failed("offline", now).allows(now + 60_000))
        assertFalse(limit.failed("ai_unavailable", now).allows(now + 60_000))
        assertTrue(limit.failed("ai_unavailable", now).allows(now + hour))
        val tomorrow = (now / day + 1) * day
        assertFalse(limit.failed("ai_limit", now).allows(tomorrow - 1))
        assertTrue(limit.failed("ai_limit", now).allows(tomorrow))
        // Someone who tried again and got an answer has shown the service works.
        assertTrue(limit.failed("ai_unavailable", now).answered().allows(now))
        assertEquals(limit, limit.failed("offline", now).answered())
    }

    @Test
    fun theSoonestTitlesGoInOneRequest() {
        val alarms = Array(14) { personal("a$it", "Task $it", after = (20 - it) * hour) }
        val found = needs(*alarms)
        assertEquals(List(10) { "Task ${13 - it}" }, found.map { it.topic })
        val request = AiAssist.ringsRequest(found, spanish = true, AiTone.FUNNY)
        assertEquals("aiRings", request.getString("action"))
        assertEquals("es", request.getString("lang"))
        assertEquals("funny", request.getString("tone"))
        val titles = request.getJSONArray("titles")
        assertEquals(10, titles.length())
        assertEquals(setOf("title", "count", "avoid"), titles.getJSONObject(0).keys().asSequence().toSet())
        assertEquals("Task 13", titles.getJSONObject(0).getString("title"))
    }

    @Test
    fun repliesStayInOrderAndKeepOnlyTypeablePhrases() {
        val reply = JSONObject("""{"rings":[["Take it now","","Two\nlines"],[],"oops"]}""")
        assertEquals(listOf(listOf("Take it now"), emptyList(), emptyList(), emptyList()), AiAssist.rings(reply, 4))
        assertEquals(listOf(emptyList<String>()), AiAssist.rings(JSONObject("{}"), 1))
    }

    @Test
    fun theSameTitleSharesItsPhrasesInEachLanguage() {
        assertEquals(PhraseNeeds.key(" Antibiotic ", false), PhraseNeeds.key("Antibiotic", false))
        assertTrue(PhraseNeeds.key("Antibiotic", false) != PhraseNeeds.key("Antibiotic", true))
        assertTrue("Antibiotic" !in PhraseNeeds.key("Antibiotic", false))
    }
}
