package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import org.json.JSONArray

internal fun AlarmGroup.rosterSummary(): String {
    val joined = activePhones.size
    val waiting = members.count { !it.joined }
    val accepted = tr("$joined joined", "$joined en el grupo")
    return if (waiting > 0) accepted + tr(" · $waiting pending", " · $waiting pendientes")
    else accepted
}

private fun List<String>.mentions() = joinToString(", ") { "@$it" }

internal fun AlarmGroup.audience(): String {
    if (!organizerView) return people()
    val waiting = members.filterNot { it.joined }.map { it.name }
    return buildString {
        append(activePhones.mentions())
        if (waiting.isNotEmpty())
            append("\n" + tr("If they accept · ", "Si aceptan · ") + waiting.mentions())
    }
}

internal fun AlarmGroup.invitees() = if (organizerView) members.map { it.name } else listOf(guest)

internal fun inviteReview(
    me: String,
    title: String,
    guests: List<String>,
    rights: Int,
    group: AlarmGroup?,
): ReviewChange {
    val zone = ZoneId.systemDefault().id
    if (group == null && guests.size == 1) {
        val member = guests.single()
        return ReviewChange(
            tr("Invite @$member?", "¿Invitar a @$member?"),
            "$title\n@$me " +
                tr("and", "y") +
                " @$member\n\n" +
                tr("Permissions for @$member", "Permisos de @$member") +
                "\n" +
                rightsText(rights) +
                "\n\n" +
                tr(
                    "This invitation lasts 7 days. After joining, you share phone time zones and group alarms ring on both phones. Snooze, stop or leave independently.",
                    "Invitación válida por 7 días. Al unirse se comparten zonas horarias y las alarmas suenan en ambos teléfonos. Cada uno puede posponer, parar o salir.",
                ),
            groupAction(
                "invite",
                "name" to title,
                "guest" to member,
                "grants" to rights,
                "phoneZone" to zone,
            ),
            tr("Send invitation", "Enviar invitación"),
        )
    }
    val body =
        group?.action("addMembers", "guests" to JSONArray(guests))
            ?: groupAction(
                "inviteMany",
                "name" to title,
                "guests" to JSONArray(guests),
                "phoneZone" to zone,
            )
    return ReviewChange(
        tr("Invite to $title?", "¿Invitar a $title?"),
        buildString {
            append(guests.mentions())
            append(
                "\n\n" +
                    tr(
                        "Each person has 7 days to accept. Only you see the guest list. You and each member share time zones and alarm status after they join.",
                        "Cada persona tiene 7 días para aceptar. Solo tú ves la lista. Al aceptar, cada miembro comparte contigo la zona horaria y el estado de la alarma.",
                    ),
            )
            if (group != null) {
                if (!group.team)
                    append(
                        "\n\n" +
                            tr(
                                "@${group.guest} will switch to receiving alarms only. Calendars and friend codes stay in two-person groups.",
                                "@${group.guest} pasará a recibir alarmas sin editarlas. Los calendarios y códigos de amigos son para grupos de dos.",
                            ),
                    )
                if (group.alarms.isNotEmpty())
                    append(
                        "\n\n" +
                            tr(
                                "Invitees can preview these alarms before joining.",
                                "Los invitados pueden ver estas alarmas antes de unirse.",
                            ) +
                            "\n" +
                            group.alarms.joinToString("\n") { it.title },
                    )
            }
            append(
                "\n\n" +
                    tr(
                        "You manage the schedule. Everyone snoozes or stops independently.",
                        "Tú gestionas el horario. Cada persona puede posponer o parar su alarma.",
                    ),
            )
        },
        body,
        if (guests.size == 1) tr("Send invitation", "Enviar invitación")
        else tr("Send invitations", "Enviar invitaciones"),
    )
}

