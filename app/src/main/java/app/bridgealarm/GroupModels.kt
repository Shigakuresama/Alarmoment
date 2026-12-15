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
)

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
) {
    fun current(e: SharedTime, now: Long) =
        event == e.id &&
            revision == e.revision &&
            state == "armed" &&
            at > now &&
            (at == e.at || at == e.requested) &&
            (now - seen) in -60000L..1800000L
}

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
) {
    fun other(me: String) = if (owner == me) guest else owner

    fun can(me: String, right: Int, alarm: SharedAlarm? = null): Boolean {
        if (me != owner && (me != guest || !joined || grants and right == 0)) return false
        return alarm == null || me == alarm.by || alarm.others and right != 0
    }

    fun receipt(who: String, e: SharedTime) = receipts.firstOrNull {
        it.name == who && it.event == e.id
    }

    fun both(e: SharedTime, now: Long): Boolean {
        val a = receipt(owner, e) ?: return false
        val b = receipt(guest, e) ?: return false
        return joined && a.current(e, now) && b.current(e, now) && a.at == b.at
    }

    /** Freeze the revision while the review dialog is on screen. */
    fun action(kind: String, vararg fields: Pair<String, Any>) =
        groupAction(kind, "group" to id, "rev" to rev, *fields)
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
) {
    fun excluding(exits: Set<String>) =
        if (exits.isEmpty()) this
        else
            copy(
                groups = groups.filterNot { it.id in exits },
                notices = notices.filterNot { it.group in exits },
            )

    fun group(id: String) = groups.firstOrNull { it.id == id }

    fun pending() =
        groups.count { !it.joined && it.guest == me } +
            groups.sumOf { g -> g.checks.count { it.state == "pending" && it.by != me } }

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
                            )
                        }
                    val zones =
                        mapOf(
                                owner to p.optJSONObject("zones")?.optString(owner).orEmpty(),
                                guest to p.optJSONObject("zones")?.optString(guest).orEmpty(),
                            )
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
                        p.getBoolean("joined"),
                        alarms,
                        events,
                        feeds,
                        checks,
                        receipts,
                        p.optLong("expires"),
                        zones,
                        history,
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
            )
        }
    }
}
