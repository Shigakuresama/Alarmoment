package app.bridgealarm

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.edit
import java.io.IOException
import java.time.ZoneId
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

fun Context.groups() = (applicationContext as BridgeApp).groups

data class GroupState(
    val server: String = if (BuildConfig.DEBUG) LOCAL_BRIDGE else "",
    val view: SharedView? = null,
    val ready: Boolean = false,
    val offline: Boolean = false,
    val syncing: Boolean = false,
    val saving: Boolean = false,
    val issue: String = "",
    val grants: List<CalendarGrant> = emptyList(),
    val paused: Set<String> = emptySet(),
    val lastUpdate: Long = 0,
    val leaving: Int = 0,
    val contacts: Map<String, String> = emptyMap(),
)

internal data class GoogleChallenge(val client: String, val nonce: String)

private class Login(
    val server: String,
    val uid: String,
    val token: String,
    var last: Long = 0,
    var grants: List<CalendarGrant> = emptyList(),
    var snapshot: JSONObject? = null,
    var exits: Map<String, String> = emptyMap(),
    var contacts: Map<String, String> = emptyMap(),
) {
    val api = GroupConnection(server)

    fun encode() =
        payload(
                "server" to server,
                "token" to token,
                "uid" to uid,
                "last" to last,
                "contacts" to
                    JSONArray().apply {
                        for ((id, number) in contacts) put(
                            payload("group" to id, "number" to number),
                        )
                    },
                "exits" to
                    JSONArray().apply {
                        for ((id, op) in exits) put(payload("group" to id, "op" to op))
                    },
                "grants" to JSONArray().apply { for (g in grants) put(g.encode()) },
            )
            .also { if (snapshot != null) it.put("view", snapshot) }

    companion object {
        fun read(o: JSONObject) =
            Login(
                o.getString("server"),
                o.getString("uid"),
                o.getString("token"),
                o.getLong("last"),
                o.items("grants", CalendarGrant::parse),
                o.optJSONObject("view"),
                if (o.has("exits"))
                    o.items("exits") { it.getString("group") to it.getString("op") }.toMap()
                else emptyMap(),
                if (o.has("contacts"))
                    o.items("contacts") { it.getString("group") to it.getString("number") }.toMap()
                else emptyMap(),
            )
    }
}

/**
 * One ordered worker owns the account and all network traffic. It never runs inside the alarm
 * queue, and a failed or partial network read cannot revoke any schedules.
 */
class GroupService internal constructor(private val app: Context) {
    val state = MutableStateFlow(GroupState())
    private val serial = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val queued = AtomicBoolean()
    private val saving = AtomicBoolean()
    private val vault by lazy { SessionVault(app) }
    private var loaded = false
    private var login: Login? = null
    private var lastReceipt = ""
    private var sentAt = 0L
    private val published = mutableMapOf<String, Long>()

    private fun load() {
        if (loaded) return
        val session = vault.load()?.let(Login::read)
        val cached = session?.snapshot?.let(SharedView::parse)?.excluding(session.exits.keys)
        if (cached != null && session.exits.isNotEmpty()) {
            app.engine().useGroups(cached).get(20, TimeUnit.SECONDS)
            GroupNotices.sync(app, cached)
        }
        login = session
        loaded = true
        state.value =
            GroupState(
                server = session?.server ?: state.value.server,
                view = cached,
                ready = true,
                offline = session != null,
                grants = session?.grants.orEmpty(),
                lastUpdate = cached?.now ?: 0,
                leaving = session?.exits?.size ?: 0,
                contacts = session?.contacts.orEmpty(),
            )
        if (session != null) runCatching { GroupJob.watch(app, true) }
    }

    private fun clear(issue: String = "") {
        val server = state.value.server
        app.engine().useGroups(null).get(20, TimeUnit.SECONDS)
        GroupNotices.sync(app, null)
        runCatching { GroupJob.watch(app, false) }
        vault.clear()
        login = null
        loaded = true
        lastReceipt = ""
        published.clear()
        state.value = GroupState(ready = true, server = server, issue = issue)
    }

