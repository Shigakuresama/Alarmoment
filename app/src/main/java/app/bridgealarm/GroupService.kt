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
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

fun Context.groups() = (applicationContext as BridgeApp).groups

data class GroupState(
    val server: String = BuildConfig.SHARING_ORIGIN,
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
    // The service can wake this phone when something changes.
    val reachable: Boolean = false,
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
    var pending: PendingReview? = null,
    // A group alarm is gone, and the phone has not been able to say so yet.
    var lost: Boolean = false,
    // The service's latest news at that time. The phone's own message is enough for all of it.
    var covered: Long = 0,
    // The group that the service did not let this person leave, until someone has read why.
    var refused: String = "",
    var memory: SyncMemory = SyncMemory(),
) {
    /** The memory as the phone has stored it. */
    var stored = memory
    /** Google's new address for this phone, until the service has it. */
    var address = ""

    fun encode(memory: SyncMemory) =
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
                "lost" to lost,
                "covered" to covered,
                "refused" to refused,
                "memory" to memory.encode(),
            )
            .also { if (snapshot != null) it.put("view", snapshot) }
            .also { if (pending != null) it.put("pending", pending?.encode()) }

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
                o.optJSONObject("pending")?.let(PendingReview::parse),
                o.optBoolean("lost"),
                o.optLong("covered"),
                o.optString("refused"),
                SyncMemory.parse(o.optJSONObject("memory")),
            )
    }
}

/**
 * One ordered worker owns the account and all network traffic. It never runs inside the alarm
 * queue, and a failed or partial network read cannot revoke any schedules.
 */
class GroupService internal constructor(private val app: Context) {
    internal val access = SharingAccess(app)
    /** The build of the phone tests has no service. They put one here that answers in its place. */
    internal var connection: (String) -> GroupConnection = { GroupConnection(it, access) }
    /** Google's messages. The phone tests put a stand-in here. */
    internal var push: PushChannel = GooglePush(app)
    private val Login.api
        get() = connection(server)

    internal fun checkConnection(server: String) = connection(server).check()

    internal fun connects(server: String) = connection(server).pinned

    /** Looks are planned by this clock. The phone tests move it ahead instead of waiting for hours. */
    internal var clock: () -> Long = System::currentTimeMillis

    val state = MutableStateFlow(GroupState(ready = !pinned(BuildConfig.SHARING_ORIGIN)))
    internal val pending = MutableStateFlow<PendingReview?>(null)
    private val serial = Executors.newSingleThreadExecutor()
    // Suggestions run beside sync, so a slow answer never delays a group or an alarm. The second
    // thread keeps automatic phrases from delaying what a person asks for.
    private val suggestions = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private val refreshQueue = GroupRefreshQueue(serial, ::syncNow)
    private val saving = AtomicBoolean()
    private val vault by lazy { SessionVault(app) }
    private val restore by lazy { AndroidRestore(app, access) }
    private val checkedRestore = AtomicBoolean()
    private var loaded = false
    private var login: Login? = null
    private var planned = 0L
    // When this phone last registered with Google, for the service and by itself.
    private var registered = 0L
    private var kept = 0L
    private val published = mutableMapOf<String, Long>()

    private fun load() {
        if (!access.allowed) throw RemoteError("personal")
        if (loaded) return
        val session = vault.load()?.let(Login::read)
        val cached =
            session
                ?.snapshot
                ?.let(SharedView::parse)
                ?.excluding(session.exits.keys)
                ?.settled(System.currentTimeMillis())
        app.engine().premium(cached?.premium == true)
        if (cached != null && session.exits.isNotEmpty()) {
            app.engine().useGroups(cached).get(20, TimeUnit.SECONDS)
            GroupNotices.sync(app, cached)
        }
        login = session
        pending.value = session?.pending
        loaded = true
        state.value =
            GroupState(
                server = session?.server ?: state.value.server,
                view = cached,
                ready = true,
                offline =
                    session != null &&
                        (session.memory.behind || session.memory.lookDue(clock())),
                issue =
                    when {
                        session == null -> if (vault.ended) "session" else ""
                        cached?.keeps(session.refused) == true -> "locked"
                        else -> ""
                    },
                grants = session?.grants.orEmpty(),
                lastUpdate = cached?.now ?: 0,
                leaving = session?.exits?.size ?: 0,
                contacts = session?.contacts.orEmpty(),
                reachable = session?.memory?.reachable == true,
            )
        if (session != null)
            runCatching {
                GroupJob.watch(app, session.api.pinned, session.memory.behind)
                if (session.api.pinned) plan(session)
            }
    }

