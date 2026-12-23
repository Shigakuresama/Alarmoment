package app.bridgealarm

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** Raise it when the service writes phrases differently, so the ones already waiting are replaced. */
private const val EDITION = 2

/** AI phrases for one title. Each ring takes the next, so the answer is new every time. */
internal data class PhrasePool(
    val waiting: List<String> = emptyList(),
    /** Phrases that already rang, the oldest first. */
    val used: List<String> = emptyList(),
    val tone: AiTone = AiTone.GENTLE,
    /** The service is not asked about this title again before this time. */
    val rest: Long = 0,
    val touched: Long = 0,
    val edition: Int = EDITION,
) {
    /**
     * What the next ring asks for, on screen and when it rings. With nothing new left the oldest one
     * returns, never the one from the last ring. None while the AI would write them differently.
     */
    fun next(tone: AiTone) =
        if (fits(tone)) waiting.firstOrNull() ?: used.dropLast(1).firstOrNull() else null

    fun take(tone: AiTone, now: Long): PhrasePool {
        val phrase = next(tone) ?: return this
        return copy(
            waiting = waiting - phrase,
            used = (used - phrase + phrase).takeLast(24),
            touched = now,
        )
    }

    /** Whether the waiting phrases are what the AI would write today. */
    fun fits(tone: AiTone) = tone == this.tone && edition == EDITION

    /** Adds the service's answer. Phrases that no longer [fits] make room for it. */
    fun add(phrases: List<String>, tone: AiTone, now: Long): PhrasePool {
        val kept = if (fits(tone)) waiting else emptyList()
        val rang = if (edition == EDITION) used else emptyList()
        val seen = (kept + rang).mapTo(mutableSetOf()) { it.lowercase() }
        val fresh = phrases.filter { seen.add(it.lowercase()) }
        return copy(
            waiting = kept + fresh,
            used = rang,
            tone = tone,
            rest = now + if (fresh.isEmpty()) DAY else HOUR,
            touched = now,
            edition = EDITION,
        )
    }

    /** Puts the phrase a person saw on an AI draft before the others. */
    fun lead(phrase: String, tone: AiTone, now: Long): PhrasePool {
        val kept = if (fits(tone)) waiting - phrase else emptyList()
        // Nothing was asked for in this tone yet, so the next request doesn't have to wait.
        val rest = if (fits(tone)) rest else 0
        return copy(
            waiting = listOf(phrase) + kept,
            tone = tone,
            rest = rest,
            touched = now,
            edition = EDITION,
        )
    }

    fun encode() =
        payload(
                "waiting" to JSONArray(waiting),
                "used" to JSONArray(used),
                "tone" to tone.name,
                "rest" to rest,
                "touched" to touched,
                "edition" to edition,
            )
            .toString()

    companion object {
        fun read(saved: String?): PhrasePool =
            runCatching {
                    val row = JSONObject(checkNotNull(saved))
                    fun phrases(name: String) =
                        row.getJSONArray(name).let { list -> List(list.length(), list::getString) }
                    PhrasePool(
                        phrases("waiting"),
                        phrases("used"),
                        AiTone.valueOf(row.getString("tone")),
                        row.getLong("rest"),
                        row.getLong("touched"),
                        row.optInt("edition"),
                    )
                }
                .getOrDefault(PhrasePool())
    }
}

/** Automatic requests leave most of the day's allowance for the ones a person makes. */
internal data class AskLimit(val day: Long = 0, val sent: Int = 0, val until: Long = 0) {
    fun allows(now: Long) = now >= until && (now / DAY != day || sent < 20)

    fun sent(now: Long) = copy(day = now / DAY, sent = if (now / DAY == day) sent + 1 else 1)

    fun failed(issue: String, now: Long) =
        copy(
            until =
                when (issue) {
                    "offline" -> now + 60_000
                    // The service counts days in UTC.
                    "ai_limit" -> (now / DAY + 1) * DAY
                    else -> now + HOUR / 2
                },
        )

    /** The service works again, so the coming alarms needn't wait. */
    fun answered() = copy(until = 0)

    fun encode() = "$day,$sent,$until"