    private fun failure(error: Exception) {
        val code =
            when (error) {
                is RemoteError -> error.kind
                is IOException -> "offline"
                else -> "local"
            }
        Log.w("BridgeGroups", "Group operation failed (${error.javaClass.simpleName})")
        if (code == "session") {
            clear(code)
            return
        }
        if (code == "stale" || code == "missing" || code == "permission" || code == "unavailable")
            runCatching { login?.let { update(it, fetch(it)) } }
        state.update {
            it.copy(
                ready = true,
                offline = it.offline || code == "offline" || code == "clock",
                issue = code,
            )
        }
    }

    fun dismiss() {
        state.update { it.copy(issue = "") }
    }

    fun refresh(done: (() -> Unit)? = null) {
        if (!app.unlocked()) {
            done?.invoke()
            return
        }
        if (!queued.compareAndSet(false, true)) {
            if (done != null) serial.execute { done() }
            return
        }
        serial.execute {
            try {
                load()
                val active = login ?: return@execute
                state.update { it.copy(syncing = true) }
                val snapshot = fetch(active)
                update(active, snapshot)
            } catch (e: Exception) {
                failure(e)
            } finally {
                state.update { it.copy(syncing = false) }
                queued.set(false)
                done?.invoke()
            }
        }
    }

    private fun submit(done: (Boolean) -> Unit, action: () -> Unit) {
        if (!app.unlocked() || !saving.compareAndSet(false, true)) {
            main.post { done(false) }
            return
        }
        state.update { it.copy(issue = "", saving = true) }
        serial.execute {
            var ok = false
            try {
                load()
                action()
                ok = true
            } catch (e: Exception) {
                failure(e)
            } finally {
                saving.set(false)
                state.update { it.copy(saving = false) }
                main.post { done(ok) }
            }
        }
    }

    private fun fetch(s: Login, receipts: JSONArray? = null) =
        s.api.send(
            payload("action" to "sync", "after" to s.last).apply {
                if (receipts != null) put("receipts", receipts)
                if (state.value.view?.groups?.any { it.joined } == true)
                    put("zone", ZoneId.systemDefault().id)
            },
            s.token,
        )

    fun signIn(
        server: String,
        name: String,
        password: String,
        register: Boolean,
        replace: Boolean = false,
        done: (Boolean) -> Unit = {},
    ) =
        submit(done) {
            require(login == null)
            val url = endpoint(server) ?: throw RemoteError("server")
            val body =
                payload(
                    "action" to if (register) "register" else "login",
                    "name" to name.trim(),
                    "password" to password,
                    "confirm" to replace,
                )
            start(url, GroupConnection(url).send(body))
        }

    internal fun googleStart(server: String, callback: (GoogleChallenge?) -> Unit) {
        var challenge: GoogleChallenge? = null
        submit({ callback(challenge) }) {
            val active = login
            val url = endpoint(server) ?: throw RemoteError("server")
            if (!url.startsWith("https://")) throw RemoteError("google_off")
            require(active == null || active.server == url)
            val response =
                GroupConnection(url).send(payload("action" to "googleChallenge"), active?.token)
            challenge = GoogleChallenge(response.getString("clientId"), response.getString("nonce"))
        }
    }

    internal fun googleFinish(server: String, name: String, credential: String, linking: Boolean) =
        submit({}) {
            val url = endpoint(server) ?: throw RemoteError("server")
            val active = login
            if (!url.startsWith("https://")) throw RemoteError("google_off")
            require((active != null) == linking && (active == null || active.server == url))
            val reply =
                GroupConnection(url)
                    .send(
                        payload(
                            "action" to "google",
                            "name" to name.trim(),
                            "credential" to credential,
                            "confirm" to true,
                        ),
                        active?.token,
                    )
            if (active == null) start(url, reply) else update(active, reply)
        }

    private fun start(url: String, reply: JSONObject) {
        val user = SharedView.parse(reply)
        val s = Login(url, user.uid, reply.getString("token"))
        vault.store(s.encode())
        login = s
        lastReceipt = ""
        runCatching { GroupJob.watch(app, true) }
        update(s, reply)
    }

    fun signOut(delete: Boolean = false, done: (Boolean) -> Unit = {}) =
        submit(done) {
            val s = login
            if (delete) {
                requireNotNull(s).api.send(groupAction("closeAccount"), s.token)
            } else if (s != null) {
                runCatching { s.api.send(groupAction("logout"), s.token) }
            }
            clear()
        }

