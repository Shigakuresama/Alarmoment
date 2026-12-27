package app.bridgealarm

import java.util.UUID
import org.json.JSONObject

internal fun payload(vararg entries: Pair<String, Any>) =
    JSONObject().apply {
        for ((key, value) in entries) put(key, value)
    }

internal fun <T> JSONObject.items(key: String, read: (JSONObject) -> T): List<T> {
    val a = getJSONArray(key)
    return List(a.length()) { read(a.getJSONObject(it)) }
}

object Rights {
    const val ADD = 1
    const val CONNECT = 2
    const val EDIT = 4
    const val DELETE = 8
    const val DEFAULT = ADD or CONNECT
    const val OTHERS = EDIT or DELETE
}

data class SharedAlarm(
    val id: String,
    val by: String,
    val title: String,
    val at: Long,
    val zone: String,
    val days: Int,
    val others: Int,
)

data class SharedFeed(
    val id: String,
    val by: String,
    val source: String,
    val rule: String,
    val lead: Int,
    val generation: Long,
    val checked: Long,
)

data class SharedCheck(
    val id: String,
    val by: String,
    val title: String,
    val at: Long,
    val state: String,
    val revision: Long,
    val asked: Boolean = false,
    val sent: Boolean = false,
    val code: String = "",
    val remaining: Int = 5,
    // Strict accountability. Older services send none of these, so each has a safe default.
    val strict: Boolean = false,
    val checkinIntervalMs: Long = 0L,
    val responseWindowMs: Long = 0L,
    val lockEditsBeforeMs: Long = 0L,
    val nextCheckinAt: Long = 0L,
    val checkinDeadlineAt: Long = 0L,
    val checkinDue: Boolean = false,
    val cheatReason: String = "",
) {
    /** The requester may no longer cancel: the service would answer "locked". */
    fun cancelLocked(now: Long) =
        state == "accepted" && strict && lockEditsBeforeMs > 0 && now >= at - lockEditsBeforeMs

    /**
     * When the friend has to confirm again, and until when. The service only says so once the alarm
     * has rung, and a quiet phone would not hear of it in time.
     */
    fun nextConfirmation(): Pair<Long, Long>? {
        if (!strict || state != "accepted") return null
        val next = if (nextCheckinAt > 0L) nextCheckinAt else at + checkinIntervalMs
        if (next <= at) return null
        val deadline = minOf(next + responseWindowMs, at + LONGEST_LOCK)
        return next to if (checkinDeadlineAt > 0L) checkinDeadlineAt else deadline
    }

    /** Only the service ends a strict check. A phone without a connection must not get out of one. */
    fun over(now: Long) =
        state == "pending" && now >= at ||
            state == "accepted" && !strict && now >= at + CODE_WINDOW
}

data class SharedTime(
    val id: String,
    val revision: Long,
    val at: Long,
    val lead: Int = 0,
    val title: String = "",
    val alarm: String = "",
    val date: String = "",
    val feed: String = "",
) {
    val requested
        get() = at - lead * 60000L

    fun caption() = title.ifBlank { tr("Calendar reminder", "Aviso de calendario") }
}

data class PhoneReceipt(
    val name: String,
    val event: String,
    val revision: Long,
    val at: Long,
    val state: String,
    val seen: Long,
    // Until when the service counts on this report. Older services leave that to the phone.
    val until: Long = 0L,
) {
    /** A quiet phone still counts, but only until it misses the next look it promised. */
    fun fresh(now: Long) =
        if (until > 0L) now <= until else now - seen in -60000L..1800000L

    fun current(e: SharedTime, now: Long) =
        event == e.id &&
            revision == e.revision &&
            state == "armed" &&
            at > now &&
            (at == e.at || at == e.requested) &&
            fresh(now)
}

// The service lists an alarm for two hours after its time.
private const val LISTED = 7_200_000L
private const val CODE_WINDOW = 1_800_000L
// A strict check never outlasts three days.
private const val LONGEST_LOCK = 3 * 86_400_000L
// Time to find a connection and set the alarm. An answer can come late, or to a late question.
private val ANSWER_LEADS = listOf(10, 8, 6, 4, 2).map { it * 60_000L }

data class GroupMember(val name: String, val joined: Boolean, val expires: Long = 0L)

internal const val MAX_GUESTS = 9
internal val userHandle = Regex("[A-Za-z][A-Za-z0-9_]{2,23}")

