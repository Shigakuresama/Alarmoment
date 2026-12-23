package app.bridgealarm

import androidx.room.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.*

enum class Feature {
    AD_FREE,
    PROFILE,
    SMART_PHRASES,
}

enum class Access {
    FREE,
    PENDING,
    VERIFIED,
    TEST,
}

object Policy {
    fun allows(access: Access, feature: Feature): Boolean =
        when (feature) {
            Feature.AD_FREE,
            Feature.PROFILE,
            Feature.SMART_PHRASES ->
                access == Access.VERIFIED || (BuildConfig.PRO_PREVIEW && access == Access.TEST)
        }

    fun canUsePhrase(access: Access, style: PhraseStyle, existing: Source?): Boolean =
        when (style) {
            PhraseStyle.EVENT_TITLE,
            PhraseStyle.CALENDAR_NAME,
            PhraseStyle.CALENDAR,
            PhraseStyle.PRIVATE -> true
            PhraseStyle.SMART ->
                existing?.phraseStyle == style || allows(access, Feature.SMART_PHRASES)
            PhraseStyle.CUSTOM -> existing?.phraseStyle == style || allows(access, Feature.PROFILE)
        }

    /** Only the rule being saved matters. Other calendars never consume an entitlement. */
    fun canConfigure(access: Access, source: Source, existing: Source?): Boolean {
        if (source.id.isBlank() || !PrefixRule.valid(source.prefix)) return false
        if (existing != null && existing.id != source.id) return false
        if (!canUsePhrase(access, source.phraseStyle, existing)) return false
        if (source.phraseStyle != PhraseStyle.CUSTOM) return true
        val untouched =
            existing?.phraseStyle == PhraseStyle.CUSTOM &&
                existing.customPhrase == source.customPhrase
        if (untouched) return source.customPhrase.isNotBlank()
        return allows(access, Feature.PROFILE) && TypedPhrase.custom(source.customPhrase) != null
    }
}

enum class Task {
    PHRASE,
    CODE,
    MATH,
    RANDOM,
    COMBO,
    PHOTO,
    QR,
    MEMORY,
    SIMPLE;

    val isChallenge get() = this != SIMPLE
    val eligibleForRandom get() = this in basics
    val allowedWithStrictLock get() = isChallenge
    val supportsMathFallback get() = this in listOf(PHOTO, QR, MEMORY)
    val requiresKeyboard get() = this in basics || this == COMBO

    companion object {
        val basics = listOf(PHRASE, CODE, MATH)
    }

    fun stages() =
        when (this) {
            COMBO -> listOf(CODE, MATH)
            RANDOM -> listOf(basics.random())
            else -> listOf(this)
        }
}

data class Puzzle(val question: String, val answer: String, val phrase: Boolean = true) {
    fun matches(input: String): Boolean =
        answer.isNotBlank() &&
            if (phrase) TypedPhrase.text(input) == TypedPhrase.text(answer)
            else input.trim() == answer
}

/** Compare canonical graphemes but return the original EditText UTF-16 cursor position. */
internal fun firstDifference(input: String, expected: String): Int {
    val offset = input.length - input.trimStart().length
    val typed = input.trim()
    val target = TypedPhrase.text(expected)
    val iterator = java.text.BreakIterator.getCharacterInstance().apply { setText(typed) }
    var start = iterator.first()
    var matched = 0
    while (true) {
        val end = iterator.next()
        if (end == java.text.BreakIterator.DONE) return offset + start
        val cluster = TypedPhrase.cluster(typed.substring(start, end))
        if (!target.startsWith(cluster, matched)) return offset + start
        matched += cluster.length
        start = end
    }
}

fun interface Generator {
    fun create(): Puzzle
}

object Challenges {
    private val rng = SecureRandom()