    companion object {
        fun read(saved: String?): AskLimit {
            val parts = saved.orEmpty().split(',').mapNotNull(String::toLongOrNull)
            return if (parts.size == 3) AskLimit(parts[0], parts[1].toInt(), parts[2]) else AskLimit()
        }
    }
}

/** The title this alarm's phrase is written from, or null when its phrase comes from elsewhere. */
internal fun Alarm.smartTitle(rule: Source?): String? =
    when {
        shared || soundTest || source == CONTACT_BIRTHDAYS || !task.canAskForText -> null
        manual -> title.takeIf { phraseMode == ManualPhrase.SMART }
        rule?.id != source || rule.phraseStyle != PhraseStyle.SMART -> null
        else -> rule.promptTitle(title)
    }?.trim()?.ifEmpty { null }

internal data class PhraseNeed(
    val key: String,
    val topic: String,
    val count: Int,
    val avoid: List<String>,
)

/** A title whose phrase someone is looking at, and the calendar it is on. */
internal data class Wanted(val title: String, val calendar: String = "")

/** What to ask the AI for, so the alarms of the next days have a new phrase waiting. */
internal object PhraseNeeds {
    private const val REPEATING = 8
    // Enough for one ring and a few snoozes, so the examples of an event are also its phrases.
    private const val ONCE = 3
    private val longNumber = Regex("""\s*\S*\p{N}(?:[ .()\-]*\p{N}){3,}\S*\s*""")

    // Six or more letters and digits that take turns, such as the code of a booking or a door.
    // Amounts such as "1h30min" and "3x12kg" don't count.
    private const val UNITS =
        "hrs?|h|mins?|mi|mcg|mg|ml|mm|m|seg|s|reps?|km|kg|k|lbs?|l|cm|oz|am|pm|g|x"
    private val mixed =
        Regex(
            """(?i)\s*(?<![\p{L}\p{N}])(?!(?:[0-9]++(?:$UNITS)?+)++(?![\p{L}\p{N}]))""" +
                """(?=[a-z]+[0-9]+[a-z]|[0-9]+[a-z]+[0-9])[a-z0-9]{6,}(?![\p{L}\p{N}])\s*""",
        )

    // In any alphabet, such as "ejemplo.中国". Not in TitleWords, where a wrong guess such as
    // "Sr.Pérez" would take away the phrase someone chose to type.
    private val link = Regex("""\s*\S*[^\s.。．｡][.。．｡][\p{L}\p{M}]{2,}\S*\s*""")

    /** The saved name of a title's phrases. It doesn't reveal the title. */
    fun key(title: String, spanish: Boolean) = digest((if (spanish) "es|" else "en|") + title.trim())

    /**
     * What the AI may read, or null for nothing. A title that may hold a code stays on the phone.
     * So do links, long numbers and which doctor an appointment is with.
     */
    fun topic(title: String, calendar: String, spanish: Boolean): String? {
        // Check the very text that would be sent.
        val plain = TitleWords.visible(title)
        return when {
            title == "Alarmoment" -> if (spanish) "Empezar el día" else "Start the day"
            CalendarPhrases.forAppointments(calendar) ||
                Appointments.isMedical(TitleWords.clean(plain).map(TitleWords::fold)) ->
                if (spanish) "Cita" else "Appointment"
            TitleWords.mayHoldCode(plain) -> ""
            else -> {
                val rest = plain.replace(link, " ")
                val text = TitleWords.literal(rest) ?: TitleWords.clean(rest).joinToString(" ")
                AiAssist.clean(text.replace(longNumber, " ").replace(mixed, " "), 70)
            }
        }.ifEmpty { null }
    }

    /** For the titles on screen, however far away they ring. */
    fun look(
        wanted: List<Wanted>,
        tone: AiTone,
        spanish: Boolean,
        now: Long,
        pool: (String) -> PhrasePool,
    ): List<PhraseNeed> =
        wanted
            .distinctBy { it.title.trim() }
            .mapNotNull { need(it.title, it.calendar, ONCE, 1, tone, spanish, now, pool) }
            .take(10)

