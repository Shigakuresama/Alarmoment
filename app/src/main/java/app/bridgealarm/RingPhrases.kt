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

/** AI phrases for one title. Each ring takes the next, so the answer is new every time. */
internal data class PhrasePool(
    val waiting: List<String> = emptyList(),
    /** Phrases that already rang, the oldest first. */
    val used: List<String> = emptyList(),
    val tone: AiTone = AiTone.GENTLE,
    /** The service is not asked about this title again before this time. */
    val rest: Long = 0,
    val touched: Long = 0,
) {
    /** With nothing new left the oldest one returns, never the one from the last ring. */
    val next
        get() = waiting.firstOrNull() ?: used.dropLast(1).firstOrNull()

    fun take(now: Long): PhrasePool {
        val phrase = next ?: return this
        return copy(
            waiting = waiting - phrase,
            used = (used - phrase + phrase).takeLast(24),
            touched = now,
        )
    }

    /** Adds the service's answer. Phrases in another tone make room for it. */
    fun add(phrases: List<String>, tone: AiTone, now: Long): PhrasePool {
        val kept = if (tone == this.tone) waiting else emptyList()
        val seen = (kept + used).mapTo(mutableSetOf()) { it.lowercase() }
        val fresh = phrases.filter { seen.add(it.lowercase()) }
        return copy(
            waiting = kept + fresh,
            tone = tone,
            rest = now + if (fresh.isEmpty()) DAY else HOUR,
            touched = now,
        )
    }

    /** Puts the phrase a person saw on an AI draft before the others. */
    fun lead(phrase: String, now: Long) =
        copy(waiting = listOf(phrase) + (waiting - phrase), touched = now)

    fun encode() =
        payload(
                "waiting" to JSONArray(waiting),
                "used" to JSONArray(used),
                "tone" to tone.name,
                "rest" to rest,
                "touched" to touched,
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

    fun encode() = "$day,$sent,$until"

    companion object {
        fun read(saved: String?): AskLimit {
            val parts = saved.orEmpty().split(',').mapNotNull(String::toLongOrNull)
            return if (parts.size == 3) AskLimit(parts[0], parts[1].toInt(), parts[2]) else AskLimit()
        }
    }
}

/** The title this alarm's smart phrase is about, or null when its phrase is not a smart one. */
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

/** What to ask the AI for, so the alarms of the next days have a new phrase waiting. */
internal object PhraseNeeds {
    private const val REPEATING = 8
    private val invisible = Regex("""\p{Cf}""")
    private val longNumber = Regex("""\s*\S*\p{N}(?:[ .()\-]*\p{N}){3,}\S*\s*""")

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
        // Check the very text that would be sent. A hidden character could split a word in two.
        val plain = title.replace(invisible, "")
        return when {
            title == "Alarmoment" -> if (spanish) "Empezar el día" else "Start the day"
            CalendarPhrases.forAppointments(calendar) ||
                Appointments.isMedical(TitleWords.clean(plain).map(TitleWords::fold)) ->
                if (spanish) "Cita" else "Appointment"
            TitleWords.mayHoldCode(plain) -> ""
            else -> {
                val rest = plain.replace(link, " ")
                val text = TitleWords.literal(rest) ?: TitleWords.clean(rest).joinToString(" ")
                AiAssist.clean(text.replace(longNumber, " "), 70)
            }
        }.ifEmpty { null }
    }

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
                val key = key(title, spanish)
                val saved = pool(key)
                val sameTone = saved.tone == tone
                val ready = if (sameTone) saved.waiting else emptyList()
                // A one-time alarm rings once, plus a few snoozes.
                val full =
                    if (alarms.any { it.repeats }) REPEATING else minOf(REPEATING, alarms.size + 2)
                if (sameTone && now < saved.rest || ready.size * 2 >= full) return@mapNotNull null
                val topic =
                    topic(title, calendars[alarms.first().source].orEmpty(), spanish)
                        ?: return@mapNotNull null
                PhraseNeed(key, topic, full - ready.size, (saved.used + ready).takeLast(20))
            }
            .take(10)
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

    /** Changes with every phrase added, used or cleared, for the screens that show the next one. */
    val revision = MutableStateFlow(0)

    fun pool(key: String) = PhrasePool.read(prefs.getString(key, null))

    /** The phrase [alarm] is asking for right now, if it is one of these. */
    fun current(alarm: Alarm): String? = prefs.getString(RINGING + alarm.id, null)

    /** Gives the ring that starts now its own phrase. No [key] means it asks for the alarm's own. */
    @Synchronized
    fun ring(alarm: Alarm, key: String?, now: Long) {
        val pool = key?.let(::pool)
        val phrase = pool?.next
        if (phrase == null && RINGING + alarm.id !in prefs) return
        prefs.edit {
            if (phrase == null) remove(RINGING + alarm.id)
            else {
                putString(RINGING + alarm.id, phrase)
                putString(key, pool.take(now).encode())
            }
        }
        revision.update { it + 1 }
    }

    fun lead(key: String, phrase: String) = change(key) { it.lead(phrase, System.currentTimeMillis()) }

    @Synchronized
    private fun change(key: String, edit: (PhrasePool) -> PhrasePool) {
        prefs.edit { putString(key, edit(pool(key)).encode()) }
        revision.update { it + 1 }
    }

    /** Forgets every phrase except those on alarms that are ringing now. */
    @Synchronized
    fun clear() {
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

    private fun ask() {
        val engine = app.engine()
        val view = engine.data.value
        val now = System.currentTimeMillis()
        val tone = engine.aiTone
        val spanish = BridgeLanguage.spanish
        val limit = AskLimit.read(prefs.getString(LIMIT, null))
        val ready =
            engine.newPhrases && view.ready && view.ringing.isEmpty() && app.unlocked() && limit.allows(now)
        val needs = if (ready) PhraseNeeds.find(view, tone, spanish, now, ::pool) else emptyList()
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
        prefs.edit { putString(LIMIT, limit.sent(now).encode()) }
        app.groups().suggest(AiAssist.ringsRequest(batch, spanish, tone)) { reply, issue ->
            asking = false
            val time = System.currentTimeMillis()
            when {
                // Turned off while the answer was on its way.
                !engine.newPhrases -> Unit
                reply != null ->
                    AiAssist.rings(reply, batch.size).forEachIndexed { index, phrases ->
                        change(batch[index].key) { it.add(phrases, tone, time) }
                    }
                issue == "ai_declined" && batch.size > 1 -> apart = true
                issue == "ai_declined" ->
                    change(batch.single().key) { it.add(emptyList(), tone, time) }
                else ->
                    prefs.edit {
                        putString(LIMIT, limit.sent(now).failed(issue, time).encode())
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