    fun create(kind: Task, phrase: String): Puzzle =
        when (kind) {
            Task.SIMPLE,
            Task.COMBO,
            Task.RANDOM,
            Task.PHOTO,
            Task.QR,
            Task.MEMORY -> error("Only text stages have a keyboard puzzle")
            Task.PHRASE ->
                Generator {
                    val text = TypedPhrase.prompt(phrase)
                    Puzzle(text, text)
                }
            Task.CODE ->
                Generator {
                    val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
                    val code = (1..6).map { chars[rng.nextInt(chars.length)] }.joinToString("")
                    Puzzle(code, code, phrase = false)
                }
            Task.MATH ->
                Generator {
                    val a = 2 + rng.nextInt(8)
                    val b = 2 + rng.nextInt(8)
                    val c = 16 + rng.nextInt(59)
                    when (rng.nextInt(4)) {
                        0 -> Puzzle("$c + $b", (c + b).toString(), phrase = false)
                        1 -> Puzzle("$c − $a", (c - a).toString(), phrase = false)
                        2 -> Puzzle("$a × $b", (a * b).toString(), phrase = false)
                        else -> Puzzle("${a * b} ÷ $b", a.toString(), phrase = false)
                    }
                }
        }.create()
}

enum class Mode {
    TIMED,
    PREFIX,
    SELECT,
}

enum class State {
    DETECTED,
    QUEUED,
    ARMED,
    ERROR,
    RINGING,
    DONE,
    SKIP,
    MISSED,
    CANCELLED,
    PAUSED,
}

@Entity
data class Source(
    @PrimaryKey val id: String,
    val mode: Mode,
    @ColumnInfo(name = "lead") val leadSeconds: Int,
    val task: Task,
    @ColumnInfo(defaultValue = "'CALENDAR'") val phraseStyle: PhraseStyle = PhraseStyle.CALENDAR,
    @ColumnInfo(defaultValue = "''") val customPhrase: String = "",
    @ColumnInfo(defaultValue = "''") val sound: String = "",
    val prefix: String? = null,
    // Local minutes from midnight. Existing calendars ignore all-day events.
    @ColumnInfo(defaultValue = "-1") val allDayMinutes: Int = -1,
    @ColumnInfo(defaultValue = "''") val after: String = "",
)

/** Why a calendar on this phone can or can't be read, without naming it. */
enum class CalendarSyncState {
    SYNCED,
    SYNC_OFF,
    /** Several synced copies share one identity and none is clearly the current one. */
    AMBIGUOUS_COPIES,
}

enum class AccountTypeBucket {
    GOOGLE,
    LOCAL,
    OTHER,
}

data class CalendarChoice(
    val id: String,
    val local: Long,
    val name: String,
    val account: String,
    val sync: Boolean,
    val primary: Boolean,
    val visible: Boolean = true,
    val deviceOnly: Boolean = false,
    val syncState: CalendarSyncState =
        if (sync) CalendarSyncState.SYNCED else CalendarSyncState.SYNC_OFF,
    /** Other rows on this phone with the same identity. */
    val duplicateCopies: Int = 0,
    val accountTypeBucket: AccountTypeBucket =
        if (deviceOnly) AccountTypeBucket.OTHER else AccountTypeBucket.GOOGLE,
    /** Judged from the calendar's own name, never from the titles of its events. */
    val birthdays: Boolean = false,
    val calendarColor: Int? = null,
)