    /** If Android ends the app before a visit is [over], the next one has to look again. */
    private fun save(s: Login, over: Boolean = true) {
        val memory = if (over) s.memory else s.memory.copy(due = 0L)
        vault.store(s.encode(memory))
        s.stored = memory
    }

    // Android forgets alarms after a restart, so every new process plans the next look again.
    private fun plan(s: Login) {
        val due = s.memory.due
        // A moment later is fine, but a look that comes too early finds nothing to do.
        if (due <= clock() || planned - due in 0L..60_000L) return
        LookReceiver.arm(app, due)
        planned = due
    }

    // A new device must make its own local choice before we ask Android for a transfer.
    fun restoreOnLaunch() {
        if (app.unlocked()) serial.execute { if (!vault.exists()) sayGoodbye() }
        val origin = BuildConfig.SHARING_ORIGIN
        if (
            !access.allowed ||
                !pinned(origin) ||
                !app.unlocked() ||
                !checkedRestore.compareAndSet(false, true)
        )
            return
        serial.execute {
            try {
                load()
                val current = login
                if (current == null) {
                    restore.recover(origin) { transfer -> consumeTransfer(origin, transfer) }
                } else if (pinned(current.server)) protect(current, fresh = false)
            } catch (_: Exception) {
                // Ordinary sync handles vault errors. Never replace an unreadable local account.
            }
        }
    }

    private fun consumeTransfer(origin: String, transfer: String) {
        serial.execute {
            if (!access.allowed || login != null || saving.get() || !app.unlocked()) return@execute
            try {
                val reply =
                    connection(origin)
                        .send(
                            payload("action" to "restore", "transfer" to transfer, "next" to true),
                        )
                require(reply.getBoolean("restored"))
                start(origin, reply)
            } catch (error: RemoteError) {
                if (error.kind == "restore_expired") restore.clear()
            } catch (_: Exception) {
                // No automatic replay. An interrupted move leaves interactive sign-in available.
            }
        }
    }

    private fun protect(session: Login, fresh: Boolean) {
        restore.protect(session.server, session.uid, fresh) {
            session.api
                .send(payload("action" to "prepareRestore"), session.token)
                .getString("transfer")
        }
    }

    /** Google forgets this phone too, now or once there is a connection. */
    private fun sayGoodbye(done: (gone: Boolean) -> Unit = {}) =
        push.stop { gone ->
            if (!gone) GroupJob.retry(app)
            done(gone)
        }

    private fun clear(issue: String = "", ended: Boolean = false) {
        app.engine().useGroups(null).get(20, TimeUnit.SECONDS)
        app.engine().premium(false)
        GroupNotices.sync(app, null)
        runCatching { GroupJob.watch(app, false) }
        restore.clear()
        vault.clear(ended)
        login = null
        pending.value = null
        loaded = true
        planned = 0L
        registered = 0L
        kept = 0L
        published.clear()
        sayGoodbye()
        state.value = GroupState(ready = true, issue = issue)
        if (ended) GroupNotices.signedOut(app)
    }

    private fun failure(error: Exception) {
        val code =
            when (error) {
                is RemoteError -> error.kind
                is IOException -> "offline"
                else -> "local"
            }
        Log.w("Alarmoment", "Group operation failed (${error.javaClass.simpleName})")
        if (code == "session") {
            // A page can also ask for something when nobody is signed in. That ends nothing.
            if (login != null) clear(code, ended = true)
            else state.update { it.copy(ready = true, issue = code) }
            return
        }
        if (code == "stale" || code == "missing" || code == "permission" || code == "unavailable")
            login?.let { s ->
                try {
                    update(s, fetch(s))
                } catch (e: Exception) {
                    fallBehind(s, e)
                }
            }
        state.update {
            it.copy(
                ready = true,
                offline = it.offline || code == "offline" || code == "clock",
                issue = code,
            )
        }
    }

    fun dismiss() {
        val closed = state.getAndUpdate { it.copy(issue = "") }.issue
        // The sign-in can end while someone closes another message. That one is still unread.
        if (closed != "session" && closed != "locked") return
        serial.execute {
            val s = login
            if (closed == "locked") {
                if (s == null || s.refused.isEmpty()) return@execute
                s.refused = ""
                runCatching { save(s) }
                // A visit that was under way has just said it once more.
                state.update { if (it.issue == closed) it.copy(issue = "") else it }
            } else if (loaded && s == null && vault.ended) {
                vault.clear()
                GroupNotices.sync(app, null)
            }
        }
    }

    /** A restart and an update of the app remove every notification, read or not. */
    fun remind() {
        if (access.allowed && vault.ended) GroupNotices.signedOut(app)
    }