    fun find(
        view: ViewData,
        tone: AiTone,
        spanish: Boolean,
        now: Long,
        pool: (String) -> PhrasePool,
    ): List<PhraseNeed> {
        val rules = view.sources.associateBy { it.id }
        val calendars = view.choices.associate { it.id to it.name }
        return view.alarms
            .filter { it.active && it.fire <= now + 3 * DAY }
            .sortedBy { it.fire }
            .mapNotNull { alarm -> alarm.smartTitle(rules[alarm.source])?.let { it to alarm } }
            .groupBy({ it.first }, { it.second })
            .mapNotNull { (title, alarms) ->
                val full =
                    if (alarms.any { it.repeats }) REPEATING
                    else minOf(REPEATING, alarms.size - 1 + ONCE)
                val calendar = calendars[alarms.first().source].orEmpty()
                need(title, calendar, full, (full + 1) / 2, tone, spanish, now, pool)
            }
            .take(10)
    }

    /** Enough for [full] waiting phrases, or null while [least] are there or none can be asked for. */
    private fun need(
        title: String,
        calendar: String,
        full: Int,
        least: Int,
        tone: AiTone,
        spanish: Boolean,
        now: Long,
        pool: (String) -> PhrasePool,
    ): PhraseNeed? {
        val key = key(title, spanish)
        val saved = pool(key)
        val fits = saved.fits(tone)
        val ready = if (fits) saved.waiting else emptyList()
        if (fits && now < saved.rest || ready.size >= least) return null
        val topic = topic(title, calendar, spanish) ?: return null
        return PhraseNeed(key, topic, full - ready.size, (saved.used + ready).takeLast(20))
    }
}

/**
 * A new AI phrase for every ring. Phrases are written ahead and wait on this phone, so an alarm
 * never waits for the network: with none waiting it uses an earlier one, or the phone's own.
 */