    fun mutate(body: JSONObject, grant: CalendarGrant? = null, done: (Boolean) -> Unit = {}) {
        val uid = state.value.view?.uid
        submit(done) {
            val s = login ?: throw RemoteError("session")
            require(s.uid == uid)
            if (body.optString("action") == "leave" && body.optString("scope") == "membership") {
                leaveHere(s, body)
                return@submit
            }
            if (grant != null) {
                val latest = app.engine().data.value
                val reviewed =
                    body.items("entries") { SharedEntry(it.getString("key"), it.getLong("at")) }
                if (!grant.stillMatches(latest, reviewed, System.currentTimeMillis()))
                    throw RemoteError("calendar_changed")
                // Persist the consent first, in case the server accepts the request but the reply
                // is lost.
                s.grants = s.grants + grant
                vault.store(s.encode())
            }
            val reply = s.api.send(body, s.token)
            update(s, reply)
        }
    }

    fun setContact(id: String, number: String) =
        submit({}) {
            require(dialNumber(number) == number)
            val active = checkNotNull(login)
            require(state.value.view?.group(id)?.joined == true)
            active.contacts =
                if (number.isEmpty()) active.contacts - id else active.contacts + (id to number)
            vault.store(active.encode())
            state.update { it.copy(contacts = active.contacts) }
        }

    // A membership exit is final on this phone as soon as the user confirms it.
    // Persist the immutable pair ID before withdrawing local clocks, then retry that same opt-out.
    private fun leaveHere(s: Login, body: JSONObject) {
        val id = body.getString("group")
        val before = checkNotNull(state.value.view)
        require(body.getBoolean("confirm") && before.group(id)?.joined == true)
        s.exits = s.exits + (id to body.getString("op"))
        s.grants = s.grants.filterNot { it.group == id }
        s.contacts = s.contacts - id
        val view = before.excluding(s.exits.keys)
        vault.store(s.encode())
        app.engine().useGroups(view).get(20, TimeUnit.SECONDS)
        GroupNotices.sync(app, view)
        state.update {
            it.copy(view = view, grants = s.grants, leaving = s.exits.size, contacts = s.contacts)
        }
        try {
            update(s, fetch(s))
        } catch (error: IOException) {
            failure(error)
        }
    }

    private fun finishExits(s: Login, initial: JSONObject): JSONObject {
        var reply = initial
        for ((id, op) in s.exits) {
            val group = SharedView.parse(reply).group(id)
            if (group != null) {
                val action = group.action("leave", "scope" to "membership").put("op", op)
                try {
                    reply = s.api.send(action, s.token)
                } catch (e: RemoteError) {
                    if (e.kind != "missing") throw e
                    reply = fetch(s)
                }
            }
            if (SharedView.parse(reply).group(id) == null) {
                s.exits = s.exits - id
                s.snapshot = redact(reply)
                vault.store(s.encode())
            }
        }
        return reply
    }

    private fun redact(reply: JSONObject) =
        JSONObject(reply.toString()).apply {
            remove("token")
            items("groups") { g -> g.items("checks") { it.remove("code") } }
            put("notices", JSONArray())
        }

    // Emergency exit and the backup answer must work on a train or before first unlock.
    // Queue only opaque ids and the outcome. Never persist or log an entered code.
    fun finishCheck(row: Alarm, outcome: String) {
        if (!row.friend || outcome !in listOf("skipped", "backup")) return
        app.engine().prefs.edit(commit = true) {
            putString("friend.${row.series}.${row.event}", outcome)
        }
        app.engine().audio.solved()
        app.engine().complete(row.id)
        if (app.unlocked()) refresh()
    }

    private fun finishPending(s: Login, initial: JSONObject): JSONObject {
        val prefs = app.engine().prefs
        val prefix = "friend.${s.uid}."
        var reply = initial
        for ((name, value) in prefs.all.filterKeys { it.startsWith(prefix) }) {
            val id = name.removePrefix(prefix)
            val view = SharedView.parse(reply)
            val group =
                view.groups.firstOrNull { g ->
                    g.checks.any {
                        it.id == id &&
                            it.by == view.me &&
                            (it.state == "accepted" || it.state == "expired")
                    }
                }
            if (group != null) {
                try {
                    reply =
                        s.api.send(
                            group.action(
                                "finishCheck",
                                "check" to id,
                                "outcome" to value.toString(),
                            ),
                            s.token,
                        )
                } catch (e: RemoteError) {
                    if (e.kind != "unavailable" && e.kind != "missing") throw e
                    if (group.checks.any { it.id == id && it.state == "accepted" }) continue
                }
            }
            prefs.edit { remove(name) }
        }
        return reply
    }