    /** Asks the service what is new. */
    fun refresh(scheduleChanged: Boolean = false, done: (() -> Unit)? = null) {
        if (access.allowed && app.unlocked()) refreshQueue.request(scheduleChanged, done)
        else done?.invoke()
    }

    /**
     * Every phone that wakes the service costs as much as all of them at once. So whatever happens
     * on this phone comes here, and the service only hears of it if it is news for a group, or if it
     * is time to look anyway.
     */
    fun tell(scheduleChanged: Boolean = true, done: (() -> Unit)? = null) {
        if (access.allowed && app.unlocked()) refreshQueue.tell(scheduleChanged, done)
        else done?.invoke()
    }

    /** Asks the service what is new, for as long as Android waits. Says whether something is undone. */
    internal fun catchUp(done: (undone: Boolean) -> Unit) =
        refresh(scheduleChanged = true) {
            serial.execute {
                val s = login
                if (s != null) done(s.memory.behind)
                // Nobody is signed in, so the only thing left to do is at Google.
                else if (loaded || !access.allowed) sayGoodbye { gone -> done(!gone) }
                else done(false)
            }
        }

    /** Google's address for this phone. It comes after every registration, mostly unchanged. */
    internal fun reached(address: String) {
        // Older Google Play services answer with something that the service can't use.
        if (!address.matches(Regex("[\\w-]{16,64}"))) return
        serial.execute {
            val s = runCatching { load(); login }.getOrNull()
            if (s == null || address == s.memory.address) return@execute
            s.address = address
            refresh(scheduleChanged = true)
        }
    }

    /** What the service should know about messages to this phone: an address, or "" for none. */
    private fun addressNews(s: Login) =
        s.address.ifEmpty { if (s.memory.address.isNotEmpty() && !push.available) "" else null }

    /** The service says whether it can reach this phone, and if not, how to register for that. */
    private fun follow(s: Login, reply: JSONObject) {
        s.memory = s.memory.copy(reachable = reply.opt("push") == true)
        val offer = PushOffer.read(reply, app.packageName) ?: return
        if (!push.available || recent(registered)) return
        registered = clock()
        // If the service had an address, Google no longer delivers to it.
        push.start(offer, fresh = s.memory.address.isNotEmpty())
    }

    /** Google forgets a phone that it does not hear from for months. */
    private fun keepAddress() {
        if (!push.available || recent(registered) || recent(kept)) return
        kept = clock()
        push.keep()
    }

    /** Google does not have to hear the same more than once an hour. */
    private fun recent(time: Long) = clock() - time in 0 until 3_600_000L

    /** Something that the service should hear from this phone. */
    private fun news(s: Login, view: SharedView, report: JSONArray): Boolean {
        val data = app.engine().data.value
        val now = System.currentTimeMillis()
        val groups = view.groups.filter { it.joined }
        return s.exits.isNotEmpty() ||
            addressNews(s) != null ||
            s.memory.unheard(report) ||
            (s.memory.held && data.ringing.isEmpty()) ||
            (groups.isNotEmpty() && s.memory.zone != ZoneId.systemDefault().id) ||
            AccountabilityLock.pendingReports(app).any {
                it.ownerUid.isEmpty() || it.ownerUid == s.uid
            } ||
            app.engine().prefs.all.keys.any { it.startsWith(resultsOf(s)) } ||
            groups.any { g ->
                s.grants.any { grant ->
                    g.feeds.any { it.by == view.me && it.id == grant.feed && it.rule == grant.rule } &&
                        grant.moved(g, data, now)
                }
            }
    }

    /** Also brings the alarms here up to date with the groups that this phone knows. */
    private fun worthAVisit(s: Login, reach: Reach): Boolean {
        val view = state.value.view?.settled(System.currentTimeMillis())
        val news =
            view == null ||
                news(s, view, app.engine().useGroups(view).get(20, TimeUnit.SECONDS))
        // A failed visit is repeated by its own job. Only something new here tries again sooner.
        return s.memory.lookDue(clock()) || (news && (reach == Reach.TELL || !s.memory.behind))
    }

