package app.bridgealarm

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal enum class AiTone {
    GENTLE,
    FUNNY,
    STRICT,
}

internal data class AiEvent(val title: String, val start: Long)

/** What the assistant can list from this phone. The service never sees any of it. */
internal enum class SavedList {
    ALARMS,
    BUBBLES,
}

internal data class AiDrafts(
    val ideas: List<AlarmIdea>,
    val note: String,
    val bubbles: List<BubbleRule> = emptyList(),
    /** What the note introduces: everything saved of that kind, or only the alarms on [day]. */
    val list: SavedList? = null,
    val day: LocalDate? = null,
    /** The page where the person can do what the note explains. */
    val open: Destination? = null,
) {
    val empty
        get() = ideas.isEmpty() && bubbles.isEmpty()
}

/** What the service said, or why there is nothing. */
internal data class AiAnswer(val reply: JSONObject?, val issue: String)

/**
 * Premium suggestions. The phone sends only what one request needs and turns the answer into
 * drafts. Nothing is saved until the person confirms it.
 */
internal object AiAssist {
    private val moment = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", Locale.ROOT)
    private val time = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    private val clockPattern = Regex("""([01]\d|2[0-3]):[0-5]\d""")
    /** From 2 on, the service also answers with reminders, saved lists and pages to open. */
    private const val VERSION = 2
    const val BUBBLES = 5
    private const val NOTE = 600
    private val control = Regex("""[\p{Cc}\p{Zl}\p{Zp}\u202a-\u202e\u2066-\u2069]+""")

    fun draftRequest(
        text: String,
        spanish: Boolean,
        tone: AiTone,
        now: ZonedDateTime,
        next: List<AiEvent> = emptyList(),
        current: List<AlarmIdea> = emptyList(),
        bubbles: List<BubbleRule> = emptyList(),
    ): JSONObject =
        request("aiAssist", spanish, tone).apply {
            put("version", VERSION)
            put("text", clean(text, 500))
            put("now", moment.format(now))
            val events = JSONArray()
            for (event in next.take(5)) events.put(
                payload(
                    "title" to clean(event.title, 120),
                    "start" to moment.format(local(event.start, now.zone)),
                ),
            )
            put("next", events)
            if (current.isNotEmpty()) {
                val drafts = JSONArray()
                for (idea in current.take(AssistantBatch.LIMIT)) drafts.put(draft(idea))
                put("current", drafts)
            }
            if (bubbles.isNotEmpty()) {
                val drafts = JSONArray()
                for (rule in bubbles.take(BUBBLES)) drafts.put(draft(rule))
                put("bubbles", drafts)
            }
        }

    /** Null when nothing in [title] may leave the phone. */
    fun phrasesRequest(title: String, spanish: Boolean, tone: AiTone): JSONObject? =
        PhraseNeeds.topic(title, "", spanish)?.let {
            request("aiPhrases", spanish, tone).put("title", it)
        }

    /** Phrases for the coming rings, asked for ahead of time. */
    fun ringsRequest(needs: List<PhraseNeed>, spanish: Boolean, tone: AiTone): JSONObject {
        val titles = JSONArray()
        for (need in needs) titles.put(
            payload(
                "title" to need.topic,
                "count" to need.count,
                "avoid" to JSONArray(need.avoid),
            ),
        )
        return request("aiRings", spanish, tone).put("titles", titles)
    }

    fun dayRequest(
        spanish: Boolean,
        tone: AiTone,
        date: LocalDate,
        events: List<AiEvent>,
        now: ZonedDateTime,
    ): JSONObject {
        val rows = JSONArray()
        for (event in events.take(20)) rows.put(
            payload(
                "title" to clean(event.title, 120),
                "time" to time.format(local(event.start, now.zone)),
            ),
        )
        return request("aiDay", spanish, tone)
            .put("date", date.toString())
            .put("now", moment.format(now))
            .put("events", rows)
    }

    fun reportRequest(kind: String, reason: String, content: String) =
        payload(
            "action" to "aiReport",
            "kind" to kind,
            "reason" to reason,
            "content" to clean(content, 500),
        )

