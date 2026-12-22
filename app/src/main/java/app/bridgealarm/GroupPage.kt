package app.bridgealarm

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** This warning belongs to the current device. It never changes anyone’s schedule receipt. */
internal fun LazyListScope.localGroupAccess(a: MainActivity, device: DeviceStatus) {
    val step = device.groupAlarmStep ?: return
    val access = step.access(device)
    item(key = "local-alarm-access") {
        Panel {
            Info(
                if (step == SetupStep.TIMING) Icons.Outlined.AlarmOff
                else Icons.Outlined.PhonelinkLock,
                tr("On this phone", "En este teléfono"),
                access.explanation,
                warm = true,
            )
            SoftButton({ access.request(a) }, Modifier.fillMaxWidth()) {
                Text(access.action)
            }
        }
    }
}

@Composable
internal fun GroupPage(
    a: MainActivity,
    data: ViewData,
    device: DeviceStatus,
    toAlarms: () -> Unit,
) {
    val service = a.groups()
    val mode by service.access.mode.collectAsStateWithLifecycle()
    if (pinned(BuildConfig.SHARING_ORIGIN) && !mode.connected) {
        FamilyMode(a, mode, toAlarms)
        return
    }
    val state by service.state.collectAsStateWithLifecycle()
    val view = state.view
    var selected by rememberSaveable { mutableStateOf("") }
    var account by remember { mutableStateOf(false) }
    val profiles = remember(a) { AccountProfileStore(a) }
    val revision by profiles.revision.collectAsStateWithLifecycle()
    val own = remember(revision, view?.uid) { view?.let { profiles.readOwn(it.uid) } }
    val draft = a.groupDraft
    val pending by service.pending.collectAsStateWithLifecycle()
    LaunchedEffect(state.ready, view?.uid, view?.restricted) {
        if (state.ready) draft.resetFor(view?.takeUnless { it.restricted }?.uid.orEmpty())
    }
    val group = view?.group(selected)
    val peer = group?.takeIf { !it.organizerView }?.other(view.me).orEmpty()
    val peerProfile =
        remember(revision, view?.uid, peer) {
            val uid = view?.uid.orEmpty()
            peer.takeIf { it.isNotBlank() && uid.isNotBlank() }?.let { profiles.readPeer(uid, it) }
        }
    val current = draft.form.takeIf { draft.owner == view?.uid }
    val change: (ReviewChange) -> Unit = { r ->
        service.dismiss()
        draft.review = pending?.change ?: r
    }
    val open: (GroupForm) -> Unit = { f ->
        service.dismiss()
        if (pending == null) draft.form = f else draft.review = pending?.change
    }
    val close: () -> Unit = {
        if (!state.saving) draft.form = null
    }
    BackHandler(group != null) { selected = "" }
    if (view != null && pinned(state.server) && account)
        AccountSheet(a, state, view) { account = false }
    if (view != null && !view.restricted && pinned(state.server) && draft.owner == view.uid) {
        if (current != null)
            key(current.what, current.group?.id, current.alarm?.id, current.feed?.id) {
                when (current.what) {
                    "invite",
                    "members" -> InviteEditor(view, current.group, close, change)
                    "rights" -> MemberEditor(checkNotNull(current.group), close, change)
                    "alarm",
                    "friend" -> SharedAlarmEditor(a, view, current, close, change)
                    "calendar" -> ConnectCalendarEditor(a, view.me, data, current, close, change)
                }
            }
        GroupConfirmation(a, view, state, draft, pending, service::dismiss) { review ->
            service.confirm(review) { ok -> draft.completed(review, ok) }
        }
    }
    val key = group?.id ?: view?.uid ?: ""
    val list = remember(key) { LazyListState() }
    LaunchedEffect(state.issue) {
        if (state.issue.isNotBlank() && view != null) list.scrollToItem(0)
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 620.dp).fillMaxSize().imePadding(),
            state = list,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (group != null)
                        IconButton({ selected = "" }) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                tr("All groups", "Todos los grupos"),
                            )
                        }
                    Column(Modifier.weight(1f)) {
                        Heading(
                            group?.name ?: tr("Alarm groups", "Grupos"),
                            when {
                                group?.organizerView == true ->
                                    tr("Organized by you", "Tú organizas")
                                group != null -> group.people()
                                else ->
                                    view?.let {
                                        own?.displayName?.takeIf { n -> n.isNotBlank() }
                                            ?.let { n -> "$n · @${it.me}" } ?: ("@" + it.me)
                                    }
                            },
                        )
                        if (peerProfile != null && !peerProfile.isEmpty)
                            Box(Modifier.padding(top = 8.dp)) { ProfileLine(peerProfile, peer) }
                        if (group == null && view?.premium == true)
                            PremiumBadge(Modifier.padding(top = 8.dp))
                    }
                    if (group == null) HelpButton(a, Destination.GROUPS)
                    if (view != null && pinned(state.server)) {
                        IconButton({ service.refresh() }) {
                            Icon(Icons.Outlined.Refresh, tr("Sync now", "Sincronizar ahora"))
                        }
                        val label = tr("Account", "Cuenta")
                        FilledTonalIconButton(
                            { account = true },
                            Modifier.semantics { contentDescription = label },
                        ) {
                            when {
                                own != null && !own.isEmpty ->
                                    ProfileAvatar(own, view.me, 36.dp, premium = view.premium)
                                view.premium ->
                                    PremiumAvatarRing(
                                        Modifier.size(36.dp),
                                        ringWidth = 2.dp,
                                        gap = 1.dp,
                                    ) {
                                        Box(
                                            Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Outlined.PersonOutline, null)
                                        }
                                    }
                                else -> Icon(Icons.Outlined.PersonOutline, null)
                            }
                        }
                    }
                }
            }
            if (group == null) guideItem(a, Destination.GROUPS)
            if (!state.ready) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (view == null) item { SignIn(a, state) }
            else if (!pinned(state.server)) item { PreviousService(a) }
            else if (view.restricted) {
                item { RestrictedAccount { account = true } }
                if (state.issue.isNotEmpty()) item { GroupProblem(a, state) }
            } else {
                if (state.saving) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                pending?.let { saved ->
                    if (!state.saving && draft.review == null)
                        item {
                            Panel {
                                Text(
                                    tr("A save needs checking", "Falta comprobar un cambio"),
                                    style = type.titleMedium,
                                )
                                Hint(saved.change.title)
                                Action(tr("Review previous save", "Revisar guardado anterior")) {
                                    draft.review = saved.change
                                }
                            }
                        }
                }
                if (state.issue.isNotEmpty() && !(state.issue == "offline" && state.leaving > 0))
                    item { GroupProblem(a, state) }
                if (state.leaving > 0)
                    item {
                        Hint(
                            tr(
                                "Removed on this phone. Your departure is waiting to sync. Reconnect before signing out.",
                                "Se retiró de este teléfono. Falta avisar al otro teléfono de tu salida. Conéctate antes de cerrar la sesión.",
                            ),
                        )
                    }
                if (view.muted && group == null)
                    item {
                        Hint(
                            tr(
                                "New invitations are muted. Change this in Account.",
                                "Las invitaciones nuevas están silenciadas. Puedes cambiarlas en Cuenta.",
                            ),
                        )
                    }
                if (state.offline)
                    item {
                        Hint(
                            tr("Offline · Last check", "Sin conexión · Última revisión") +
                                " · " +
                                a.stamp(state.lastUpdate),
                        )
                    }
                localGroupAccess(a, device)
                if (group != null) {
                    groupDetails(a, view, group, data, state, open, change)
                    if (group.joined)
                        item(key = "private-transfer") {
                            PrivateTools(a, view, group, own ?: AccountProfile(), profiles)
                        }
                } else {
                    item {
                        Action(tr("New group", "Nuevo grupo"), Icons.Outlined.GroupAdd) {
                            open(GroupForm("invite"))
                        }
                    }
                    if (view.groups.isEmpty())
                        item {
                            Panel {
                                Info(
                                    Icons.Outlined.WbTwilight,
                                    tr("Plan together", "Organícense juntos"),
                                    tr(
                                        "Create a group or ask a friend to invite @${view.me}. You’ll see invitations here.",
                                        "Crea un grupo o pide a un amigo que invite a @${view.me}. Aquí aparecerán tus invitaciones.",
                                    ),
                                )
                                HorizontalDivider()
                                Hint(
                                    tr(
                                        "Invite up to nine people. Each person accepts once and controls snooze and stop on their own phone.",
                                        "Invita hasta a nueve personas. Cada una acepta una vez y decide cuándo posponer o parar en su teléfono.",
                                    ),
                                )
                            }
                        }
                    items(view.groups.sortedBy { it.joined }, key = { it.id }) { g ->
                        GroupSummary(a, view, g, { selected = g.id }, change, profiles, revision)
                    }
                    item {
                        Hint(
                            tr(
                                "Checks while Alarmoment is open and periodically in the background. Open the app on every phone for urgent changes.",
                                "Se sincroniza con Alarmoment abierto y periódicamente en segundo plano. Para cambios urgentes abre la app en cada teléfono.",
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupSummary(
    a: MainActivity,
    view: SharedView,
    g: AlarmGroup,
    open: () -> Unit,
    review: (ReviewChange) -> Unit,
    profiles: AccountProfileStore,
    revision: Int,
) {
    val mine = view.me == g.owner
    val other = g.other(view.me)
    val friend =
        remember(revision, view.uid, other, g.organizerView) {
            if (g.organizerView || other.isBlank()) null
            else profiles.readPeer(view.uid, other).takeUnless { it.isEmpty }
        }
    val upcoming = g.upcoming(view.me, a.wallTime)
    val next = upcoming.firstOrNull()
    val summary =
        when {
            g.organizerView -> g.rosterSummary()
            !g.joined && mine -> tr("Invitation sent to @$other", "Invitación enviada a @$other")
            !g.joined -> tr("@$other invited you", "@$other te invitó")
            else -> g.people()
        }
    Panel(Modifier.animateContentSize()) {
        Info(
            if (g.joined) Icons.Outlined.Group else Icons.Outlined.MailOutline,
            g.name,
            summary,
            !g.joined,
            art = if (g.joined) Artwork.PEOPLE else null,
        )
        if (friend != null) ProfileLine(friend, other)
        if (!g.organizerView && !g.joined && g.expires > 0L)
            Hint(tr("Expires", "Caduca") + " · " + a.stamp(g.expires))
        if (!g.joined && !mine) {
            Text(tr("Your permissions", "Tus permisos"), style = type.titleSmall)
            Hint(rightsText(g.grants))
            if (next == null) Hint(tr("No upcoming group alarms", "No hay alarmas próximas"))
            else for (alert in upcoming.take(4)) SharedTimeLabel(a, alert)
            Hint(
                if (g.team)
                    tr(
                        "Only @$other manages this group and sees your time zone and alarm status. Other guests can’t see you. Leave anytime.",
                        "Solo @$other gestiona el grupo y ve tu zona horaria y el estado de tu alarma. Los demás invitados no te ven. Puedes salir cuando quieras.",
                    )
                else
                    tr(
                        "Join once. Every group alarm will ring on both phones. Leave at any time.",
                        "Únete una vez. Todas las alarmas del grupo sonarán en ambos teléfonos. Puedes salir cuando quieras.",
                    ),
            )
            Action(tr("Join group", "Unirme al grupo")) {
                val events = g.events.filter { it.at > System.currentTimeMillis() }
                review(
                    ReviewChange(
                        tr("Join ${g.name}?", "¿Unirte a ${g.name}?"),
                        if (g.team)
                            tr(
                                "Join @$other’s group for current and future alarms. Only the organizer sees your username, time zone and alarm status. Stop, snooze or leave independently.\n\n",
                                "Únete al grupo de @$other para recibir alarmas actuales y futuras. Solo quien organiza ve tu usuario, zona horaria y estado de alarma. Puedes parar, posponer o salir.\n\n",
                            ) + events.joinToString("\n") { a.stamp(it.at) + " · " + it.caption() }
                        else
                            tr(
                                "${g.people()} share time zones and receive current and future alarms. You snooze and stop independently. Leave at any time.\n\n",
                                "${g.people()} comparten zonas horarias y reciben las alarmas actuales y futuras. Cada uno puede posponer, parar o salir.\n\n",
                            ) +
                                rightsText(g.grants) +
                                "\n\n" +
                                events.joinToString("\n") { a.stamp(it.at) + " · " + it.caption() },
                        g.action("join", "phoneZone" to java.time.ZoneId.systemDefault().id),
                        tr("Confirm join", "Confirmar unión"),
                    ),
                )
            }
            FlowRow {
                TextButton({
                    review(
                        ReviewChange(
                            tr("Decline invitation?", "¿Rechazar invitación?"),
                            tr(
                                "You won’t join ${g.name} with @$other. No alarms will be added.",
                                "No te unirás a ${g.name} con @$other. No se añadirán alarmas.",
                            ),
                            g.action("decline"),
                        ),
                    )
                }) {
                    Text(tr("Decline", "Rechazar"))
                }
                TextButton({ review(blockChange(view, g)) }) {
                    Text(tr("Block", "Bloquear"), color = colors.error)
                }
                TextButton({ review(reportChange(view, g)) }) {
                    Text(tr("Report and block", "Denunciar y bloquear"), color = colors.error)
                }
            }
        } else {
            val requests =
                g.checks.count { it.by != view.me && it.state in listOf("pending", "accepted") }
            if (requests > 0)
                Text(
                    tr("Friend check-ins · $requests", "Retos con amigos · $requests"),
                    color = colors.primary,
                )
            if (next != null) {
                HorizontalDivider()
                SharedTimeLabel(a, next)
                if (g.joined) DeliverySummary(a, g, next.event)
            }
            SoftButton(open, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(tr("Open group", "Abrir grupo"))
            }
        }
    }
}

internal fun reportChange(
    view: SharedView,
    g: AlarmGroup,
    other: String = g.other(view.me),
): ReviewChange {
    return ReviewChange(
        tr("Report and block @$other?", "¿Denunciar y bloquear a @$other?"),
        tr(
            "End your connection with @$other across all groups and prevent new invitations. Alarmoment keeps both usernames, a report of abuse and the time for up to 30 days. No messages or calendar details are attached.",
            "Finaliza la conexión con @$other en todos los grupos e impide nuevas invitaciones. Alarmoment guarda los usuarios, una denuncia de abuso y la hora por hasta 30 días. No se adjuntan mensajes ni datos del calendario.",
        ),
        g.action("block", "report" to "abuse").apply { if (g.organizerView) put("member", other) },
    )
}

internal fun blockChange(
    view: SharedView,
    g: AlarmGroup,
    other: String = g.other(view.me),
): ReviewChange {
    return ReviewChange(
        tr("Block @$other?", "¿Bloquear a @$other?"),
        tr(
            "Ends your connection with @$other in every group and prevents new invitations. Other guests keep their alarms.",
            "Termina la conexión con @$other en todos los grupos y evita nuevas invitaciones. Los demás conservan sus alarmas.",
        ),
        g.action("block").apply { if (g.organizerView) put("member", other) },
    )
}

/** Local-only tools for one friend: an encrypted note or card, and a nickname and picture. */
@Composable
private fun PrivateTools(
    a: MainActivity,
    view: SharedView,
    group: AlarmGroup,
    own: AccountProfile,
    profiles: AccountProfileStore,
) {
    val other = group.takeIf { !it.organizerView }?.other(view.me).orEmpty()
    var transfer by remember { mutableStateOf(false) }
    var nickname by remember { mutableStateOf(false) }
    if (transfer)
        PrivateTransferDialog(
            a,
            view.me,
            own,
            other,
            { handle, card ->
                val known = profiles.readPeer(view.uid, handle)
                profiles.savePeer(
                    view.uid,
                    handle,
                    known.copy(
                        displayName = card.displayName.ifBlank { known.displayName },
                        avatarArt = card.avatarArt ?: known.avatarArt,
                    ),
                )
            },
        ) {
            transfer = false
        }
    if (nickname && other.isNotBlank())
        ProfileEditorDialog(
            a,
            tr("Friend nickname & picture", "Apodo e imagen del amigo"),
            profiles.readPeer(view.uid, other),
            other,
            profiles.peerKey(view.uid, other),
            { profiles.savePeer(view.uid, other, it) },
        ) {
            nickname = false
        }
    Panel {
        Info(
            Icons.Outlined.Lock,
            tr("Private between you", "Privado entre ustedes"),
            tr(
                "Only on your phones. Alarmoment’s server never sees these.",
                "Solo en sus teléfonos. El servidor de Alarmoment nunca los ve.",
            ),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SoftButton({ transfer = true }) {
                Text(tr("Private message / profile", "Mensaje o perfil privado"))
            }
            if (other.isNotBlank())
                SoftButton({ nickname = true }) {
                    Text(tr("Friend nickname & picture", "Apodo e imagen del amigo"))
                }
        }
    }
}
