package app.bridgealarm

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import org.json.JSONObject

// Keep the reviewed revision stable across rotations. Form fields use rememberSaveable in
// their editors. Unsent credentials and friend verification codes never enter this model.
internal class GroupDraft : ViewModel() {
    var owner by mutableStateOf("")
        private set

    var form by mutableStateOf<GroupForm?>(null)
    var review by mutableStateOf<ReviewChange?>(null)

    fun resetFor(uid: String) {
        if (owner == uid) return
        form = null
        review = null
        owner = uid
    }

    fun completed(change: ReviewChange, ok: Boolean) {
        if (!ok || review?.operation != change.operation) return
        review = null
        form = null
    }
}

internal val ReviewChange.operation: String
    get() = body.getString("op")

internal fun ReviewChange.isStale(view: SharedView): Boolean {
    if (!body.has("rev")) return false
    if (body.optString("action") == "leave" && body.optString("scope") == "membership") return false
    return view.group(body.optString("group"))?.rev != body.getLong("rev")
}

// Keep the editor's identity. A deleted alarm/feed is never reinterpreted as "add".
internal fun GroupForm.withLatest(view: SharedView): GroupForm? {
    val latest = group?.let { view.group(it.id) ?: return null } ?: return this
    val nextAlarm = alarm?.let { old -> latest.alarms.find { it.id == old.id } ?: return null }
    val nextFeed = feed?.let { old -> latest.feeds.find { it.id == old.id } ?: return null }
    return copy(group = latest, alarm = nextAlarm, feed = nextFeed)
}

// Save only a reviewed group change inside the encrypted session. A dropped HTTP response
// never authorizes replay. The first subsequent action asks for the original operation's result.
internal data class PendingReview(val change: ReviewChange, val started: Long) {
    init {
        require(
            change.body.optString("action") !in setOf("verifyCode", "login", "google", "register"),
        )
        require(
            !change.body.has("code") &&
                !change.body.has("password") &&
                !change.body.has("credential"),
        )
    }

    // A missing row after retention cannot prove the original write failed.
    // Use the server clock and account for the allowed two-minute clock difference.
    fun evidenceExpired(now: Long): Boolean =
        now < started - 120000L || now - started >= 7L * 86400000 - 120000

    fun checkRequest() = payload("action" to "operationStatus", "candidate" to change.body)

    fun encode() =
        with(change) {
            payload(
                    "body" to body,
                    "started" to started,
                    "title" to title,
                    "prompt" to prompt,
                    "yes" to yes,
                )
                .apply { grant?.let { put("grant", it.encode()) } }
        }

    companion object {
        fun parse(o: JSONObject) =
            PendingReview(
                ReviewChange(
                    o.getString("title"),
                    o.getString("prompt"),
                    o.getJSONObject("body"),
                    o.getString("yes"),
                    o.optJSONObject("grant")?.let(CalendarGrant::parse),
                ),
                o.getLong("started"),
            )
    }
}

internal fun MainActivity.changeSummary(old: AlarmGroup?, next: AlarmGroup?): String {
    if (next == null)
        return tr("The group is no longer available.", "El grupo ya no está disponible.")
    val details = mutableListOf<String>()
    if (old == null || old.grants != next.grants)
        details += tr("Permissions now", "Permisos actuales") + " · " + rightsText(next.grants)
    if (old?.members != next.members)
        details +=
            tr(
                "Group members or invitations changed.",
                "Cambiaron los miembros o las invitaciones.",
            )
    if (old?.zones != next.zones)
        details += tr("Time zones", "Zonas horarias") + " · " + next.zones.values.joinToString()
    if (old?.joined != next.joined)
        details +=
            if (next.joined) tr("Invitation accepted", "Invitación aceptada")
            else tr("Invitation pending", "Invitación pendiente")
    for (alarm in next.alarms) {
        val before = old?.alarms?.find { it.id == alarm.id }
        if (before != alarm)
            details += buildString {
                if (before != null) append(before.title + " · " + stamp(before.at) + " → ")
                append(alarm.title + " · " + stamp(alarm.at))
                if (before != null && before.days != alarm.days)
                    append(tr(" · Repeat changed", " · Cambió la repetición"))
                if (before != null && before.others != alarm.others)
                    append(" · " + rightsText(alarm.others))
            }
    }
    for (alarm in
        old?.alarms.orEmpty().filter { a -> next.alarms.none { it.id == a.id } }) details +=
        tr("Removed", "Eliminada") + " · " + alarm.title
    if (
        old?.feeds != next.feeds ||
            old.events.filter { it.feed.isNotEmpty() } !=
                next.events.filter { it.feed.isNotEmpty() }
    ) {
        details +=
            tr("Shared calendar times changed", "Cambiaron las horas del calendario compartido")
        next
            .upcoming(next.owner, wallTime)
            .filter { it.event.feed.isNotEmpty() }
            .take(3)
            .forEach { details += stamp(it.fire) }
    }
    if (old?.checks != next.checks)
        details += tr("Friend check-ins changed", "Cambiaron los retos con amigos")
    return details.joinToString("\n").ifEmpty {
        tr("A newer schedule is available.", "Hay un horario más reciente.")
    }
}