    private fun update(session: Login, initial: JSONObject) {
        var reply = initial
        fun read(): SharedView =
            SharedView.parse(reply)
                .also { require(it.uid == session.uid) }
                .excluding(session.exits.keys)
        val remoteNow = read().now
        if (!clockAgrees(remoteNow, System.currentTimeMillis())) throw RemoteError("clock")
        reply = finishExits(session, reply)
        reply = finishPending(session, reply)
        val data = app.engine().data.value
        val paused = mutableSetOf<String>()
        val now = System.currentTimeMillis()
        val before = read()
        for (g in before.groups.filter { it.joined }) for (f in
            g.feeds.filter { it.by == before.me }) {
            val grant = session.grants.find { it.feed == f.id && it.rule == f.rule }
            val entries = grant?.preview(data, now)
            if (entries == null || entries.size > 60) {
                paused.add(f.id)
                continue
            }
            val checked = data.reports.getValue(grant.source).checkedAt
            if (published[f.rule] == checked) continue
            val values =
                g.events
                    .filter { it.feed == f.id && it.at > now }
                    .associate { it.id.substringAfter('/') to it.at }
            if (
                entries.associate { it.key to it.at } != values ||
                    checked - f.checked > 10 * 60 * 1000
            ) {
                reply = session.api.send(grant.publish(f, entries), session.token)
            }
            published[f.rule] = checked
        }
        var view = read()
        val receipts = app.engine().useGroups(view).get(20, TimeUnit.SECONDS)
        val signature = digest(receipts.toString())
        if (receipts.length() > 0 && (signature != lastReceipt || now - sentAt !in 0..300000)) {
            for (start in 0 until receipts.length() step 240) {
                val chunk = JSONArray()
                for (index in start until minOf(start + 240, receipts.length())) chunk.put(
                    receipts.get(index),
                )
                reply = fetch(session, chunk)
            }
            val latest = read()
            if (view.groups.map { it.id to it.rev } != latest.groups.map { it.id to it.rev }) {
                app.engine().useGroups(latest).get(20, TimeUnit.SECONDS)
                lastReceipt = ""
            } else lastReceipt = signature
            sentAt = now
            view = latest
        }
        val notifications =
            if (app.engine().data.value.ringing.isEmpty())
                view.notices.filter { it.seq > session.last }
            else emptyList()
        notifications
            .lastOrNull { it.kind == "invitation" || it.kind == "check_invite" }
            ?.let { GroupNotices.update(app, it) }
            ?: notifications.lastOrNull()?.let { GroupNotices.update(app, it) }
        session.last = maxOf(session.last, notifications.maxOfOrNull { it.seq } ?: 0L)
        GroupNotices.sync(app, view)
        session.contacts = session.contacts.filterKeys { view.group(it)?.joined == true }
        session.grants =
            session.grants.filter { grant ->
                view.group(grant.group)?.feeds?.any { it.rule == grant.rule } == true
            }
        if (
            session.snapshot == null ||
                view.groups != state.value.view?.groups ||
                notifications.isNotEmpty() ||
                view.linked != state.value.view?.linked ||
                view.muted != state.value.view?.muted ||
                now - (session.snapshot?.optLong("now") ?: 0L) > 300000
        ) {
            // Store the last verified schedule for offline viewing, excluding short-lived codes and
            // tokens.
            session.snapshot = redact(reply)
            vault.store(session.encode())
        }
        state.update {
            it.copy(
                server = session.server,
                view = view,
                ready = true,
                offline = false,
                issue = if (it.issue == "offline" || it.issue == "clock") "" else it.issue,
                grants = session.grants,
                paused = paused,
                lastUpdate = now,
                leaving = session.exits.size,
                contacts = session.contacts,
            )
        }
    }
}