    /**
     * Puts the alarms of [view] on this phone. Every later look starts from the view that the phone
     * remembers, so it has to be this one, even if the connection breaks before the visit is over.
     */
    private fun adopt(
        s: Login,
        reply: JSONObject,
        view: SharedView,
        change: JSONObject?,
        store: Boolean = view.groups != state.value.view?.groups,
    ): JSONArray {
        val known = state.value.view
        // The phone looks for itself: the service forgets its news after a week, and a restricted
        // account gets none.
        if (
            known
                ?.excluding(known.endedBy(change))
                ?.lostAlarms(view, System.currentTimeMillis()) == true
        ) {
            s.lost = true
            s.covered = view.notices.maxOfOrNull { it.seq } ?: s.covered
        }
        if (store) {
            s.snapshot = redact(reply)
            save(s, over = false)
            state.update { it.showing(s, view) }
        }
        return app.engine().useGroups(view).get(20, TimeUnit.SECONDS)
    }

    /** What the service has just said. */
    private fun GroupState.showing(s: Login, view: SharedView) =
        copy(
            server = s.server,
            view = view,
            ready = true,
            grants = s.grants,
            lastUpdate = System.currentTimeMillis(),
            leaving = s.exits.size,
            contacts = s.contacts,
        )

    /** Nothing covers an alarm, and only a notification that Android really shows settles a loss. */
    private fun announceLoss(s: Login): Boolean {
        val told =
            s.lost && app.engine().data.value.ringing.isEmpty() && GroupNotices.lost(app)
        if (told) s.lost = false
        return told
    }

    private fun fallBehind(s: Login, error: Exception) {
        // Another visit can't help a phone with a wrong clock. Setting it right starts one.
        if ((error as? RemoteError)?.kind == "clock") GroupJob.settled(app)
        else GroupJob.retry(app)
        val now = clock()
        val due = if (s.memory.lookDue(now)) now + SLOW_LOOK else s.memory.due
        s.memory = s.memory.copy(behind = true, due = withAnswers(due, state.value.view))
        if (s.memory != s.stored) runCatching { save(s) }
        plan(s)
    }

    /** The next look at [due], or sooner if a friend's answer is still missing. */
    private fun withAnswers(due: Long, view: SharedView?) =
        minOf(due, view?.answerDue(clock()) ?: Long.MAX_VALUE)

    private fun syncNow(reach: Reach) {
        // Access can change while a receipt update waits behind an earlier network call.
        if (!access.allowed || !app.unlocked()) return
        try {
            load()
            val active = login ?: return
            if (!active.api.pinned) {
                state.update { it.copy(offline = true, issue = "previous_server") }
                return
            }
            if (reach != Reach.ASK && !worthAVisit(active, reach)) return
            val routine = active.memory.lookDue(clock())
            state.update { it.copy(syncing = true) }
            val snapshot = fetch(active)
            update(active, snapshot)
            if (routine) keepAddress()
        } catch (e: Exception) {
            failure(e)
            login?.let { fallBehind(it, e) }
        } finally {
            // An alarm can be gone from this phone before a visit is over, or while another one
            // rings. No visit is needed to say so.
            runCatching { login?.let { if (announceLoss(it)) save(it) } }
            state.update { it.copy(syncing = false) }
        }
    }