    /** [current] are the drafts the request was changing, if any. */
    fun drafts(
        reply: JSONObject,
        spanish: Boolean,
        current: List<AlarmIdea> = emptyList(),
        lead: Int? = null,
        usual: Task = Task.SIMPLE,
    ): AiDrafts {
        val rows = reply.optJSONArray("alarms") ?: JSONArray()
        var ideas =
            (0 until minOf(rows.length(), AssistantBatch.LIMIT)).mapNotNull {
                idea(rows.optJSONObject(it), spanish, usual)
            }
        // The service has no early alerts and may leave out a challenge the person chose. A changed
        // draft keeps both, unless the words named an early alert ([lead]).
        val shared = current.map { it.leadSeconds }.distinct().singleOrNull() ?: 0
        val count = ideas.size
        // Each draft on screen goes to one row at most: the same name and time first, then the name.
        val taken = mutableSetOf<Int>()
        fun claim(made: AlarmIdea, sameClock: Boolean) =
            current.indices
                .firstOrNull {
                    it !in taken &&
                        current[it].title.equals(made.title, ignoreCase = true) &&
                        (!sameClock || current[it].clock == made.clock)
                }
                ?.also { taken += it }
        val unchanged = ideas.map { claim(it, sameClock = true) }
        val matched = ideas.mapIndexed { index, made -> unchanged[index] ?: claim(made, sameClock = false) }
        ideas =
            ideas.mapIndexed { index, made ->
                val before =
                    matched[index]?.let(current::get)
                        ?: current.getOrNull(index).takeIf { current.size == count && index !in taken }
                val changed = made.copy(leadSeconds = lead ?: before?.leadSeconds ?: shared)
                if (made.explicitTask || before?.explicitTask != true) changed
                else changed.copy(task = before.task, explicitTask = true)
            }
        val floating = reply.optJSONArray("bubbles") ?: JSONArray()
        // A service from before version 2 sends only alarms and a note.
        return AiDrafts(
            ideas,
            clean(reply.optString("note"), NOTE),
            (0 until minOf(floating.length(), BUBBLES)).mapNotNull { bubble(floating.optJSONObject(it)) },
            SavedList.entries.firstOrNull { it.name.lowercase(Locale.ROOT) == reply.optString("list") },
            runCatching { LocalDate.parse(reply.optString("day")) }.getOrNull(),
            Destination.entries.firstOrNull {
                it != Destination.ASSISTANT && it.name == reply.optString("open")
            },
        )
    }

    fun phrases(reply: JSONObject): List<String> = phrases(reply.optJSONArray("phrases")).take(3)

    /** One list for each of the [count] titles asked about, in the same order. */
    fun rings(reply: JSONObject, count: Int): List<List<String>> {
        val rows = reply.optJSONArray("rings")
        return List(count) { phrases(rows?.optJSONArray(it)) }
    }

    private fun phrases(rows: JSONArray?): List<String> =
        (0 until (rows?.length() ?: 0))
            .map { phrase(rows!!.optString(it)) }
            .filter { it.isNotEmpty() }
            .distinct()

    /** The "your day" line becomes the alarm's title on [date]. */
    fun wake(reply: JSONObject, date: LocalDate, usual: Task = Task.SIMPLE): AlarmIdea? {
        val clock = reply.optString("wake").takeIf(clockPattern::matches) ?: return null
        val line = clean(reply.optString("line"), 70).ifEmpty { return null }
        return AlarmIdea(line, clock, 0, usual, false, date.toEpochDay())
    }

    /** A wake-up time that has gone by would ring on another day instead. */
    fun passed(idea: AlarmIdea, now: ZonedDateTime) =
        !LocalDate.ofEpochDay(idea.scheduledDay)
            .atTime(LocalTime.parse(idea.clock))
            .atZone(now.zone)
            .isAfter(now)

    /** The day a wake-up suggestion is for. In the small hours that is still today. */
    fun planDay(now: ZonedDateTime): LocalDate =
        if (now.hour < 4) now.toLocalDate() else now.toLocalDate().plusDays(1)

