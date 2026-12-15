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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun WhileVisible(a: androidx.activity.ComponentActivity, fast: Boolean = false) {
    LaunchedEffect(a, fast) {
        a.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                a.groups().refresh()
                delay(if (fast) 4500 else 20000)
            }
        }
    }
}

@Composable
internal fun GroupPage(a: MainActivity, data: ViewData, device: DeviceStatus) {
    val service = a.groups()
    val state by service.state.collectAsStateWithLifecycle()
    val view = state.view
    var selected by rememberSaveable { mutableStateOf("") }
    var account by remember { mutableStateOf(false) }
    var form by remember { mutableStateOf<GroupForm?>(null) }
    var review by remember { mutableStateOf<ReviewChange?>(null) }
    val group = view?.group(selected)
    val current = form
    fun change(r: ReviewChange) {
        review = r
    }
    fun open(f: GroupForm) {
        form = f
    }
    fun close() {
        form = null
    }
    BackHandler(group != null) { selected = "" }
    if (view != null) {
        if (account) AccountSheet(a, state, view) { account = false }
        if (current != null)
            key(current) {
                when (current.what) {
                    "invite",
                    "rights" -> MemberEditor(view, current.group, ::close, ::change)
                    "alarm",
                    "friend" -> SharedAlarmEditor(a, view, current, ::close, ::change)
                    "calendar" ->
                        ConnectCalendarEditor(a, view.me, data, current, ::close, ::change)
                }
            }
        review?.let { r ->
            ConfirmChange(r, state.saving, { review = null }) {
                review = null
                form = null
                service.mutate(r.body, r.grant)
            }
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
                    Box(Modifier.weight(1f)) {
                        Heading(
                            group?.name ?: tr("Alarm groups", "Grupos"),
                            if (group != null) group.people() else view?.let { "@" + it.me },
                        )
                    }
                    if (view != null) {
                        IconButton({ service.refresh() }) {
                            Icon(Icons.Outlined.Refresh, tr("Sync now", "Sincronizar ahora"))
                        }
                        FilledTonalIconButton({ account = true }) {
                            Icon(Icons.Outlined.PersonOutline, tr("Account", "Cuenta"))
                        }
                    }
                }
            }
            if (!state.ready) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (view == null) item { SignIn(a, state) }
            else {
                if (state.saving) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (state.issue.isNotEmpty() && !(state.issue == "offline" && state.leaving > 0))
                    item { GroupProblem(a, state) }
                if (state.leaving > 0)
                    item {
                        Hint(
                            tr(
                                "Removed on this phone. Waiting to tell the other phone that you left. Reconnect before signing out.",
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
                if (!device.notifications || !device.exact || device.disabledChannel)
                    item { Requirements(a, device) }
                if (group != null) {
                    groupDetails(a, view, group, data, state, ::open, ::change)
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
                                        "After joining once, both phones receive every new group alarm. Each phone controls its own snooze and stop.",
                                        "Después de aceptar, los dos teléfonos reciben cada alarma nueva del grupo. Cada uno decide cuándo posponer o parar.",
                                    ),
                                )
                            }
                        }
                    items(view.groups.sortedBy { it.joined }, key = { it.id }) { g ->
                        GroupSummary(a, view, g, { selected = g.id }, ::change)
                    }
                    item {
                        Hint(
                            tr(
                                "Checks while Bridge is open and periodically in the background. Open the app on both phones for urgent changes.",
                                "Se sincroniza con Bridge abierto y periódicamente en segundo plano. Para cambios urgentes abre la app en ambos teléfonos.",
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
) {
    val mine = view.me == g.owner
    val other = g.other(view.me)
    val next = g.events.firstOrNull { it.at > System.currentTimeMillis() }
    val summary =
        when {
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
        )
        if (!g.joined && g.expires > 0L) Hint(tr("Expires", "Caduca") + " · " + a.stamp(g.expires))
        if (!g.joined && !mine) {
            Text(tr("Your permissions", "Tus permisos"), style = type.titleSmall)
            Hint(rightsText(g.grants))
            if (next == null) Hint(tr("No upcoming group alarms", "No hay alarmas próximas"))
            else
                for (e in g.events.filter { it.at > System.currentTimeMillis() }.take(4)) Text(
                    a.stamp(e.at) + " · " + e.caption(),
                )
            Hint(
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
                Text(a.time(next.requested) + " · " + next.caption(), style = type.titleMedium)
                if (g.joined) DeliverySummary(a, g, next)
            }
            OutlinedButton(open, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(tr("Open group", "Abrir grupo"))
            }
        }
    }
}

internal fun reportChange(view: SharedView, g: AlarmGroup): ReviewChange {
    val other = g.other(view.me)
    return ReviewChange(
        tr("Report and block @$other?", "¿Denunciar y bloquear a @$other?"),
        tr(
            "End all your groups with @$other and prevent new invitations. The local server keeps both usernames, a report of abuse and the time for up to 30 days. No messages or calendar details are attached.",
            "Finaliza los grupos con @$other e impide nuevas invitaciones. El servidor local guarda los usuarios, una denuncia de abuso y la hora por hasta 30 días. No se adjuntan mensajes ni datos del calendario.",
        ),
        g.action("block", "report" to "abuse"),
    )
}

internal fun blockChange(view: SharedView, g: AlarmGroup): ReviewChange {
    val other = g.other(view.me)
    return ReviewChange(
        tr("Block @$other?", "¿Bloquear a @$other?"),
        tr(
            "Ends all groups and check-ins between ${g.people()} and prevents new invitations from this account.",
            "Finaliza los grupos y retos de ${g.people()} y evita más invitaciones de esta cuenta.",
        ),
        g.action("block"),
    )
}