@Composable
internal fun InviteEditor(
    view: SharedView,
    group: AlarmGroup?,
    close: () -> Unit,
    review: (ReviewChange) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(group?.name.orEmpty()) }
    var handles by rememberSaveable { mutableStateOf(listOf("")) }
    var rights by rememberSaveable { mutableIntStateOf(Rights.DEFAULT) }
    val excluded = group?.invitees().orEmpty()
    val team = group != null || handles.size > 1
    val max =
        minOf(MAX_GUESTS - excluded.size, 10 - view.groups.sumOf { maxOf(1, it.members.size) })
    val guests = handles.map { it.lowercase() }
    fun error(index: Int): String? {
        val guest = guests[index]
        return when {
            guest.isBlank() -> null
            !userHandle.matches(handles[index]) ->
                tr(
                    "Use 3–24 letters, numbers or underscores. Start with a letter.",
                    "Usa de 3 a 24 letras, números o guiones bajos. Empieza con una letra.",
                )
            guest == view.me -> tr("You’re already the organizer.", "Tú organizas el grupo.")
            guest in excluded || guests.indexOf(guest) != index ->
                tr("Already on the list.", "Ya está en la lista.")
            else -> null
        }
    }
    val valid = guests.indices.all { guests[it].isNotEmpty() && error(it) == null }
    FormSheet(
        if (group == null) tr("New alarm group", "Nuevo grupo")
        else tr("Invite more people", "Invitar a más personas"),
        tr("Review", "Revisar"),
        valid && validText(name.trim(), 32) && handles.size <= max && group?.canExpand != false,
        close,
        { review(inviteReview(view.me, name.trim(), guests, rights, group)) },
    ) {
        if (group == null)
            OutlinedTextField(
                name,
                { name = it.take(32) },
                Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(tr("Group name", "Nombre del grupo")) },
            )
        else Text(group.name + "\n" + excluded.mentions(), style = type.titleMedium)
        when {
            max <= 0 ->
                Hint(
                    tr(
                        "You’re at the connection limit. Close a pending invitation or leave a group to make room.",
                        "Llegaste al límite de conexiones. Retira una invitación o sal de un grupo para liberar espacio.",
                    ),
                )
            group?.canExpand == false -> Hint(privateGroupHint())
            else ->
                Hint(
                    tr(
                        "Invite adults you know by their Alarmoment username.",
                        "Invita a adultos conocidos con su usuario de Alarmoment.",
                    ),
                )
        }
        handles.forEachIndexed { index, text ->
            val issue = error(index)
            val n = index + 1
            OutlinedTextField(
                text,
                { value ->
                    handles = handles.mapIndexed { i, old ->
                        if (i == index) value.trim().removePrefix("@").take(24) else old
                    }
                },
                Modifier.fillMaxWidth(),
                singleLine = true,
                isError = issue != null,
                keyboardOptions =
                    KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                prefix = { Text("@") },
                label = {
                    Text(
                        if (index == 0) tr("Friend’s username", "Usuario de tu amigo")
                        else tr("Username $n", "Usuario $n"),
                    )
                },
                supportingText =
                    if (issue == null) null
                    else {
                        { Text(issue) }
                    },
                trailingIcon =
                    if (handles.size == 1) null
                    else {
                        {
                            IconButton({ handles = handles.filterIndexed { i, _ -> i != index } }) {
                                Icon(
                                    Icons.Outlined.Close,
                                    tr("Remove username $n", "Quitar usuario $n"),
                                )
                            }
                        }
                    },
            )
        }
        if (handles.size < max)
            SoftButton(
                { handles = handles + "" },
                Modifier.fillMaxWidth(),
            ) {
                Illustration(Artwork.PEOPLE, Modifier.size(26.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Add another person", "Añadir otra persona"))
            }
        if (!team) MemberPermissions(rights) { rights = it }
        else
            Hint(
                tr(
                    "Up to 10 people including you. Only you see the guest list and edit alarms. Each person decides whether to join.",
                    "Hasta 10 personas incluyéndote. Solo tú ves la lista y editas alarmas. Cada persona decide si se une.",
                ),
            )
    }
}

private fun privateGroupHint() =
    tr(
        "Start a new group to keep shared calendars, friend codes and another person’s alarms private.",
        "Crea otro grupo para proteger calendarios compartidos, códigos de amigos y alarmas de otra persona.",
    )

@Composable
internal fun MembershipList(
    a: MainActivity,
    view: SharedView,
    g: AlarmGroup,
    review: (ReviewChange) -> Unit,
) {
    Text(tr("Organizer · @${g.owner}", "Organiza · @${g.owner}"), style = type.titleMedium)
    Hint(tr("Only you can see this list.", "Solo tú puedes ver esta lista."))
    for (member in g.members) key(member.name) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        val name = member.name
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                WholeWords("@$name", style = type.titleMedium)
                val status =
                    if (member.joined) tr("Joined", "Se unió")
                    else tr("Invitation expires", "La invitación caduca") +
                            " · " +
                            a.stamp(member.expires.wholeMinute())
                Text(status, style = type.bodySmall, color = colors.onSurfaceVariant)
            }
            Box {
                IconButton({ expanded = true }) {
                    Icon(Icons.Outlined.MoreHoriz, tr("Manage @$name", "Gestionar a @$name"))
                }
                DropdownMenu(expanded, { expanded = false }) {
                    if (g.members.size > 1)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (member.joined) tr("Remove member", "Quitar miembro")
                                    else tr("Withdraw invitation", "Retirar invitación"),
                                )
                            },
                            onClick = {
                                expanded = false
                                review(
                                    ReviewChange(
                                        if (member.joined) tr("Remove @$name?", "¿Quitar a @$name?")
                                        else
                                            tr(
                                                "Withdraw invite to @$name?",
                                                "¿Retirar la invitación a @$name?",
                                            ),
                                        tr(
                                            "Only @$name will lose access to ${g.name} when their phone syncs. The rest of the group keeps its alarms.",
                                            "Solo @$name perderá el acceso a ${g.name} cuando sincronice. El resto conservará las alarmas.",
                                        ),
                                        g.action("removeMember", "member" to name),
                                    ),
                                )
                            },
                        )
                    DropdownMenuItem(
                        text = { Text(tr("Block @$name", "Bloquear a @$name")) },
                        onClick = {
                            expanded = false
                            review(blockChange(view, g, name))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(tr("Report and block", "Denunciar y bloquear")) },
                        onClick = {
                            expanded = false
                            review(reportChange(view, g, name))
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun InviteMore(g: AlarmGroup, open: (GroupForm) -> Unit) {
    if (g.canExpand)
        SoftButton(
            { open(GroupForm("members", g)) },
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Illustration(Artwork.PEOPLE, Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            Text(tr("Invite more people", "Invitar a más personas"))
        }
    else if (g.members.size < MAX_GUESTS) Hint(privateGroupHint())
}