    /**
     * Upcoming calendar events Alarmoment already shows, all of them or those on [date]. Group
     * and contact-birthday rows never leave the phone. A private calendar, or a title that may hold
     * a code, sends only its time.
     */
    fun events(
        alarms: List<Alarm>,
        sources: List<Source>,
        hidden: Set<String>,
        now: ZonedDateTime,
        date: LocalDate? = null,
    ): List<AiEvent> {
        val private = sources.filter { it.phraseStyle == PhraseStyle.PRIVATE }.map { it.id }.toSet()
        val after = now.toInstant().toEpochMilli()
        return alarms
            .asSequence()
            .filter {
                it.active &&
                    !it.manual &&
                    !it.shared &&
                    it.source != CONTACT_BIRTHDAYS &&
                    it.source !in hidden &&
                    it.start > after &&
                    (date == null || local(it.start, now.zone).toLocalDate() == date)
            }
            .sortedBy { it.start }
            .map {
                val untitled = it.source in private || TitleWords.mayHoldCode(it.title)
                AiEvent(if (untitled) "" else clean(it.title, 120), it.start)
            }
            .distinct()
            .take(if (date == null) 5 else 20)
            .toList()
    }

    private fun request(action: String, spanish: Boolean, tone: AiTone) =
        payload(
            "action" to action,
            "lang" to if (spanish) "es" else "en",
            "tone" to tone.name.lowercase(Locale.ROOT),
        )

    private fun draft(idea: AlarmIdea) =
        payload(
            "title" to clean(idea.title, 70),
            "time" to idea.clock,
            "days" to JSONArray((1..7).filter { idea.days and (1 shl (it - 1)) != 0 }),
            "date" to
                if (idea.days == 0 && idea.scheduledDay != 0L)
                    LocalDate.ofEpochDay(idea.scheduledDay).toString()
                else "",
            "task" to idea.task.name,
            "phrase" to idea.phrase,
        )

    private fun draft(rule: BubbleRule): JSONObject {
        val fixed = rule.frequency == BubbleFrequency.FIXED
        return payload(
            "text" to clean(rule.text, 80),
            "every" to if (fixed) rule.every else rule.minimum,
            "upTo" to if (fixed) 0 else rule.maximum,
            "from" to time.format(LocalTime.ofSecondOfDay(rule.from * 60L)),
            "until" to time.format(LocalTime.ofSecondOfDay(rule.until * 60L)),
        )
    }

    /** A reminder with the look every new one starts with. */
    private fun bubble(row: JSONObject?): BubbleRule? {
        fun minute(name: String) =
            row?.optString(name)?.takeIf(clockPattern::matches)?.let {
                LocalTime.parse(it).toSecondOfDay() / 60
            }
        val from = minute("from") ?: return null
        val until = minute("until") ?: return null
        val every = row!!.optInt("every")
        val upTo = row.optInt("upTo")
        val plain = newBubbleRule().copy(text = clean(row.optString("text"), 80), from = from, until = until)
        val rule =
            if (upTo > every)
                plain.copy(frequency = BubbleFrequency.RANDOM, minimum = every, maximum = upTo)
            else plain.copy(frequency = BubbleFrequency.FIXED, every = every)
        return rule.takeIf { it.valid }
    }

    private fun idea(row: JSONObject?, spanish: Boolean, usual: Task): AlarmIdea? {
        if (row == null) return null
        val clock = row.optString("time").takeIf(clockPattern::matches) ?: return null
        val title =
            clean(row.optString("title"), 70).ifEmpty { if (spanish) "Mi alarma" else "My alarm" }
        var days = 0
        val listed = row.optJSONArray("days")
        for (index in 0 until (listed?.length() ?: 0)) {
            val day = listed!!.optInt(index)
            if (day in 1..7) days = days or (1 shl (day - 1))
        }
        val date =
            row.optString("date")
                .takeIf { days == 0 && it.isNotEmpty() }
                ?.let { runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull() } ?: 0L
        val phrase = phrase(row.optString("phrase"))
        val asked = Task.entries.firstOrNull { it.name == row.optString("task") }
        return AlarmIdea(title, clock, days, asked ?: usual, asked != null, date, phrase = phrase)
    }

    private fun phrase(value: String) = TypedPhrase.custom(value).orEmpty()

    private fun local(millis: Long, zone: ZoneId) = Instant.ofEpochMilli(millis).atZone(zone)

    fun clean(value: String, size: Int): String {
        var text = control.replace(value, " ").trim()
        if (text.length > size) {
            text = text.substring(0, size)
            if (text.last().isHighSurrogate()) text = text.dropLast(1)
        }
        return text.trim()
    }
}
