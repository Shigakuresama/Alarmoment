package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.ZoneId

@Composable
internal fun DeliverySummary(a: MainActivity, g: AlarmGroup, e: SharedTime) {
    val now = System.currentTimeMillis()
    val connection by a.groups().state.collectAsStateWithLifecycle()
    val both = !connection.offline && g.both(e, now)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (both) colors.secondaryContainer else colors.surfaceVariant,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (connection.offline)
                Text(tr("Last known schedule", "Último horario conocido"), style = type.titleSmall)
            if (both)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.DoneAll, null, Modifier.size(20.dp), tint = colors.primary)
                    Text(
                        tr("Scheduled on both", "Programada en ambos"),
                        style = type.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            for (person in listOf(g.owner, g.guest)) {
                val r = g.receipt(person, e)
                val detail =
                    when {
                        r == null -> tr("Waiting for phone", "Esperando al teléfono")
                        r.state == "permission" ->
                            tr("Allow exact alarms", "Permite alarmas exactas")
                        r.state == "queued" -> tr("Waiting for space", "Esperando espacio")
                        connection.offline && r.state == "armed" ->
                            tr("Last set for ", "Última hora ") +
                                a.memberTime(g, person, r.at, true)
                        r.revision != e.revision ->
                            tr("Last set for ", "Última hora ") +
                                a.memberTime(g, person, r.at, true) +
                                " · " +
                                tr("Waiting for update", "Esperando cambios")
                        r.state == "stopped" -> tr("Stopped", "Detenida")
                        r.state == "snoozed" ->
                            tr("Snoozed until ", "Pospuesta hasta ") + a.memberTime(g, person, r.at)
                        r.state == "missed" -> tr("Missed", "Hora pasada")
                        r.state == "ringing" -> tr("Ringing", "Sonando")
                        r.state == "personal" ->
                            tr("Personal time", "Hora personal") +
                                " · " +
                                a.memberTime(g, person, r.at)
                        r.state != "armed" -> tr("Not scheduled", "Sin programar")
                        !r.current(e, now) ->
                            tr("Last set for ", "Última hora ") +
                                a.memberTime(g, person, r.at, true) +
                                " · " +
                                tr("Waiting for update", "Esperando cambios")
                        else ->
                            a.memberTime(g, person, r.at) +
                                " · " +
                                when {
                                    r.at != e.requested ->
                                        tr("At event start", "Al empezar la cita")
                                    e.feed != "" -> tr("One reminder", "Un aviso")
                                    else -> tr("Scheduled", "Programada")
                                }
                    }
                Text("@$person · $detail", style = type.bodyMedium)
            }
            val two = listOfNotNull(g.receipt(g.owner, e), g.receipt(g.guest, e))
            if (
                !both && two.size == 2 && two.all { it.current(e, now) } && two[0].at != two[1].at
            ) {
                Hint(
                    tr(
                        "Different times. One phone received the event after the early reminder.",
                        "Horas distintas. Un teléfono recibió la cita después de la hora de aviso.",
                    ),
                )
            } else if (
                !both &&
                    e.requested - now in 1L..900000L &&
                    two.none { it.state in setOf("stopped", "snoozed", "ringing") }
            ) {
                Hint(
                    tr(
                        "Starting soon. Open Bridge on both phones to check the latest time.",
                        "Falta poco. Abre Bridge en ambos teléfonos para comprobar la última hora.",
                    ),
                )
            }
        }
    }
}

