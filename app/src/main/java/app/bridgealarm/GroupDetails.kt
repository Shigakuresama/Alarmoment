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

/** A phone reports what changes, not every few minutes. An older report says how old it is. */
private fun PhoneReceipt.lastWord(now: Long): String {
    val minutes = (now - seen) / 60_000L
    if (minutes <= 30) return ""
    val ago = if (minutes < 60) "$minutes\u00a0min" else "${minutes / 60}\u00a0h"
    return tr(" · confirmed $ago\u00a0ago", " · confirmado hace $ago")
}

@Composable
internal fun DeliverySummary(a: MainActivity, g: AlarmGroup, e: SharedTime) {
    val now = a.wallTime
    val connection by a.groups().state.collectAsStateWithLifecycle()
    val confirmed = !connection.offline && g.allScheduled(e, now)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (confirmed) colors.secondaryContainer else colors.surfaceVariant,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (connection.offline)
                Text(tr("Last known schedule", "Último horario conocido"), style = type.titleSmall)
            if (confirmed)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Illustration(Artwork.DONE, Modifier.size(26.dp))
                    Text(
                        if (g.organizerView)
                            tr(
                                "Scheduled on ${g.activePhones.size} phones",
                                "Programada en ${g.activePhones.size} teléfonos",
                            )
                        else if (g.team)
                            tr(
                                "You and the organizer are scheduled",
                                "Tu alarma y la de quien organiza están programadas",
                            )
                        else tr("Scheduled on both", "Programada en ambos"),
                        style = type.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            val reports = g.activePhones.mapNotNull { g.receipt(it, e) }
            if (g.organizerView && !confirmed && !connection.offline) {
                val count = reports.count { it.current(e, now) }
                Text(
                    tr(
                        "$count of ${g.activePhones.size} phones scheduled",
                        "$count de ${g.activePhones.size} teléfonos programados",
                    ),
                    style = type.titleSmall,
                )
            }
            for (person in g.activePhones) {
                val r = g.receipt(person, e)
                val detail =
                    when {
                        r == null ->
                            tr("Waiting for this phone to sync", "Falta sincronizar este teléfono")
                        r.revision != e.revision && r.state != "stopped" ->
                            tr(
                                "Waiting for this phone to sync the change",
                                "Falta sincronizar el cambio en este teléfono",
                            )
                        r.state == "permission" ->
                            tr("Allow exact alarms", "Permite alarmas exactas")
                        r.state == "queued" -> State.QUEUED.label()
                        connection.offline && r.state == "armed" ->
                            tr("Last set for ", "Última hora ") +
                                a.memberTime(g, person, r.at, true)
                        r.state == "stopped" -> tr("Stopped", "Detenida")
                        r.state == "snoozed" ->
                            tr("Snoozed until ", "Pospuesta hasta ") + a.memberTime(g, person, r.at)
                        r.state == "missed" -> tr("Missed", "Hora pasada")
                        r.state == "ringing" -> tr("Ringing", "Sonando")
                        r.state == "personal" -> {
                            val fresh = !connection.offline && r.at > now && r.fresh(now)
                            val label =
                                if (fresh) tr("Personal time", "Hora personal")
                                else tr("Last personal time", "Última hora personal")
                            label +
                                " · " +
                                a.memberTime(g, person, r.at, true) +
                                if (fresh) r.lastWord(now) else ""
                        }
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
                                } +
                                r.lastWord(now)
                    }
                Text("@$person · $detail", style = type.bodyMedium)
            }
            if (!confirmed && reports.any { it.state == "personal" && it.revision == e.revision }) {
                Hint(
                    tr(
                        "Personal times apply to one phone. Check each time above.",
                        "Cada hora personal se aplica a un teléfono. Revisa los horarios de arriba.",
                    ),
                )
            } else if (
                !g.team &&
                    !confirmed &&
                    reports.size == 2 &&
                    reports.all { it.current(e, now) } &&
                    reports[0].at != reports[1].at
            ) {
                Hint(
                    tr(
                        "Different times. One phone received the event after the early reminder.",
                        "Horas distintas. Un teléfono recibió la cita después de la hora de aviso.",
                    ),
                )
            } else if (
                !confirmed &&
                    e.requested - now in 1L..900000L &&
                    reports.none { it.state in setOf("stopped", "snoozed", "ringing") }
            ) {
                Hint(
                    tr(
                        "Starting soon. Open Groups on each phone to check the latest time.",
                        "Falta poco. Abre Grupos en cada teléfono para comprobar la última hora.",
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
    val now = a.wallTime
    val upcoming = g.upcoming(me, now)
    val mayAdd = g.can(me, Rights.ADD)
    val invite = !g.joined
    item {
        Panel {
            if (g.team) {
                if (owner)
                    Info(
                        Artwork.PEOPLE,
                        g.rosterSummary(),
                        if (invite)
                            tr(
                                "Alarms stay paused until someone joins. You can add them now.",
                                "Las alarmas quedan en pausa hasta que alguien se una. Ya puedes añadirlas.",
                            )
                        else
                            tr(
                                "You set the schedule. Each member controls snooze and stop on their own phone.",
                                "Tú eliges el horario. Cada miembro decide cuándo posponer o parar en su teléfono.",
                            ),
                    )
                else
                    Info(
                        Artwork.PEOPLE,
                        tr("Organized by @$other", "Organiza @$other"),
                        tr(
                            "Only the organizer sees your alarm status. You can snooze, stop or leave independently.",
                            "Solo quien organiza ve el estado de tu alarma. Puedes posponer, parar o salir por tu cuenta.",
                        ),
                    )
            } else if (invite)
                Info(
                    Artwork.WRITE,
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
                Action(tr("Add group alarm", "Añadir alarma de grupo"), Artwork.CLOCK) {
                    open(GroupForm("alarm", g))
                }
                if (!invite)
                    SoftButton(
                        {
                            val at = System.currentTimeMillis() + 60000L
                            val label = tr("One-minute test", "Prueba de un minuto")
                            review(
                                ReviewChange(
                                    if (g.team) tr("Test the group?", "¿Probar el grupo?")
                                    else tr("Test both phones?", "¿Probar ambos teléfonos?"),
                                    tr(
                                        "One real alarm for ${g.audience()} · ${a.bothTimes(g,me,at)}. Keep Groups open on each phone until it confirms. This test rings once.",
                                        "Una alarma real para ${g.audience()} · ${a.bothTimes(g,me,at)}. Mantén Grupos abierto en cada teléfono hasta que confirme. Sonará una vez.",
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
                        Text(
                            if (g.team) tr("Test group in 1 minute", "Probar el grupo en 1 minuto")
                            else tr("Test both phones in 1 minute", "Probar ambos en 1 minuto"),
                        )
                    }
            }
            if (owner) InviteMore(g, open)
        }
    }
    val outgoing = g.checks.filter { it.by != me && it.state in listOf("pending", "accepted") }
    items(outgoing, key = { "request-" + it.id }) { c -> FriendCard(a, view, g, c, review) }
    val alarms =
        g.alarms.sortedBy { r ->
            upcoming.firstOrNull { it.event.alarm == r.id }?.fire ?: Long.MAX_VALUE
        }
    if (alarms.isNotEmpty()) item { Section(tr("Group alarms", "Alarmas del grupo")) }
    items(alarms, key = { "manual-" + it.id }) { r ->
        val next = upcoming.firstOrNull { it.event.alarm == r.id }
        val e = next?.event ?: g.events.filter { it.alarm == r.id }.maxByOrNull { it.at }
        Panel {
            Info(
                Artwork.CLOCK,
                r.title,
                (next?.let { a.stamp(it.fire) } ?: tr("No upcoming dates", "Sin fechas próximas")) +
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
                        PlainButton({ open(GroupForm("alarm", g, r)) }) {
                            Text(tr("Edit alarm", "Editar alarma"))
                        }
                    if (g.can(me, Rights.DELETE, r)) {
                        if (r.days != 0)
                            PlainButton({
                                review(
                                    ReviewChange(
                                        tr("Cancel this date?", "¿Cancelar esta fecha?"),
                                        "${r.title}\n${a.bothTimes(g,me,e.at)}\n" +
                                            tr(
                                                "Skip just this date for ${g.audience()}.",
                                                "Omitir solo esta fecha para ${g.audience()}.",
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
                        PlainButton({
                            review(
                                ReviewChange(
                                    if (g.team)
                                        tr("Delete for the group?", "¿Eliminar para el grupo?")
                                    else tr("Delete for both?", "¿Eliminar para ambos?"),
                                    "${r.title}\n${a.bothTimes(g,me,e.at)}\n" +
                                        tr(
                                            "Remove this alarm and all future repeats for ${g.audience()}.",
                                            "Eliminar la alarma y todas sus repeticiones para ${g.audience()}.",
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
    if (!invite && !g.team) {
        item {
            Section(tr("Shared calendars", "Calendarios compartidos"))
            if (g.can(me, Rights.CONNECT))
                SoftButton(
                    { open(GroupForm("calendar", g)) },
                    Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp),
                ) {
                    Illustration(Artwork.EVENT, Modifier.size(26.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Share a calendar", "Compartir calendario"))
                }
            else if (g.feeds.isEmpty())
                Hint(tr("No calendars shared yet.", "Aún no se han compartido calendarios."))
        }
        items(g.feeds, key = { "feed-" + it.id }) { f ->
            val grant = state.grants.firstOrNull { it.rule == f.rule }
            val local = data.sources.firstOrNull { it.id == grant?.source }
            val name = grant?.let { data.calendarLabels[it.source]?.full }
            val entries = upcoming.filter { it.event.feed == f.id }
            var showAll by rememberSaveable { mutableStateOf(false) }
            Panel {
                Info(
                    Artwork.CALENDAR,
                    name ?: tr("Calendar reminder", "Aviso de calendario"),
                    "@${f.by} · " +
                        (if (entries.size == 1) tr("1 upcoming", "1 próxima")
                        else tr("${entries.size} upcoming", "${entries.size} próximas")) +
                        " · " +
                        tr("Checked", "Revisado") +
                        " " +
                        a.stamp(f.checked.wholeMinute()),
                )
                if (f.id in state.paused)
                    Hint(
                        tr(
                            "Updates paused. Last confirmed times are kept. Check calendar access and the sharing rule.",
                            "Actualizaciones en pausa. Se guardan las horas confirmadas. Revisa el acceso y la regla.",
                        ),
                    )
                if (
                    grant != null &&
                        local != null &&
                        grant.differs(local, data.alarms, data.reports[local.id])
                )
                    Hint(
                        tr(
                            "Your personal rule changed. The shared rule stays the same until you confirm an update.",
                            "Cambió tu regla personal. La compartida se mantiene hasta que confirmes.",
                        ),
                    )
                if (grant != null)
                    Hint(
                        ruleLabel(grant.mode, grant.prefix) +
                            " · " +
                            if (f.lead == 0) tr("At event time", "Al empezar")
                            else earlyLabel(f.lead * 60),
                    )
                for (alert in entries.take(if (showAll) 60 else 1)) {
                    SharedTimeLabel(a, alert)
                    DeliverySummary(a, g, alert.event)
                }
                if (entries.size > 1)
                    PlainButton({ showAll = !showAll }) {
                        Text(
                            if (showAll) tr("Show less", "Ver menos")
                            else tr("All times", "Todas las horas"),
                        )
                    }
                if (f.by == me || owner)
                    FlowRow {
                        if (f.by == me && g.can(me, Rights.CONNECT))
                            PlainButton({ open(GroupForm("calendar", g, feed = f)) }) {
                                Text(tr("Review rule", "Revisar regla"))
                            }
                        PlainButton({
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
                SoftButton(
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
                val state = if (show) tr("Expanded", "Abierta") else tr("Collapsed", "Cerrada")
                PlainButton(
                    { show = !show },
                    Modifier.fillMaxWidth().semantics { stateDescription = state },
                ) {
                    Illustration(Artwork.RECENT, Modifier.size(26.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Recent changes", "Cambios recientes"), Modifier.weight(1f))
                    Icon(if (show) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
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
                                "members" -> tr("Expanded the group", "Amplió el grupo")
                                "rights" -> tr("Changed permissions", "Cambió los permisos")
                                else ->
                                    tr("Updated a friend check-in", "Actualizó un reto con amigo")
                            }
                        Text("@${item.by} · $kind\n${a.stamp(item.at.wholeMinute())}", style = type.bodyMedium)
                    }
            }
        }
    }
    item {
        Section(tr("Membership", "Miembros"))
        Panel(Modifier.padding(top = 10.dp)) {
            if (g.organizerView) MembershipList(a, view, g, review)
            else Info(Artwork.PEOPLE, "@$other", rightsText(g.grants))
            if (owner && !g.team)
                SoftButton({ open(GroupForm("rights", g)) }) {
                    Text(tr("Member permissions", "Permisos del miembro"))
                }
            val exitTitle =
                when {
                    g.organizerView -> tr("End group", "Finalizar grupo")
                    invite -> tr("Withdraw invitation", "Retirar invitación")
                    else -> tr("Leave group", "Salir del grupo")
                }
            val leaveLocked =
                !g.organizerView &&
                    !invite &&
                    g.checks.any { it.by == view.me && it.cancelLocked(a.wallTime) }
            PlainButton({
                val reason =
                    if (g.organizerView)
                        tr(
                            "End ${g.name} for everyone, including any new alarms and invitations. Shared alarms are removed from each phone when it syncs. Personal alarms stay scheduled.",
                            "Finaliza ${g.name} para todos, incluidas nuevas alarmas e invitaciones. Las alarmas compartidas se retiran al sincronizar cada teléfono. Se conservan las personales.",
                        )
                    else if (g.team)
                        tr(
                            "Group alarms will be removed from your phone now. Other people keep their alarms. Your personal alarms stay scheduled.",
                            "Se retirarán las alarmas de grupo de tu teléfono. Los demás conservan sus alarmas y tú las personales.",
                        )
                    else if (invite)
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
                        exitTitle + "?",
                        reason,
                        if (invite) g.action("leave")
                        else g.action("leave", "scope" to "membership"),
                    ),
                )
            }, enabled = !leaveLocked) {
                Text(
                    exitTitle,
                    color = if (leaveLocked) colors.onSurfaceVariant else colors.error,
                )
            }
            if (leaveLocked)
                Hint(
                    tr(
                        "Locked during your strict check-in window. You can leave once it ends.",
                        "Bloqueado durante el periodo de responsabilidad estricta. Podrás salir cuando termine.",
                    ),
                )
            if (!g.organizerView)
                PlainButton({ review(reportChange(view, g)) }) {
                    Text(tr("Report and block", "Denunciar y bloquear"), color = colors.error)
                }
            if (!g.organizerView)
                PlainButton({ review(blockChange(view, g)) }) {
                    Text(tr("Block @$other", "Bloquear a @$other"), color = colors.error)
                }
        }
    }
}