    /** If the answer to a change gets lost, only another visit shows what the service made of it. */
    private fun submit(
        done: (Boolean) -> Unit,
        changes: Boolean = true,
        action: () -> Unit,
    ) {
        if (!access.allowed || !app.unlocked() || !saving.compareAndSet(false, true)) {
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
                if (changes && e !is RemoteError) login?.let { fallBehind(it, e) }
            } finally {
                saving.set(false)
                state.update { it.copy(saving = false) }
                main.post { done(ok) }
            }
        }
    }

    /**
     * Use the same adult session as Groups without saving the ciphertext in its shared snapshot.
     */
    internal fun backupRequest(owner: String, request: JSONObject, done: (JSONObject?) -> Unit) {
        var reply: JSONObject? = null
        submit(
            { ok -> done(reply.takeIf { ok && access.allowed && state.value.view?.uid == owner }) },
            changes = false,
        ) {
            val session = login?.takeIf { it.uid == owner } ?: throw RemoteError("session_changed")
            reply = session.api.send(request, session.token)
        }
    }

    private fun fetch(
        s: Login,
        receipts: JSONArray? = null,
        view: SharedView? = state.value.view,
    ): JSONObject {
        val zone = ZoneId.systemDefault().id.takeIf { view?.groups?.any { it.joined } == true }
        val address = addressNews(s)
        val reply =
            s.api.send(
                payload("action" to "sync", "after" to s.last, "next" to true).apply {
                    if (receipts != null) put("receipts", receipts)
                    if (zone != null) put("zone", zone)
                    if (address != null) put("push", address)
                },
                s.token,
            )
        s.memory =
            s.memory.copy(
                due = nextLook(reply, clock()),
                zone = zone ?: s.memory.zone,
                address = address ?: s.memory.address,
            )
        s.address = ""
        follow(s, reply)
        plan(s)
        return reply
    }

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
                    "terms" to if (register) GROUP_TERMS else "",
                    "next" to true,
                )
            start(url, connection(url).send(body))
        }

    internal fun googleStart(server: String, callback: (GoogleChallenge?) -> Unit) {
        var challenge: GoogleChallenge? = null
        submit({ callback(challenge) }, changes = false) {
            val active = login
            val url = endpoint(server) ?: throw RemoteError("server")
            if (!pinned(url)) throw RemoteError("previous_server")
            require(active == null || active.server == url)
            val response =
                connection(url).send(payload("action" to "googleChallenge"), active?.token)
            challenge = GoogleChallenge(response.getString("clientId"), response.getString("nonce"))
        }
    }

    internal fun googleFinish(
        server: String,
        name: String,
        credential: String,
        linking: Boolean,
        register: Boolean,
    ) =
        submit({}) {
            val url = endpoint(server) ?: throw RemoteError("server")
            val active = login
            if (!pinned(url)) throw RemoteError("previous_server")
            require((active != null) == linking && (active == null || active.server == url))
            val reply =
                connection(url)
                    .send(
                        payload(
                            "action" to "google",
                            "name" to name.trim(),
                            "credential" to credential,
                            "terms" to if (register) GROUP_TERMS else "",
                            "confirm" to true,
                            "next" to true,
                        ),
                        active?.token,
                    )
            if (active == null) start(url, reply) else update(active, reply)
        }

    private fun start(url: String, reply: JSONObject) {
        val user = SharedView.parse(reply)
        val s = Login(url, user.uid, reply.getString("token"))
        s.memory = SyncMemory(due = nextLook(reply, clock()))
        save(s)
        login = s
        runCatching {
            GroupJob.watch(app, true)
            plan(s)
        }
        follow(s, reply)
        update(s, reply)
        protect(s, fresh = true)
    }

    // Turning off sharing must also work when the phone has no connection.
    internal fun turnOff(done: (Boolean) -> Unit) {
        if (!access.allowed) {
            done(access.disable())
            return
        }
        signOut(disable = true, done = done)
    }

    fun signOut(delete: Boolean = false, disable: Boolean = false, done: (Boolean) -> Unit = {}) =
        submit(done) {
            val s = login
            val deletedUid = s?.uid.orEmpty()
            if (delete) {
                requireNotNull(s).api.send(groupAction("closeAccount"), s.token)
            } else if (s != null && s.api.pinned) {
                runCatching { s.api.send(groupAction("logout"), s.token) }
            }
            clear()
            if (delete && deletedUid.isNotEmpty()) AccountProfileStore(app).clearOwn(deletedUid)
            if (disable) check(access.disable())
        }

    /**
     * Asks for a premium suggestion for the signed-in adult. The callback runs on the main thread
     * with the reply, or with the reason there is none. Instrumented tests replace the service.
     */
    internal var suggest: (JSONObject, (JSONObject?, String) -> Unit) -> Unit = ::askService

    // Answers wait here, not in a screen: rotating or leaving must not lose one that was counted.
    internal val answers = MutableStateFlow(emptyMap<Long, AiAnswer?>())
    private var lastAsk = System.currentTimeMillis()

    /** [suggest], with the answer kept under the returned number until [forget]. */
    internal fun ask(request: JSONObject): Long {
        val id = ++lastAsk
        answers.update { it + (id to null) }
        suggest(request) { reply, issue ->
            answers.update { if (id in it) it + (id to AiAnswer(reply, issue)) else it }
        }
        return id
    }

    internal fun forget(id: Long) = answers.update { it - id }

    private fun askService(request: JSONObject, done: (JSONObject?, String) -> Unit) {
        fun finish(reply: JSONObject?, issue: String) {
            main.post { done(reply, issue) }
        }
        if (!access.allowed || !app.unlocked()) return finish(null, "session")
        serial.execute {
            val session = runCatching { load(); login }.getOrNull()
            when {
                session == null -> finish(null, "session")
                !pinned(session.server) -> finish(null, "previous_server")
                else ->
                    suggestions.execute {
                        try {
                            val connection = GroupConnection(session.server, access, 30000)
                            finish(connection.send(request, session.token), "")
                        } catch (error: RemoteError) {
                            // The grant or the session changed. Sync updates what the app shows.
                            if (error.kind == "premium" || error.kind == "session") refresh()
                            finish(null, error.kind)
                        } catch (_: IOException) {
                            finish(null, "offline")
                        } catch (_: Exception) {
                            finish(null, "local")
                        }
                    }
            }
        }
    }

    // Short-lived check-in codes never enter the saved draft.
    fun mutate(body: JSONObject, done: (Boolean) -> Unit = {}) {
        val uid = state.value.view?.uid
        submit(done) {
            val s = login ?: throw RemoteError("session")
            require(s.uid == uid)
            update(s, s.api.send(body, s.token))
        }
    }

    private fun rememberPending(s: Login, next: PendingReview?) {
        val previous = s.pending
        s.pending = next
        try {
            save(s)
            pending.value = next
        } catch (e: Exception) {
            s.pending = previous
            throw e
        }
    }

    private fun resolve(s: Login, prior: PendingReview): Boolean {
        val status = s.api.send(prior.checkRequest(), s.token)
        val applied = status.getBoolean("applied")
        if (applied)
            prior.change.grant?.let { grant ->
                s.grants = s.grants.filterNot { it.rule == grant.rule } + grant
            }
        update(s, status, prior.change.body.takeIf { applied })
        rememberPending(s, null)
        if (!applied && prior.evidenceExpired(status.getLong("now")))
            throw RemoteError("unknown_save")
        return applied
    }

    internal fun confirm(change: ReviewChange, done: (Boolean) -> Unit) {
        val uid = state.value.view?.uid
        submit(done) {
            val s = login ?: throw RemoteError("session")
            require(s.uid == uid)
            val body = change.body
            if (body.optString("action") == "leave" && body.optString("scope") == "membership") {
                leaveHere(s, body)
                return@submit
            }
            s.pending?.let { prior ->
                if (prior.change.operation != change.operation) throw RemoteError("check_result")
                val applied = resolve(s, prior)
                if (!applied) throw RemoteError("not_saved")
                return@submit
            }
            if (change.isStale(checkNotNull(state.value.view))) throw RemoteError("stale")
            val grant = change.grant
            if (grant != null) {
                val latest = app.engine().data.value
                val reviewed =
                    body.items("entries") { SharedEntry(it.getString("key"), it.getLong("at")) }
                if (!grant.stillMatches(latest, reviewed, System.currentTimeMillis()))
                    throw RemoteError("calendar_changed")
            }
            val attempt = PendingReview(change, System.currentTimeMillis())
            rememberPending(s, attempt)
            val reply =
                try {
                    s.api.send(body, s.token)
                } catch (e: RemoteError) {
                    // Only a definitive rejection releases the operation. Network errors keep it.
                    rememberPending(s, null)
                    throw e
                } catch (e: IOException) {
                    if (!resolve(s, attempt)) throw RemoteError("not_saved")
                    return@submit
                }
            if (grant != null) s.grants = s.grants.filterNot { it.rule == grant.rule } + grant
            update(s, reply)
            rememberPending(s, null)
        }
    }

    fun setContact(id: String, number: String) =
        submit({}, changes = false) {
            require(dialNumber(number) == number)
            val active = checkNotNull(login)
            require(state.value.view?.group(id)?.joined == true)
            active.contacts =
                if (number.isEmpty()) active.contacts - id else active.contacts + (id to number)
            save(active)
            state.update { it.copy(contacts = active.contacts) }
        }

    // A membership exit is final on this phone as soon as the user confirms it.
    // Persist the immutable pair ID before withdrawing local clocks, then retry that same opt-out.
    private fun leaveHere(s: Login, body: JSONObject) {
        val id = body.getString("group")
        val before = checkNotNull(state.value.view)
        require(body.getBoolean("confirm") && before.group(id)?.joined == true)
        val now = System.currentTimeMillis()
        // Never remove a protected strict check-in locally; wait until the lock window ends.
        if (before.group(id)?.checks?.any { it.by == before.me && it.cancelLocked(now) } == true) {
            failure(RemoteError("locked"))
            return
        }
        s.exits = s.exits + (id to body.getString("op"))
        s.grants = s.grants.filterNot { it.group == id }
        s.contacts = s.contacts - id
        val view = before.excluding(s.exits.keys).settled(now)
        save(s)
        app.engine().useGroups(view).get(20, TimeUnit.SECONDS)
        GroupNotices.sync(app, view)
        state.update {
            it.copy(view = view, grants = s.grants, leaving = s.exits.size, contacts = s.contacts)
        }
        try {
            update(s, fetch(s))
        } catch (error: IOException) {
            failure(error)
            login?.let { fallBehind(it, error) }
        }
    }

    private fun finishExits(s: Login, initial: JSONObject, change: JSONObject?): JSONObject {
        var reply = initial
        fun settle(id: String) {
            s.exits = s.exits - id
            val view = SharedView.parse(reply).excluding(s.exits.keys)
            adopt(s, reply, view, change, store = true)
            GroupNotices.sync(app, view)
        }
        for ((id, op) in s.exits) {
            val group = SharedView.parse(reply).group(id)
            if (group != null) {
                val action = group.action("leave", "scope" to "membership").put("op", op)
                try {
                    reply = s.api.send(action, s.token)
                } catch (e: RemoteError) {
                    if (e.kind == "locked") {
                        // Roll back the queued exit so the protected alarm returns and cheat sync proceeds.
                        s.refused = id
                        settle(id)
                        continue
                    }
                    if (e.kind != "missing") throw e
                    reply = fetch(s)
                }
            }
            if (SharedView.parse(reply).group(id) == null) settle(id)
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
        if (!row.friend || row.strictAccountability || outcome !in listOf("skipped", "backup")) return
        app.engine().prefs.edit(commit = true) {
            putString("friend.${row.series}.${row.event}", outcome)
        }
        app.engine().audio.solved(row.id)
        app.engine().complete(row.id)
        if (app.unlocked()) refresh()
    }

    /** Partner only: "I'm still available", so the strict check-in stays locked. */
    fun confirmPartner(g: AlarmGroup, checkId: String, done: (Boolean) -> Unit = {}) =
        mutate(g.action("confirmPartner", "check" to checkId), done)

    /** Requester only: tell the service a strict check-in was bypassed. */
    fun reportCheat(g: AlarmGroup, checkId: String, reason: String, done: (Boolean) -> Unit = {}) {
        if (reason !in cheatReasons) return done(false)
        mutate(g.action("reportCheat", "check" to checkId, "reason" to reason), done)
    }

    /**
     * Leave a strict check-in on purpose. It counts as cheating: a 7-day banner here, and the
     * report waits on this phone until the service has it, even if it is offline now.
     */
    fun emergencyExit(row: Alarm, groupId: String, checkId: String) {
        if (!row.friend) return
        val ownerUid = row.series
        AccountabilityLock.start(app, row.id, checkId, groupId, ownerUid)
        AccountabilityLock.recordCheat(app, "emergency_exit")
        app.engine().audio.solved(row.id)
        app.engine().complete(row.id)
        if (app.unlocked()) refresh()
    }

    // Reports queued while offline, before first unlock, or after a restart caught at boot.
    private fun finishCheats(s: Login, initial: JSONObject): JSONObject {
        var reply = initial
        for (report in AccountabilityLock.pendingReports(app)) {
            if (report.ownerUid.isNotEmpty() && report.ownerUid != s.uid) continue
            val view = SharedView.parse(reply)
            val group = view.group(report.groupId)
            val check = group?.checks?.find { it.id == report.checkId && it.by == view.me }
            if (group == null || check == null || check.state == "cheated") {
                AccountabilityLock.reported(app, report.checkId)
                continue
            }
            try {
                reply =
                    s.api.send(
                        group.action(
                            "reportCheat",
                            "check" to report.checkId,
                            "reason" to report.reason,
                        ),
                        s.token,
                    )
                AccountabilityLock.reported(app, report.checkId)
            } catch (error: RemoteError) {
                // Keep queued on transient errors (rate limits, server errors, stale rev).
                if (error.kind in setOf("missing", "unavailable", "action", "personal"))
                    AccountabilityLock.reported(app, report.checkId)
            }
        }
        return reply
    }

    // The outcome of a friend check-in, until the service has it.
    private fun resultsOf(s: Login) = "friend.${s.uid}."

    private fun finishPending(s: Login, initial: JSONObject): JSONObject {
        val prefs = app.engine().prefs
        val prefix = resultsOf(s)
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

    /** [change] is what the person has just asked for. Nobody has to tell them what it ends. */
    private fun update(
        session: Login,
        initial: JSONObject,
        change: JSONObject? = session.pending?.change?.body,
    ) {
        var reply = initial
        fun read(): SharedView =
            SharedView.parse(reply)
                .also { require(it.uid == session.uid) }
                .excluding(session.exits.keys)
        val remoteNow = read().now
        if (!clockAgrees(remoteNow, System.currentTimeMillis())) throw RemoteError("clock")
        val known = state.value.view
        reply = finishExits(session, reply, change)
        reply = finishCheats(session, reply)
        reply = finishPending(session, reply)
        val data = app.engine().data.value
        val paused = mutableSetOf<String>()
        val now = System.currentTimeMillis()
        val before = read()
        for (g in before.groups.filter { it.joined }) for (f in
            g.feeds.filter { it.by == before.me }) {
            val grant = session.grants.find { it.feed == f.id && it.rule == f.rule }
            val entries = grant?.preview(data, now)
            if (entries == null || entries.size > MAX_SHARED_TIMES) {
                paused.add(f.id)
                continue
            }
            val checked = data.reports.getValue(grant.source).checkedAt
            if (published[f.rule] == checked) continue
            if (
                entries.associate { it.key to it.at } != g.sharedTimes(f.id, now) ||
                    checked - f.checked > 10 * 60 * 1000
            ) {
                reply = session.api.send(grant.publish(f, entries), session.token)
            }
            published[f.rule] = checked
        }
        var view = read()
        app.engine().premium(view.premium)
        // The banner outlives a reinstall: the service remembers it for this account.
        AccountabilityLock.rememberServer(app, view.cheatedUntil)
        var report = adopt(session, reply, view, change)
        // A group can change while this phone reports on it. Then the report has to match the change.
        for (round in 1..3) {
            val zone = session.memory.zone != ZoneId.systemDefault().id
            if (
                !session.memory.unheard(report) &&
                    !(zone && view.groups.any { it.joined }) &&
                    (report.length() == 0 || clock() - session.memory.toldAt in 0..300_000)
            )
                break
            for (start in 0 until maxOf(report.length(), 1) step 240) {
                val chunk = JSONArray()
                for (index in start until minOf(start + 240, report.length())) chunk.put(
                    report.get(index),
                )
                reply = fetch(session, chunk, view)
            }
            session.memory = session.memory.copy(told = report.lines(), toldAt = clock())
            val latest = read()
            val changed =
                view.groups.map { it.id to it.rev } != latest.groups.map { it.id to it.rev }
            view = latest
            app.engine().premium(view.premium)
            if (!changed) break
            report = adopt(session, reply, view, change)
        }
        val quiet = app.engine().data.value.ringing.isEmpty()
        val news = if (quiet) view.notices.filter { it.seq > session.last } else emptyList()
        val told = quiet && announceLoss(session)
        val others =
            news.filterNot { it.kind in GroupNotices.losses && it.seq <= session.covered }
        others
            .lastOrNull { it.kind == "invitation" || it.kind == "check_invite" }
            ?.let { GroupNotices.update(app, it) }
            ?: others.lastOrNull()?.let { GroupNotices.update(app, it) }
        session.last = maxOf(session.last, news.maxOfOrNull { it.seq } ?: 0L)
        GroupNotices.sync(app, view)
        session.contacts = session.contacts.filterKeys { view.group(it)?.joined == true }
        session.grants =
            session.grants.filter { grant ->
                view.group(grant.group)?.feeds?.any { it.rule == grant.rule } == true
            }
        // A confirmed restriction ends all memberships. Never replay an older invitation.
        if (view.restricted && session.pending != null) rememberPending(session, null)
        // An alarm holds them back. Another visit brings them again.
        val held = !quiet && view.notices.any { it.seq > session.last }
        session.memory = session.memory.copy(held = held)
        // What a visit could not settle won't be settled by the next one right away.
        val behind = news(session, view, report)
        val due = withAnswers(session.memory.due, view)
        session.memory = session.memory.copy(behind = behind, due = due)
        plan(session)
        if (behind) GroupJob.retry(app)
        // Whoever can leave after all has no use for the reason why they could not.
        val free = session.refused.isNotEmpty() && !view.keeps(session.refused)
        if (free) session.refused = ""
        if (
            session.snapshot == null ||
                view.restricted != known?.restricted ||
                view.restored != known?.restored ||
                view.groups != known?.groups ||
                news.isNotEmpty() ||
                told ||
                free ||
                view.linked != known?.linked ||
                view.muted != known?.muted ||
                view.premium != known?.premium ||
                !session.memory.matches(session.stored) ||
                now - (session.snapshot?.optLong("now") ?: 0L) > 300000
        ) {
            // Store the last verified schedule for offline viewing, excluding short-lived codes and
            // tokens.
            session.snapshot = redact(reply)
            save(session)
        }
        state.update {
            it.showing(session, view)
                .copy(
                    offline = false,
                    issue =
                        when {
                            free && it.issue == "locked" -> ""
                            it.issue !in listOf("", "offline", "clock") -> it.issue
                            session.refused.isNotEmpty() -> "locked"
                            else -> ""
                        },
                    paused = paused,
                    reachable = session.memory.reachable,
                )
        }
        // Last, because this visit can be that job. Android may end the app right after it.
        if (!behind) GroupJob.settled(app)
    }
}