internal fun LazyListScope.groupDetails(
    a: MainActivity,
    view: SharedView,
    g: AlarmGroup,
    data: ViewData,
    state: GroupState,
    open: (GroupForm) -> Unit,
    review: (ReviewChange) -> Unit,
) {
    val me = view.me
    val owner = me == g.owner
    val other = g.other(me)
    val now = System.currentTimeMillis()
    val mayAdd = g.can(me, Rights.ADD)
    val invite = !g.joined
    item {
        Panel {
            if (invite)
                Info(
                    Icons.Outlined.MailOutline,
                    tr("Waiting for @$other", "Esperando a @$other"),
                    tr(
                        "You can add alarms now. Both phones start scheduling when your invitation is accepted.",
                        "Puedes añadir alarmas. Ambos teléfonos empezarán a programarlas cuando se acepte tu invitación.",
                    ),
                )
            else {
                Hint(
                    tr(
                        "Group alarms ring for both. Stop and snooze affect only your phone.",
                        "Las alarmas del grupo suenan para ambos. Parar y posponer afectan solo a tu teléfono.",
                    ),
                )
                if (!owner) Hint(rightsText(g.grants))
            }
            if (mayAdd) {
                Action(tr("Add group alarm", "Añadir alarma de grupo"), Icons.Outlined.AlarmAdd) {
                    open(GroupForm("alarm", g))
                }
                if (!invite)
                    OutlinedButton(
                        {
                            val at = System.currentTimeMillis() + 60000L
                            val label = tr("One-minute test", "Prueba de un minuto")
                            review(
                                ReviewChange(
                                    tr("Test both phones?", "¿Probar ambos teléfonos?"),
                                    tr(
                                        "One real alarm for ${g.people()} · ${a.bothTimes(g,me,at)}. Keep Bridge open on both phones until they confirm. This test rings once.",
                                        "Una alarma real para ${g.people()} · ${a.bothTimes(g,me,at)}. Mantén Bridge abierto en ambos teléfonos hasta que confirmen. Sonará una vez.",
                                    ),
                                    g.action(
                                        "add",
                                        "title" to label,
                                        "at" to at,
                                        "zone" to ZoneId.systemDefault().id,
                                        "days" to 0,
                                        "others" to Rights.OTHERS,
                                    ),
                                ),
                            )
                        },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(tr("Test both phones in 1 minute", "Probar ambos en 1 minuto"))
                    }
            }
        }
    }
    val outgoing = g.checks.filter { it.by != me && it.state in listOf("pending", "accepted") }
    items(outgoing, key = { "request-" + it.id }) { c -> FriendCard(a, view, g, c, review) }
    val alarms =
        g.alarms.sortedBy { r ->
            g.events.firstOrNull { it.alarm == r.id && it.at > now }?.at ?: Long.MAX_VALUE
        }
    if (alarms.isNotEmpty()) item { Section(tr("Group alarms", "Alarmas del grupo")) }
    items(alarms, key = { "manual-" + it.id }) { r ->
        val events = g.events.filter { it.alarm == r.id }
        val e = events.firstOrNull { it.at > now } ?: events.lastOrNull()
        Panel {
            Info(
                Icons.Outlined.Alarm,
                r.title,
                (e?.let { a.stamp(it.at) } ?: tr("No upcoming dates", "Sin fechas próximas")) +
                    " · @" +
                    r.by,
            )
            if (r.days != 0)
                Hint(
                    (Pattern.entries.firstOrNull { it.days == r.days }?.label()
                        ?: tr("Repeating", "Se repite")) + " · " + r.zone.replace('_', ' '),
                )
            if (g.joined && e != null) DeliverySummary(a, g, e)
            if (
                e != null &&
                    e.at > now &&
                    (g.can(me, Rights.EDIT, r) || g.can(me, Rights.DELETE, r))
            )
                FlowRow {
                    if (g.can(me, Rights.EDIT, r))
                        TextButton({ open(GroupForm("alarm", g, r)) }) {
                            Text(tr("Edit alarm", "Editar alarma"))
                        }
                    if (g.can(me, Rights.DELETE, r)) {
                        if (r.days != 0)
                            TextButton({
                                review(
                                    ReviewChange(
                                        tr("Cancel this date?", "¿Cancelar esta fecha?"),
                                        "${r.title}\n${a.bothTimes(g,me,e.at)}\n" +
                                            tr(
                                                "Skip just this date for ${g.people()}.",
                                                "Omitir solo esta fecha para ${g.people()}.",
                                            ),
                                        g.action(
                                            "remove",
                                            "alarm" to r.id,
                                            "scope" to "date",
                                            "date" to e.date,
                                        ),
                                    ),
                                )
                            }) {
                                Text(tr("Skip this date", "Omitir esta fecha"))
                            }
                        TextButton({
                            review(
                                ReviewChange(
                                    tr("Delete for both?", "¿Eliminar para ambos?"),
                                    "${r.title}\n${a.bothTimes(g,me,e.at)}\n" +
                                        tr(
                                            "Remove this alarm and all future repeats for ${g.people()}.",
                                            "Eliminar la alarma y todas sus repeticiones para ${g.people()}.",
                                        ),
                                    g.action("remove", "alarm" to r.id, "scope" to "series"),
                                ),
                            )
                        }) {
                            Text(
                                if (r.days == 0) tr("Delete alarm", "Eliminar alarma")
                                else tr("Delete series", "Eliminar serie"),
                                color = colors.error,
                            )
                        }
                    }
                }
        }
    }
    if (!invite) {
        item {
            Section(tr("Shared calendars", "Calendarios compartidos"))
            if (g.can(me, Rights.CONNECT))
                OutlinedButton(
                    { open(GroupForm("calendar", g)) },
                    Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.EventAvailable, null)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Share a calendar", "Compartir calendario"))
                }
            else if (g.feeds.isEmpty())
                Hint(tr("No calendars shared yet.", "Aún no se han compartido calendarios."))
        }
        items(g.feeds, key = { "feed-" + it.id }) { f ->
            val grant = state.grants.firstOrNull { it.rule == f.rule }
            val local = data.sources.firstOrNull { it.id == grant?.source }
            val name = data.choices.firstOrNull { it.id == grant?.source }?.name
            val entries = g.events.filter { it.feed == f.id && it.at > System.currentTimeMillis() }
            var showAll by rememberSaveable { mutableStateOf(false) }
            Panel {
                Info(
                    Icons.Outlined.DateRange,
                    name ?: tr("Calendar reminder", "Aviso de calendario"),
                    "@${f.by} · " +
                        (if (entries.size == 1) tr("1 upcoming", "1 próxima")
                        else tr("${entries.size} upcoming", "${entries.size} próximas")) +
                        " · " +
                        tr("Checked", "Revisado") +
                        " " +
                        a.stamp(f.checked),
                )
                if (f.id in state.paused)
                    Hint(
                        tr(
                            "Updates paused. Last confirmed times are kept. Check calendar access and the sharing rule.",
                            "Actualizaciones en pausa. Se guardan las horas confirmadas. Revisa el acceso y la regla.",
                        ),
                    )
                if (grant != null && local != null && grant.differs(local, data.alarms))
                    Hint(
                        tr(
                            "Your personal rule changed. The shared rule stays the same until you confirm an update.",
                            "Cambió tu regla personal. La compartida se mantiene hasta que confirmes.",
                        ),
                    )
                if (grant != null)
                    Hint(
                        grant.mode.label() +
                            (if (grant.mode == Mode.PREFIX)
                                " · " + (grant.prefix ?: "Bridge Alarm / Alarma Reto")
                            else "") +
                            " · ${f.lead} min",
                    )
                for (e in entries.take(if (showAll) 60 else 1)) {
                    Text(a.stamp(e.requested), style = type.titleMedium)
                    if (e.lead > 0)
                        Hint(tr("Event starts", "La cita comienza") + " · " + a.stamp(e.at))
                    DeliverySummary(a, g, e)
                }
                if (entries.size > 1)
                    TextButton({ showAll = !showAll }) {
                        Text(
                            if (showAll) tr("Show less", "Ver menos")
                            else tr("All times", "Todas las horas"),
                        )
                    }
                if (f.by == me || owner)
                    FlowRow {
                        if (f.by == me && g.can(me, Rights.CONNECT))
                            TextButton({ open(GroupForm("calendar", g, feed = f)) }) {
                                Text(tr("Review rule", "Revisar regla"))
                            }
                        TextButton({
                            review(
                                ReviewChange(
                                    tr("Stop sharing?", "¿Dejar de compartir?"),
                                    tr(
                                        "Remove ${entries.size} shared times from ${g.people()}. Personal alarms and the original calendar stay unchanged.",
                                        "Se retirarán ${entries.size} horas compartidas para ${g.people()}. Se conservan las alarmas personales y la agenda original.",
                                    ),
                                    g.action("disconnect", "feed" to f.id),
                                ),
                            )
                        }) {
                            Text(
                                tr("Disconnect calendar", "Desconectar calendario"),
                                color = colors.error,
                            )
                        }
                    }
            }
        }
        item {
            Section(tr("Friend code", "Código de amigo"))
            Panel(Modifier.padding(top = 10.dp)) {
                Hint(
                    tr(
                        "Ask @$other for help waking up. Only your phone rings. They must agree to each request.",
                        "Pide ayuda a @$other para despertarte. Solo suena tu teléfono. Tendrá que aceptar cada solicitud.",
                    ),
                )
                HelperContact(a, g, me, state.contacts[g.id].orEmpty())
                OutlinedButton(
                    { open(GroupForm("friend", g)) },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(tr("Ask for a friend code", "Pedir un código de amigo"))
                }
            }
        }
        items(
            g.checks.filter { it !in outgoing }.asReversed().take(8),
            key = { "check-" + it.id },
        ) { c ->
            FriendCard(a, view, g, c, review)
        }
    }
    if (g.joined && g.history.isNotEmpty()) {
        item {
            var show by rememberSaveable { mutableStateOf(false) }
            Panel {
                TextButton({ show = !show }) {
                    Icon(if (show) Icons.Outlined.ExpandLess else Icons.Outlined.History, null)
                    Text(tr("Recent changes", "Cambios recientes"))
                }
                if (show)
                    for (item in g.history.asReversed()) {
                        val kind =
                            when (item.kind) {
                                "add" -> tr("Added an alarm", "Añadió una alarma")
                                "edit" -> tr("Edited an alarm", "Editó una alarma")
                                "remove" ->
                                    tr("Removed a date or alarm", "Quitó una fecha o alarma")
                                "join" -> tr("Joined", "Se unió")
                                "connect" -> tr("Connected a calendar", "Conectó un calendario")
                                "disconnect" ->
                                    tr("Disconnected a calendar", "Desconectó un calendario")
                                "calendar",
                                "changeFeed" ->
                                    tr("Updated calendar times", "Actualizó horas del calendario")
                                "rights" -> tr("Changed permissions", "Cambió los permisos")
                                else ->
                                    tr("Updated a friend check-in", "Actualizó un reto con amigo")
                            }
                        Text("@${item.by} · $kind\n${a.stamp(item.at)}", style = type.bodyMedium)
                    }
            }
        }
    }
    item {
        Section(tr("Membership", "Miembros"))
        Panel(Modifier.padding(top = 10.dp)) {
            Info(Icons.Outlined.Group, "@${g.guest}", rightsText(g.grants))
            if (owner)
                OutlinedButton({ open(GroupForm("rights", g)) }) {
                    Text(tr("Member permissions", "Permisos del miembro"))
                }
            TextButton({
                val title =
                    if (invite) tr("Withdraw invitation", "Retirar invitación")
                    else tr("Leave group", "Salir del grupo")
                val reason =
                    if (invite)
                        tr(
                            "Withdraw ${g.name} for ${g.people()}? They won’t be able to join.",
                            "¿Retirar ${g.name} para ${g.people()}? Ya no se podrá aceptar la invitación.",
                        )
                    else
                        tr(
                            "End ${g.name} for ${g.people()}, including any new or changed alarms. Remove shared schedules and check-ins here now and on the other phone when it syncs. Personal alarms stay scheduled.",
                            "Finaliza ${g.name} para ${g.people()}, incluidos cambios y alarmas nuevas. Se retiran los horarios y retos aquí de inmediato y en el otro teléfono al sincronizar. Se conservan las alarmas personales.",
                        )
                review(
                    ReviewChange(
                        title + "?",
                        reason,
                        if (invite) g.action("leave")
                        else g.action("leave", "scope" to "membership"),
                    ),
                )
            }) {
                Text(
                    if (invite) tr("Withdraw invitation", "Retirar invitación")
                    else tr("Leave group", "Salir del grupo"),
                    color = colors.error,
                )
            }
            TextButton({ review(reportChange(view, g)) }) {
                Text(tr("Report and block", "Denunciar y bloquear"), color = colors.error)
            }
            TextButton({ review(blockChange(view, g)) }) {
                Text(tr("Block @$other", "Bloquear a @$other"), color = colors.error)
            }
        }
    }
}