internal class RingPhrases(private val app: Context, device: Context) {
    private val prefs = device.getSharedPreferences("ring_phrases", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val finished = mutableListOf<() -> Unit>()
    private var asking = false
    // After the AI declines a list, each title goes on its own so one can't hold back the rest.
    private var apart = false

    // Changes when everything is forgotten, so an answer to an earlier request isn't kept.
    @Volatile private var round = 0

    // By the part of the screen that shows them. Several cards can be open at once.
    private val wanted = mutableMapOf<Any, List<Wanted>>()

    /** Changes with every phrase added, used or cleared, for the screens that show the next one. */
    val revision = MutableStateFlow(0)

    /** Phrases for the titles on screen are on their way. */
    val writing = MutableStateFlow(false)

    /** Why the titles on screen got none, as [aiIssue] knows it. Empty while nothing went wrong. */
    val issue = MutableStateFlow("")

    fun pool(key: String) = PhrasePool.read(prefs.getString(key, null))

    /** The phrase [alarm] is asking for right now, if it is one of these. */
    fun current(alarm: Alarm): String? = prefs.getString(RINGING + alarm.id, null)

    /** Gives the ring that starts now its own phrase. No [key] means it asks for the alarm's own. */
    @Synchronized
    fun ring(alarm: Alarm, key: String?, now: Long) {
        val tone = app.engine().aiTone
        val pool = key?.let(::pool)
        val phrase = pool?.next(tone)
        if (phrase == null && RINGING + alarm.id !in prefs) return
        prefs.edit {
            if (phrase == null) remove(RINGING + alarm.id)
            else {
                putString(RINGING + alarm.id, phrase)
                putString(key, pool.take(tone, now).encode())
            }
        }
        revision.update { it + 1 }
    }

    fun lead(key: String, phrase: String) =
        change(key) { it.lead(phrase, app.engine().aiTone, System.currentTimeMillis()) }

    @Synchronized
    private fun change(key: String, edit: (PhrasePool) -> PhrasePool) {
        prefs.edit { putString(key, edit(pool(key)).encode()) }
        revision.update { it + 1 }
    }

    /** Forgets every phrase except those on alarms that are ringing now. */
    @Synchronized
    fun clear() {
        round++
        drop { it.length == KEY }
        revision.update { it + 1 }
    }

    /** Forgets the phrases of rings that are over. Runs where [ring] does, so it can't miss a new one. */
    @Synchronized
    fun finish(ringing: List<Alarm>) {
        val kept = ringing.map { RINGING + it.id }
        drop { it.startsWith(RINGING) && it !in kept }
    }

    /** Drops the phrases of titles that no alarm has used for a while. */
    @Synchronized
    private fun tidy(now: Long) = drop { it.length == KEY && now - pool(it).touched > 45 * DAY }

    private fun drop(old: (String) -> Boolean) {
        val keys = prefs.all.keys.filter(old)
        if (keys.isNotEmpty()) prefs.edit { keys.forEach(::remove) }
    }

    /** The switch, the tone or the account changed. */
    fun settle(on: Boolean) {
        if (!on) return clear()
        revision.update { it + 1 }
        topUp()
    }

    /** Asks for what the coming rings need, then runs [done]. Alarms ring the same if it fails. */
    fun topUp(done: () -> Unit = {}) {
        main.post {
            finished += done
            if (!asking) ask()
        }
    }

    /** Asks for the phrases of the [titles] that [place] shows. Call it on the main thread. */
    fun look(place: Any, titles: List<Wanted>) {
        wanted[place] = titles
        issue.value = ""
        if (asking) writing.value = looked(System.currentTimeMillis()).isNotEmpty() else ask()
    }

    /** [place] is no longer on screen. An answer on its way is still kept. */
    fun leave(place: Any) {
        wanted -= place
    }

    private val able: Boolean
        get() {
            val view = app.engine().data.value
            return app.engine().newPhrases && view.ready && view.ringing.isEmpty() && app.unlocked()
        }

    private fun looked(now: Long): List<PhraseNeed> =
        if (!able || wanted.isEmpty()) emptyList()
        else
            PhraseNeeds.look(
                wanted.values.flatten(),
                app.engine().aiTone,
                BridgeLanguage.spanish,
                now,
                ::pool,
            )

    private fun ask() {
        val engine = app.engine()
        val now = System.currentTimeMillis()
        val tone = engine.aiTone
        val spanish = BridgeLanguage.spanish
        // What a person is looking at goes first, and is not one of the automatic requests.
        val seen = looked(now)
        writing.value = seen.isNotEmpty()
        val limit = AskLimit.read(prefs.getString(LIMIT, null))
        val needs =
            seen.ifEmpty {
                if (able && limit.allows(now))
                    PhraseNeeds.find(engine.data.value, tone, spanish, now, ::pool)
                else emptyList()
            }
        if (needs.isEmpty()) {
            apart = false
            val callbacks = finished.toList()
            finished.clear()
            callbacks.forEach { it() }
            return
        }
        val batch = if (apart) needs.take(1) else needs
        asking = true
        tidy(now)
        val sentIn = round
        val spent = if (seen.isEmpty()) limit.sent(now) else limit
        prefs.edit { putString(LIMIT, spent.encode()) }
        app.groups().suggest(AiAssist.ringsRequest(batch, spanish, tone)) { reply, issue ->
            asking = false
            val time = System.currentTimeMillis()
            when {
                // Turned off, or another account, while the answer was on its way.
                !engine.newPhrases || sentIn != round -> Unit
                reply != null -> {
                    prefs.edit { putString(LIMIT, spent.answered().encode()) }
                    AiAssist.rings(reply, batch.size).forEachIndexed { index, phrases ->
                        change(batch[index].key) { it.add(phrases, tone, time) }
                    }
                }
                issue == "ai_declined" && batch.size > 1 -> apart = true
                issue == "ai_declined" ->
                    change(batch.single().key) { it.add(emptyList(), tone, time) }
                else -> {
                    prefs.edit { putString(LIMIT, spent.failed(issue, time).encode()) }
                    if (seen.isNotEmpty()) {
                        // Only the person asks again.
                        wanted.clear()
                        this.issue.value = issue
                    }
                }
            }
            ask()
        }
    }

    private companion object {
        const val RINGING = "ring:"
        const val LIMIT = "limit"
        /** Only phrase pools have names this long. */
        const val KEY = 64
    }
}