data class GroupUpdate(val by: String, val kind: String, val at: Long)

data class AlarmGroup(
    val id: String,
    val name: String,
    val owner: String,
    val guest: String,
    val rev: Long,
    val grants: Int,
    val joined: Boolean,
    val alarms: List<SharedAlarm> = emptyList(),
    val events: List<SharedTime> = emptyList(),
    val feeds: List<SharedFeed> = emptyList(),
    val checks: List<SharedCheck> = emptyList(),
    val receipts: List<PhoneReceipt> = emptyList(),
    val expires: Long = 0L,
    val zones: Map<String, String> = emptyMap(),
    val history: List<GroupUpdate> = emptyList(),
    val team: Boolean = false,
    // Only the organizer sees a roster. Guests see their direct relationship with the organizer.
    val members: List<GroupMember> = emptyList(),
) {
    val organizerView
        get() = team && members.isNotEmpty()

    val activePhones: List<String>
        get() =
            if (organizerView) listOf(owner) + members.filter { it.joined }.map { it.name }
            else listOf(owner, guest)

    val canExpand
        get() =
            members.size < MAX_GUESTS &&
                feeds.isEmpty() &&
                checks.isEmpty() &&
                alarms.all { it.by == owner }

    fun other(me: String) = if (owner == me) guest else owner

    fun can(me: String, right: Int, alarm: SharedAlarm? = null): Boolean {
        if (team) return me == owner && right != Rights.CONNECT && (alarm == null || alarm.by == me)
        if (me != owner && (me != guest || !joined || grants and right == 0)) return false
        return alarm == null || me == alarm.by || alarm.others and right != 0
    }

    fun receipt(who: String, e: SharedTime) = receipts.firstOrNull {
        it.name == who && it.event == e.id
    }

    fun allScheduled(e: SharedTime, now: Long): Boolean {
        if (!joined) return false
        val time = receipt(owner, e)?.at ?: return false
        return activePhones.all { name ->
            val report = receipt(name, e)
            report != null && report.current(e, now) && report.at == time
        }
    }

    /**
     * What the service would answer by now if nobody changed anything. A saved group can be a day
     * old, and must not bring back an alarm that has passed.
     */
    fun settled(now: Long) =
        copy(
            alarms = alarms.filter { it.days != 0 || it.at >= now - LISTED },
            events = events.filter { it.at >= now - LISTED },
            checks = checks.map { if (it.over(now)) it.copy(state = "expired") else it },
        )

    /**
     * Whether something that was still to ring on the phone of [who] is missing from [next]. The
     * alarms of that phone, [rows], know first what was stopped on it.
     */
    fun lostAlarms(next: AlarmGroup, who: String, now: Long, rows: List<Alarm>): Boolean {
        // An alarm can ring long before its time. Nobody misses one that they have stopped.
        fun ahead(time: SharedTime) =
            time.at > now &&
                receipt(who, time)?.state != "stopped" &&
                rows.none {
                    it.source == "group:$id" && it.event == time.id && it.state == State.DONE
                }
        val alarm = alarms.any { alarm ->
            next.alarms.none { it.id == alarm.id } &&
                (alarm.days != 0 || events.any { it.alarm == alarm.id && ahead(it) })
        }
        // A shared calendar moves its own times. Only its end or another selection is news, and
        // someone's own calendar rings on their phone with or without the group.
        val calendar = feeds.any { feed ->
            feed.by != who &&
                next.feeds.none { it.id == feed.id && it.rule == feed.rule } &&
                events.any { time ->
                    time.feed == feed.id && ahead(time) && next.events.none { it.id == time.id }
                }
        }
        val check = checks.any { check ->
            check.by == who &&
                check.state == "accepted" &&
                check.at > now &&
                next.checks.none { it.id == check.id && it.state == "accepted" }
        }
        return alarm || calendar || check
    }

    /** Freeze the revision while the review dialog is on screen. */
    fun action(kind: String, vararg fields: Pair<String, Any>) =
        groupAction(kind, "group" to id, "rev" to rev, *fields).apply {
            if (team) put("team", true)
        }
}

internal fun groupAction(kind: String, vararg fields: Pair<String, Any>) =
    payload("action" to kind, "op" to UUID.randomUUID().toString(), "confirm" to true, *fields)

data class Incoming(val seq: Long, val kind: String, val group: String, val at: Long)