@Entity(indices = [Index("fire")])
data class Alarm(
    @PrimaryKey val id: String,
    val title: String,
    val start: Long,
    val task: Task,
    val source: String = "",
    val event: String = "",
    val slot: Long = 0,
    @ColumnInfo(name = "lead") val leadSeconds: Int = 0,
    val fire: Long = start - leadSeconds * 1_000L,
    val state: State = State.DETECTED,
    val custom: Boolean = false,
    val daily: Boolean = false,
    val clock: String = "",
    val detected: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val armed: Long = 0,
    val phrase: String = "I am awake",
    @ColumnInfo(defaultValue = "''") val series: String = "",
    @ColumnInfo(defaultValue = "0") val missingSince: Long = 0,
    @ColumnInfo(defaultValue = "0") val rowId: Long = 0,
    @ColumnInfo(defaultValue = "0") val snoozes: Int = 0,
    @ColumnInfo(defaultValue = "0") val days: Int = 0,
    @ColumnInfo(defaultValue = "''") val transfer: String = "",
    @ColumnInfo(defaultValue = "''") val sound: String = "",
    @ColumnInfo(defaultValue = "0") val skippedDay: Long = 0,
    @ColumnInfo(defaultValue = "'FIXED'") val phraseMode: ManualPhrase = ManualPhrase.FIXED,
    // Epoch day for an explicitly dated one-off. Zero keeps the original next-available-time rule.
    @ColumnInfo(defaultValue = "0") val scheduledDay: Long = 0,
    // Calendar categories live on the source. Only personal alarms carry their own category.
    @ColumnInfo(defaultValue = "''") val categoryId: String = "",
    @ColumnInfo(defaultValue = "0") val completedAt: Long = 0,
    // Epoch day. A repeating personal alarm rings again from this local date. Zero = not paused.
    @ColumnInfo(defaultValue = "0") val pausedUntil: Long = 0,
    // After the challenge is cleared, ask "Still awake?" 5 minutes later and ring again if ignored.
    @ColumnInfo(defaultValue = "0") val awakeCheck: Boolean = false,
    // Minutes before the alarm when edits stop. Zero = never, negative = from saving until it rings.
    @ColumnInfo(defaultValue = "0") val lockEditsMinutes: Int = 0,
    // While it rings, only the challenge (or the accountability flow) can stop it.
    @ColumnInfo(defaultValue = "0") val strictAccountability: Boolean = false,
    @ColumnInfo(defaultValue = "0") val anchor: Long = 0,
    @ColumnInfo(defaultValue = "0") val hours: Int = 0,
    @ColumnInfo(defaultValue = "0") val endDay: Long = 0,
    @ColumnInfo(defaultValue = "0") val ticks: Int = 0,
    @ColumnInfo(defaultValue = "0") val spanEnd: Long = 0,
    @ColumnInfo(defaultValue = "0") val followSpan: Boolean = false,
    @ColumnInfo(defaultValue = "0") val bypassQuiet: Boolean = false,
    @ColumnInfo(defaultValue = "0") val skipFire: Long = 0,
    @ColumnInfo(defaultValue = "-1") val pickedMinute: Int = -1,
    @ColumnInfo(defaultValue = "0") val stopped: Boolean = false,
    @ColumnInfo(defaultValue = "''") val after: String = "",
) {
    val active
        get() = state in setOf(State.DETECTED, State.QUEUED, State.ARMED, State.ERROR)

    val manual
        get() = source.isEmpty()

    val shared
        get() = source.startsWith("group:") || friend

    val friend
        get() = source.startsWith("check:")
}

fun digest(s: String): String {
    val hex = "0123456789abcdef"
    val bytes = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
    return buildString(64) {
        for (b in bytes) {
            append(hex[(b.toInt() and 255) shr 4])
            append(hex[b.toInt() and 15])
        }
    }
}

fun nextDayTime(clock: String, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val t = LocalTime.parse(clock)
    val candidate = today.atTime(t).atZone(zone).toInstant().toEpochMilli()
    return if (candidate > now) candidate
    else today.plusDays(1).atTime(t).atZone(zone).toInstant().toEpochMilli()
}

data class Occurrence(
    val event: String,
    val slot: Long,
    val title: String,
    val start: Long,
    val excluded: Boolean = false,
    val series: String = "",
    val rowId: Long = 0,
    val missing: Boolean = false,
    val transfer: String = "",
    val allDay: Boolean = false,
    val declined: Boolean = false,
    val cancelled: Boolean = false,
    val spanEnd: Long = 0,
)

