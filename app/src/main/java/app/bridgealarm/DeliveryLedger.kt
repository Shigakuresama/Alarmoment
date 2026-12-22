package app.bridgealarm

import android.content.Context
import android.util.AtomicFile
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * One occurrence Android confirmed. Only opaque values: never a title, phrase, sound or account.
 * What went wrong follows from the fields, see [problem].
 */
internal data class DeliveryRecord(
    val alarmId: String,
    val fire: Long,
    val armedAt: Long = 0L,
    val armedElapsed: Long = 0L,
    val bootCount: Int = 0,
    val firedAt: Long = 0L,
    val audioFailed: Boolean = false,
    val backupAlertPosted: Boolean = false,
    val displayOutcome: String = "",
    val dismissed: Boolean = false,
) {
    fun same(id: String, at: Long) = alarmId == id && fire == at

    val problem: DeliveryProblem?
        get() =
            when {
                firedAt == 0L -> DeliveryProblem.NOT_CONFIRMED
                audioFailed -> DeliveryProblem.AUDIO
                displayOutcome == AlarmDisplay.Outcome.BLOCKED.name -> DeliveryProblem.DISPLAY
                else -> null
            }
}

internal enum class DeliveryProblem {
    NOT_CONFIRMED,
    AUDIO,
    DISPLAY,
}

/** Wall clock, time since boot and boot number, read together. */
internal data class DeliveryClock(val now: Long, val elapsed: Long, val boot: Int)

/** The rules, without Android or storage. */
internal data class LedgerState(
    val active: List<DeliveryRecord> = emptyList(),
    val incidents: List<DeliveryRecord> = emptyList(),
) {
    /** Android accepted this occurrence. It replaces whatever this alarm was waiting for. */
    fun confirm(id: String, fire: Long, clock: DeliveryClock): LedgerState {
        val rung = active.filter { it.alarmId == id && it.firedAt > 0 }
        val entry = DeliveryRecord(id, fire, clock.now, clock.elapsed, clock.boot)
        val rest = active.filterNot { it.alarmId == id }
        return copy(active = (rest + entry).sortedBy { it.fire }.take(MAX_PHONE_ALARMS))
            .report(rung.filter { it.problem != null }, clock.now)
    }

    /** Skipped, paused, moved or removed on purpose before ringing. */
    fun withdraw(id: String): LedgerState =
        if (active.none { it.alarmId == id && it.firedAt == 0L }) this
        else copy(active = active.filterNot { it.alarmId == id && it.firedAt == 0L })

    fun fired(id: String, fire: Long, now: Long): LedgerState {
        val known = active.firstOrNull { it.same(id, fire) } ?: DeliveryRecord(id, fire)
        return copy(
            active =
                (active.filterNot { it.same(id, fire) } + known.copy(firedAt = now))
                    .sortedBy { it.fire }
                    .take(MAX_PHONE_ALARMS),
        )
    }

    /** Adds facts to an occurrence that is ringing. An unknown or finished one is left alone. */
    fun note(id: String, fire: Long, change: (DeliveryRecord) -> DeliveryRecord): LedgerState =
        copy(
            active = active.map { if (it.same(id, fire) && it.firedAt > 0) change(it) else it },
        )

    /** The ring ended. Keep it only if something went wrong. */
    fun resolve(id: String, now: Long): LedgerState {
        val done = active.filter { it.alarmId == id && it.firedAt > 0 }
        if (done.isEmpty()) return this
        return copy(active = active - done.toSet()).report(done.filter { it.problem != null }, now)
    }

    /**
     * Confirmed occurrences whose time is long gone without any sign of ringing. Call before
     * the schedule moves them on. An occurrence the phone no longer expected isn't reported,
     * and neither is one that only looks late because the clock was moved.
     */
    fun captureOverdue(
        rows: List<Alarm>,
        clock: DeliveryClock,
        clockMoved: Boolean = false,
        quiet: LocalMinuteWindow? = null,
    ): LedgerState {
        val overdue = active.filter { it.firedAt == 0L && it.fire < clock.now - MISSED_AFTER_MS }
        val expected = rows.associateBy { it.id }
        // A ring that ended some other way, such as a restart or a group withdrawing it.
        val ended =
            active.filter { it.firedAt > 0 && expected[it.alarmId]?.state != State.RINGING }
        if (overdue.isEmpty() && ended.isEmpty()) return this
        val missed =
            overdue.filter { entry ->
                val row = expected[entry.alarmId]
                row != null &&
                    !row.suppressed(quiet) && row.fire == entry.fire &&
                    (row.state == State.ARMED || row.state == State.DETECTED) &&
                    !entry.clockJumped(clock, clockMoved)
            }
        return copy(active = active - overdue.toSet() - ended.toSet())
            .report(missed + ended.filter { it.problem != null }, clock.now)
    }

    fun dismissAll() = copy(incidents = incidents.map { it.copy(dismissed = true) })

    fun expire(now: Long) = report(emptyList(), now)

    private fun report(found: List<DeliveryRecord>, now: Long): LedgerState {
        val known = incidents.filterNot { old -> found.any { it.same(old.alarmId, old.fire) } }
        val next =
            (known + found)
                .filter { now - it.fire < INCIDENT_TTL_MS }
                .sortedByDescending { it.fire }
                .take(MAX_INCIDENTS)
        return if (next == incidents) this else copy(incidents = next)
    }

    companion object {
        const val MAX_INCIDENTS = 20
        const val INCIDENT_TTL_MS = 7 * 86_400_000L

        /** More than ordinary drift or a network correction between the two clocks. */
        const val CLOCK_TOLERANCE_MS = 2 * 60_000L
    }
}