data class SharedView(
    val uid: String,
    val me: String,
    val groups: List<AlarmGroup>,
    val now: Long,
    val notices: List<Incoming> = emptyList(),
    val google: Boolean = false,
    val linked: Boolean = false,
    val muted: Boolean = false,
    val restricted: Boolean = false,
    val restored: Boolean = false,
    // Epoch ms until which this account shows the cheat banner. Kept by the service.
    val cheatedUntil: Long = 0L,
    // The service says whether this account may use the premium features.
    val premium: Boolean = false,
) {
    fun excluding(exits: Set<String>) =
        if (exits.isEmpty()) this
        else
            copy(
                groups = groups.filterNot { it.id in exits },
                notices = notices.filterNot { it.group in exits },
            )

    fun group(id: String) = groups.firstOrNull { it.id == id }

    fun settled(now: Long) = copy(groups = groups.map { it.settled(now) })

    /** The next good moment to ask for a friend's answer that decides whether an alarm rings here. */
    fun answerDue(now: Long) =
        groups
            .filter { it.joined }
            .flatMap { it.checks }
            .filter { it.by == me && it.state == "pending" }
            .flatMap { check -> ANSWER_LEADS.map { check.at - it } }
            .filter { it > now }
            .minOrNull()

    /** The same groups without what a person's own [change] takes out. Nobody has to tell them. */
    fun without(change: JSONObject?): SharedView {
        val group = change?.let { group(it.optString("group")) } ?: return this
        fun named(field: String) = change.optString(field)
        val left =
            when (named("action")) {
                // Skipping one date keeps the alarm.
                "remove" ->
                    if (named("scope") == "date") group
                    else group.copy(alarms = group.alarms.filterNot { it.id == named("alarm") })
                "disconnect" ->
                    group.copy(feeds = group.feeds.filterNot { it.id == named("feed") })
                "cancelCheck" ->
                    group.copy(checks = group.checks.filterNot { it.id == named("check") })
                "block" -> {
                    // It ends every group with that person.
                    val name = named("member").ifEmpty { group.other(me) }
                    return copy(groups = groups.filterNot { name in it.activePhones })
                }
                else -> group
            }
        return copy(groups = groups.map { if (it.id == group.id) left else it })
    }

    /** Whether an alarm that was still to ring, or its whole group, is missing from [next]. */
    fun lostAlarms(next: SharedView, now: Long, rows: List<Alarm>) =
        groups.any { group ->
            val same = next.group(group.id)
            group.joined && (same?.joined != true || group.lostAlarms(same, me, now, rows))
        }

    /** Whether a strict check-in can still keep this person in the group [id]. */
    fun keeps(id: String) =
        group(id)?.checks?.any { it.by == me && it.strict && it.state == "accepted" } == true

    private fun AlarmGroup.invited() = !joined && guest == me

    private fun AlarmGroup.requests() = checks.count { it.state == "pending" && it.by != me }

    /** How many questions wait for this person's answer. */
    fun pending() = groups.count { it.invited() } + groups.sumOf { it.requests() }

    /** Whether [notice] is a question that still waits for this person's answer. */
    fun asks(notice: Incoming): Boolean {
        val group = group(notice.group) ?: return false
        return when (notice.kind) {
            "invitation" -> group.invited()
            "check_invite" -> group.requests() > 0
            else -> false
        }
    }

    companion object {
        fun parse(root: JSONObject): SharedView {
            require(root.getInt("protocol") == 1)
            val me = root.getString("name")
            val uid = UUID.fromString(root.getString("uid")).toString()
            val groups =
                root.items("groups") { p ->
                    val id = UUID.fromString(p.getString("id")).toString()
                    val owner = p.getString("owner")
                    val guest = p.getString("guest")
                    require((me == owner || me == guest) && owner != guest)
                    val alarms =
                        p.items("alarms") {
                            SharedAlarm(
                                it.getString("id"),
                                it.getString("by"),
                                it.getString("title"),
                                it.getLong("at"),
                                it.getString("zone"),
                                it.getInt("days"),
                                it.getInt("others"),
                            )
                        }
                    val feeds =
                        p.items("feeds") {
                            SharedFeed(
                                it.getString("id"),
                                it.getString("by"),
                                it.getString("source"),
                                it.getString("rule"),
                                it.getInt("lead"),
                                it.getLong("generation"),
                                it.getLong("checked"),
                            )
                        }
                    val events =
                        p.items("events") {
                            SharedTime(
                                it.getString("id"),
                                it.getLong("revision"),
                                it.getLong("at"),
                                it.getInt("lead"),
                                it.optString("title", ""),
                                it.optString("alarm", ""),
                                it.optString("date", ""),
                                it.optString("feed", ""),
                            )
                        }
                    require(
                        events.map { it.id }.distinct().size == events.size &&
                            events.all { e ->
                                e.at > 0 &&
                                    e.lead in 0..60 &&
                                    e.revision > 0 &&
                                    (if (e.feed.isNotEmpty()) feeds.any { it.id == e.feed }
                                    else alarms.any { it.id == e.alarm })
                            },
                    )
                    val checks =
                        p.items("checks") {
                            SharedCheck(
                                it.getString("id"),
                                it.getString("by"),
                                it.getString("title"),
                                it.getLong("at"),
                                it.getString("state"),
                                it.getLong("revision"),
                                it.getBoolean("asked"),
                                it.getBoolean("sent"),
                                it.optString("code", ""),
                                it.optInt("remaining", 5),
                                it.optBoolean("strict", false),
                                it.optLong("checkinIntervalMs", 0L),
                                it.optLong("responseWindowMs", 0L),
                                it.optLong("lockEditsBeforeMs", 0L),
                                it.optLong("nextCheckinAt", 0L),
                                it.optLong("checkinDeadlineAt", 0L),
                                it.optBoolean("checkinDue", false),
                                it.optString("cheatReason", ""),
                            )
                        }
                    val receipts =
                        p.items("receipts") {
                            PhoneReceipt(
                                it.getString("name"),
                                it.getString("event"),
                                it.getLong("revision"),
                                it.getLong("at"),
                                it.getString("state"),
                                it.getLong("seen"),
                                it.optLong("until"),
                            )
                        }
                    val team = p.optBoolean("team")
                    val members =
                        if (!p.has("members")) emptyList()
                        else
                            p.items("members") {
                                GroupMember(
                                    it.getString("name"),
                                    it.getBoolean("joined"),
                                    it.optLong("expires"),
                                )
                            }
                    val joined = p.getBoolean("joined")
                    if (team) {
                        require(
                            feeds.isEmpty() && checks.isEmpty() && alarms.all { it.by == owner },
                        )
                        require(p.getInt("grants") == 0)
                        if (me == owner) {
                            require(
                                members.size in 1..MAX_GUESTS &&
                                    members.map { it.name }.distinct().size == members.size,
                            )
                            require(
                                members.all { it.name != owner && userHandle.matches(it.name) } &&
                                    members.any { it.name == guest } &&
                                    joined == members.any { it.joined },
                            )
                        } else require(members.isEmpty())
                    } else require(members.isEmpty())
                    val people =
                        if (members.isEmpty()) listOf(owner, guest)
                        else listOf(owner) + members.filter { it.joined }.map { it.name }
                    require(receipts.all { it.name in people })
                    val zones =
                        people
                            .associateWith { person ->
                                p.optJSONObject("zones")?.optString(person).orEmpty()
                            }
                            .filterValues {
                                it.isNotBlank() && runCatching { java.time.ZoneId.of(it) }.isSuccess
                            }
                    val history =
                        if (p.has("history"))
                            p.items("history") { h ->
                                GroupUpdate(h.getString("by"), h.getString("kind"), h.getLong("at"))
                            }
                        else emptyList()
                    AlarmGroup(
                        id,
                        p.getString("name"),
                        owner,
                        guest,
                        p.getLong("rev"),
                        p.getInt("grants"),
                        joined,
                        alarms,
                        events,
                        feeds,
                        checks,
                        receipts,
                        p.optLong("expires"),
                        zones,
                        history,
                        team,
                        members,
                    )
                }
            require(groups.size <= 10 && groups.map { it.id }.distinct().size == groups.size)
            return SharedView(
                uid,
                me,
                groups,
                root.getLong("now"),
                root.items("notices") {
                    Incoming(
                        it.getLong("seq"),
                        it.getString("kind"),
                        it.getString("gid"),
                        it.getLong("at"),
                    )
                },
                root.getBoolean("google"),
                root.getBoolean("linked"),
                root.optBoolean("muted"),
                root.optBoolean("restricted"),
                root.optBoolean("restored"),
                root.optLong("cheatedUntil", 0L),
                root.optBoolean("premium"),
            )
        }
    }
}