object Rules {
    fun accepts(mode: Mode, title: String, prefix: String? = null) =
        mode == Mode.TIMED || (mode == Mode.PREFIX && PrefixRule.matches(title, prefix))

    fun merge(src: Source, item: Occurrence, old: Alarm?, now: Long, phrase: String): Alarm? {
        if (old?.state == State.RINGING) return old
        if (old?.stopped == true) return old.copy(title = item.title, missingSince = 0)
        if (item.missing) {
            if (old != null && old.pickedMinute >= 0 && old.start > now + 45L * 86400000)
                return old.copy(missingSince = 0)
            if (old == null) return null
            return if (old.missingSince == 0L || now < old.missingSince)
                old.copy(missingSince = now)
            else if (now - old.missingSince >= 5000)
                old.copy(state = State.CANCELLED, missingSince = 0)
            else old
        }
        if (item.excluded || item.cancelled || item.declined)
            return old?.copy(state = State.CANCELLED, missingSince = 0)
        if (old != null && old.repeats && !old.manual) {
            val span = item.spanEnd.takeIf { it != 0L } ?: old.spanEnd
            val revised = old.copy(title = item.title, phrase = phrase, anchor = item.start,
                event = item.event, rowId = item.rowId, series = item.series,
                transfer = item.transfer, missingSince = 0, spanEnd = span, sound = src.sound, after = src.after)
            if (old.state == State.SKIP || old.anchor == item.start &&
                (!old.followSpan || old.spanEnd == span) && old.state != State.CANCELLED) return revised
            return revised.project(now)
        }
        if (old != null && old.snoozes > 0 && old.start == item.start && old.active) {
            val refresh =
                when (src.phraseStyle) {
                    PhraseStyle.EVENT_TITLE,
                    PhraseStyle.CALENDAR_NAME,
                    PhraseStyle.PRIVATE -> true
                    PhraseStyle.SMART ->
                        old.phrase == CalendarPhrases.neutral(false) ||
                            old.phrase == CalendarPhrases.neutral(true)
                    else -> false
                }
            return old.copy(
                title = item.title,
                after = src.after,
                // Keep the snooze time, refresh literal names and retry unavailable suggestions.
                phrase = if (refresh) phrase else old.phrase,
                missingSince = 0,
                series = item.series,
                event = item.event,
                rowId = item.rowId,
                transfer = item.transfer,
            )
        }
        if (src.mode == Mode.PREFIX && !src.acceptsTitle(item.title) && old?.custom != true) {
            if (old?.state == State.DONE && old.start == item.start) return old
            return old?.copy(state = State.CANCELLED)
        }
        val useRule = old?.custom == true
        val leadSeconds = if (useRule) old.leadSeconds else src.leadSeconds
        val task = if (useRule) old.task else src.task
        val at = CalendarTiming.alertAt(item.start, leadSeconds, now, old)
        val same = old?.fire == at && old.start == item.start
        val state =
            when {
                old?.state == State.SKIP && old.custom -> State.SKIP
                old?.state == State.DONE && old.start == item.start -> State.DONE
                src.mode == Mode.SELECT && !useRule -> State.SKIP
                same && old.state != State.CANCELLED && old.state != State.SKIP -> old.state
                at <= now -> State.MISSED
                else -> State.DETECTED
            }
        return Alarm(
            old?.id ?: digest(src.id + ":" + item.event + ":" + item.slot),
            item.title,
            item.start,
            task,
            src.id,
            item.event,
            item.slot,
            leadSeconds,
            at,
            state,
            useRule,
            spanEnd = item.spanEnd,
            pickedMinute = old?.pickedMinute ?: -1,
            detected = if (same && (old.active || state != State.DETECTED)) old.detected else now,
            armed = if (same && old.active) old.armed else 0,
            phrase = phrase,
            sound = src.sound,
            after = src.after,
            series = item.series,
            rowId = item.rowId,
            transfer = item.transfer,
        )
    }
}