private fun DeliveryRecord.clockJumped(clock: DeliveryClock, moved: Boolean): Boolean {
    // Time since boot restarts with the phone, so it can only be compared within one boot.
    // A small NTP correction also broadcasts TIME_SET; compare wall vs elapsed delta instead.
    if (bootCount != clock.boot || clock.elapsed < armedElapsed) return false
    val wall = clock.now - armedAt
    val real = clock.elapsed - armedElapsed
    return abs(wall - real) > LedgerState.CLOCK_TOLERANCE_MS
}

/** Only occurrences a person is waiting for. Tests and wake-up checks have their own messages. */
internal val Alarm.tracked
    get() = !soundTest && !awakeRecheck

internal object DeliveryCodec {
    fun encode(state: LedgerState): String {
        fun rows(items: List<DeliveryRecord>) =
            JSONArray().apply {
                items.forEach {
                    put(
                        JSONObject()
                            .put("alarmId", it.alarmId)
                            .put("fire", it.fire)
                            .put("armedAt", it.armedAt)
                            .put("armedElapsed", it.armedElapsed)
                            .put("bootCount", it.bootCount)
                            .put("firedAt", it.firedAt)
                            .put("audioFailed", it.audioFailed)
                            .put("backupAlertPosted", it.backupAlertPosted)
                            .put("displayOutcome", it.displayOutcome)
                            .put("dismissed", it.dismissed),
                    )
                }
            }
        return JSONObject()
            .put("v", 1)
            .put("active", rows(state.active))
            .put("incidents", rows(state.incidents))
            .toString()
    }

    fun decode(text: String): LedgerState {
        val root = JSONObject(text)
        fun rows(name: String, limit: Int): List<DeliveryRecord> {
            val items = root.getJSONArray(name)
            return (0 until minOf(items.length(), limit)).map { i ->
                val row = items.getJSONObject(i)
                DeliveryRecord(
                    row.getString("alarmId"),
                    row.getLong("fire"),
                    row.getLong("armedAt"),
                    row.getLong("armedElapsed"),
                    row.getInt("bootCount"),
                    row.getLong("firedAt"),
                    row.getBoolean("audioFailed"),
                    row.getBoolean("backupAlertPosted"),
                    row.getString("displayOutcome"),
                    row.getBoolean("dismissed"),
                )
            }
        }
        return LedgerState(
            rows("active", MAX_PHONE_ALARMS),
            rows("incidents", LedgerState.MAX_INCIDENTS),
        )
    }
}

/**
 * Remembers what Android confirmed across a restart, an update or a force stop. It lives in
 * device-protected storage, outside backups, and is only touched on the engine's worker.
 */
internal class DeliveryLedger(device: Context) {
    private val app = device
    private val file by lazy { AtomicFile(File(device.noBackupFilesDir, "delivery.json")) }
    private var loaded = false
    private var fresh = false
    private var saved = LedgerState()
    private var state = LedgerState()

    /** What Home can still show, newest first. */
    val incidents = MutableStateFlow<List<DeliveryRecord>>(emptyList())

    private fun clock() =
        DeliveryClock(
            System.currentTimeMillis(),
            android.os.SystemClock.elapsedRealtime(),
            AccountabilityLock.bootCount(app),
        )

    /**
     * The first run after installing or updating has no history. Start from what is scheduled
     * now, and never read an old alarm or an old failure flag as a new problem.
     */
    fun open(rows: () -> List<Alarm>) {
        if (loaded) return
        loaded = true
        val read = runCatching { DeliveryCodec.decode(file.readFully().toString(Charsets.UTF_8)) }
        fresh = read.isFailure
        state = read.getOrDefault(LedgerState())
        saved = state
        if (fresh) {
            val now = clock()
            rows()
                .filter { it.state == State.ARMED && it.tracked && it.fire > now.now }
                .forEach { state = state.confirm(it.id, it.fire, now) }
        }
    }

    fun confirm(a: Alarm) = edit { if (a.tracked) it.confirm(a.id, a.fire, clock()) else it }

    fun withdraw(a: Alarm) = edit { it.withdraw(a.id) }

    fun fired(a: Alarm) = edit {
        if (a.tracked) it.fired(a.id, a.fire, System.currentTimeMillis()) else it
    }

    fun note(id: String, fire: Long, change: (DeliveryRecord) -> DeliveryRecord) = edit {
        it.note(id, fire, change)
    }

    fun resolve(id: String) = edit { it.resolve(id, System.currentTimeMillis()) }

    fun captureOverdue(rows: List<Alarm>, clockMoved: Boolean) = edit {
        val engine = app.engine()
        it.captureOverdue(rows, clock(), clockMoved, engine.options.hourlyWindow()).also { next ->
            if (next.incidents.size > it.incidents.size) engine.diagnostics.record(Diagnostic.OVERDUE_DETECTED)
        }.expire(System.currentTimeMillis())
    }

    fun dismissAll() = edit { it.dismissAll() }

    private inline fun edit(change: (LedgerState) -> LedgerState) {
        state = change(state)
    }

    /** One write for a whole change, however many alarms it touched. Never blocks an alarm. */
    fun flush() {
        if (!loaded) return
        if (fresh || state != saved) {
            runCatching {
                val out = file.startWrite()
                try {
                    out.write(DeliveryCodec.encode(state).toByteArray())
                    file.finishWrite(out)
                } catch (e: Exception) {
                    file.failWrite(out)
                    throw e
                }
            }
                .onSuccess {
                    saved = state
                    fresh = false
                }
        }
        incidents.value = state.incidents.filterNot { it.dismissed }
    }
}
