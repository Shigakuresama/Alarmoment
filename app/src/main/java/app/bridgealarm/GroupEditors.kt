package app.bridgealarm

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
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
import androidx.compose.ui.unit.*
import java.time.*
import org.json.JSONObject

internal data class ReviewChange(
    val title: String,
    val prompt: String,
    val body: JSONObject,
    val yes: String = tr("Confirm", "Confirmar"),
    val grant: CalendarGrant? = null,
)

internal data class GroupForm(
    val what: String,
    val group: AlarmGroup? = null,
    val alarm: SharedAlarm? = null,
    val feed: SharedFeed? = null,
)

internal fun AlarmGroup.people() = "@$owner " + tr("and", "y") + " @$guest"

internal fun MainActivity.stamp(at: Long) = day(at) + " · " + time(at)

internal fun MainActivity.memberTime(
    g: AlarmGroup,
    person: String,
    at: Long,
    full: Boolean = false,
): String {
    val zone = g.zones[person]?.let { runCatching { ZoneId.of(it) }.getOrNull() }
    if (zone == null || zone == ZoneId.systemDefault()) return if (full) stamp(at) else time(at)
    val pattern =
        if (DateFormat.is24HourFormat(this)) "EEE d MMM · HH:mm z" else "EEE d MMM · h:mm a z"
    return Instant.ofEpochMilli(at)
        .atZone(zone)
        .format(java.time.format.DateTimeFormatter.ofPattern(pattern))
}

internal fun MainActivity.bothTimes(g: AlarmGroup, me: String, at: Long): String {
    if (!g.joined) return stamp(at)
    val other = g.other(me)
    val own = stamp(at)
    val theirs =
        if (g.zones.containsKey(other)) memberTime(g, other, at, true)
        else tr("Waiting for time zone", "Esperando zona horaria")
    return if (theirs == own) "${g.people()} · $own" else "@$me · $own\n@$other · $theirs"
}

internal fun rightsList(bits: Int, full: Boolean = true) =
    listOf(
            Rights.ADD to tr("Add alarms", "Añadir alarmas"),
            Rights.CONNECT to tr("Connect a calendar", "Conectar un calendario"),
            Rights.EDIT to tr("Edit group alarms", "Editar alarmas del grupo"),
            Rights.DELETE to tr("Delete group alarms", "Eliminar alarmas del grupo"),
        )
        .filter { (it.first and bits) != 0 && (full || it.first >= 4) }

internal fun rightsText(bits: Int) =
    rightsList(bits)
        .joinToString(" · ") { it.second }
        .ifEmpty { tr("Receive alarms only", "Solo recibir alarmas") }

@Composable
internal fun FormSheet(
    title: String,
    ok: String,
    enabled: Boolean,
    close: () -> Unit,
    accept: () -> Unit,
    locked: Boolean = false,
    body: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!locked) close() },
        modifier = Modifier.safeDrawingPadding().imePadding(),
        properties = androidx.compose.ui.window.DialogProperties(decorFitsSystemWindows = false),
        title = { Text(title, style = type.titleLarge) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = body,
            )
        },
        confirmButton = { Button(accept, enabled = enabled) { Text(ok) } },
        dismissButton = { TextButton(close, enabled = !locked) { Text(tr("Cancel", "Cancelar")) } },
    )
}

@Composable
internal fun ConfirmChange(
    review: ReviewChange,
    saving: Boolean,
    close: () -> Unit,
    message: String = "",
    checkingResult: Boolean = false,
    allowCancel: Boolean = true,
    confirm: () -> Unit,
) {
    val label =
        when {
            saving -> tr("Saving…", "Guardando…")
            checkingResult -> tr("Check result", "Comprobar resultado")
            else -> review.yes
        }
    FormSheet(review.title, label, !saving, close, confirm, locked = saving && !allowCancel) {
        if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (checkingResult && !saving)
            Hint(
                tr(
                    "The last reply didn’t arrive. Check whether the service saved this change.",
                    "No llegó la última respuesta. Comprueba si el servicio guardó el cambio.",
                ),
            )
        if (message.isNotEmpty())
            Text(
                message,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = colors.error,
            )
        Text(review.prompt, style = type.bodyLarge)
        if (
            review.body.optString("action") in
                listOf("edit", "remove", "leave", "disconnect", "block")
        )
            Hint(
                tr(
                    "A phone without a connection may still ring at its previous time.",
                    "Un teléfono sin conexión podría sonar a la hora anterior.",
                ),
            )
    }
}

@Composable
internal fun MemberEditor(
    view: SharedView,
    group: AlarmGroup?,
    close: () -> Unit,
    review: (ReviewChange) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(group?.name.orEmpty()) }
    var guest by rememberSaveable { mutableStateOf(group?.guest.orEmpty()) }
    var rights by rememberSaveable { mutableIntStateOf(group?.grants ?: Rights.DEFAULT) }
    val ready =
        validText(title.trim(), 32) &&
            guest.matches(Regex("[A-Za-z][A-Za-z0-9_]{2,23}")) &&
            !guest.equals(view.me, true)
    val member = guest.lowercase()
    FormSheet(
        if (group == null) tr("New alarm group", "Nuevo grupo")
        else tr("Member permissions", "Permisos del miembro"),
        tr("Review", "Revisar"),
        ready && rights != group?.grants,
        close,
        {
            val body =
                group?.action("rights", "grants" to rights)
                    ?: groupAction(
                        "invite",
                        "name" to title.trim(),
                        "guest" to member,
                        "grants" to rights,
                        "phoneZone" to ZoneId.systemDefault().id,
                    )
            val decision =
                if (group == null) tr("Invite @$member?", "¿Invitar a @$member?")
                else tr("Update permissions?", "¿Actualizar permisos?")
            val prompt =
                title.trim() +
                    "\n@${view.me} " +
                    tr("and", "y") +
                    " @$member\n\n" +
                    tr("Permissions for @$member", "Permisos de @$member") +
                    "\n" +
                    rightsText(rights) +
                    "\n\n" +
                    if (group == null)
                        tr(
                            "This invitation lasts 7 days. After joining, you share phone time zones and group alarms ring on both phones. Snooze, stop or leave independently.",
                            "Invitación válida por 7 días. Al unirse se comparten zonas horarias y las alarmas suenan en ambos teléfonos. Cada uno puede posponer, parar o salir.",
                        )
                    else
                        tr(
                            "Changes apply to existing alarms too. A member without Delete cannot delete alarms they created.",
                            "También afecta a las alarmas existentes. Sin Eliminar tampoco podrá borrar las que creó.",
                        )
            review(
                ReviewChange(
                    decision,
                    prompt,
                    body,
                    if (group == null) tr("Send invitation", "Enviar invitación")
                    else tr("Confirm", "Confirmar"),
                ),
            )
        },
    ) {
        if (group == null) {
            OutlinedTextField(
                title,
                { title = it.take(32) },
                Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(tr("Group name", "Nombre del grupo")) },
            )
            OutlinedTextField(
                guest,
                { guest = it.removePrefix("@").trim().take(24) },
                Modifier.fillMaxWidth(),
                singleLine = true,
                prefix = { Text("@") },
                label = { Text(tr("Friend’s username", "Usuario de tu amigo")) },
                supportingText = {
                    Text(
                        tr(
                            "Enter their Alarmoment username, without the @.",
                            "Escribe su usuario de Alarmoment sin la @.",
                        ),
                    )
                },
            )
        } else Text(group.name + " · @" + group.guest, style = type.titleMedium)
        Text(tr("Allow this member to", "Permitir a este miembro"), style = type.titleMedium)
        Column {
            for ((bit, label) in rightsList(15)) ToggleLine(label, rights and bit != 0) {
                rights = rights xor bit
            }
        }
        Hint(
            tr(
                "With Delete off, members can’t remove even the alarms they add. They can always disconnect their own calendar or leave.",
                "Sin Eliminar, ni siquiera podrá borrar las alarmas que añada. Siempre podrá desconectar su calendario o salir.",
            ),
        )
    }
}

@Composable
internal fun SharedAlarmEditor(
    a: MainActivity,
    view: SharedView,
    form: GroupForm,
    close: () -> Unit,
    review: (ReviewChange) -> Unit,
) {
    val g = checkNotNull(form.group)
    val old = form.alarm
    val friend = form.what == "friend"
    val zone = remember { old?.zone?.let(ZoneId::of) ?: ZoneId.systemDefault() }
    val base = remember {
        Instant.ofEpochMilli(old?.at ?: nextDayTime("07:00", System.currentTimeMillis(), zone))
            .atZone(zone)
    }
    var title by rememberSaveable { mutableStateOf(old?.title.orEmpty()) }
    var clock by rememberSaveable {
        mutableStateOf(base.toLocalTime().withSecond(0).withNano(0).toString())
    }
    var repeat by rememberSaveable { mutableIntStateOf(old?.days ?: 0) }
    var date by rememberSaveable {
        mutableStateOf(
            old?.takeIf { it.days == 0 && it.at > System.currentTimeMillis() }
                ?.let { base.toLocalDate().toString() },
        )
    }
    var others by rememberSaveable { mutableIntStateOf(old?.others ?: Rights.OTHERS) }
    val custom = rememberSaveable {
        mutableStateOf(old?.days != null && old.days !in listOf(0, 127, 31, 96))
    }
    val now = System.currentTimeMillis()
    val at =
        if (repeat == 0 && date != null)
            LocalDate.parse(date)
                .atTime(LocalTime.parse(clock))
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        else nextForDays(repeat, clock, now, zone)
    val valid = at > now && validText(title.trim(), 48) && (!custom.value || repeat != 0)
    val repeatLabel =
        Pattern.entries.find { it.days == repeat }?.label()
            ?: DayOfWeek.entries.filter { it.bit() and repeat != 0 }.joinToString { it.shortName() }
    val heading =
        when {
            friend -> tr("Friend code", "Código de amigo")
            old == null -> tr("Add group alarm", "Añadir alarma de grupo")
            else -> tr("Edit group alarm", "Editar alarma de grupo")
        }
    val local = a.bothTimes(g, view.me, at)
    val zoneName = zone.id.replace('_', ' ')
    val whenText = local
    FormSheet(
        heading,
        tr("Review", "Revisar"),
        valid,
        close,
        {
            val other = g.other(view.me)
            val action =
                when {
                    friend -> "requestCheck"
                    old == null -> "add"
                    else -> "edit"
                }
            val body = g.action(action, "title" to title.trim(), "at" to at)
            if (!friend) {
                body.put("days", repeat).put("zone", zone.id).put("others", others)
                if (old != null) body.put("alarm", old.id)
            }
            val prompt =
                if (friend)
                    tr(
                        "Ask @$other to help @${view.me} with “${title.trim()}”?\n$whenText\n\nOnly your phone rings, and only if @$other agrees first. Your friend gets a notification when it starts.",
                        "¿Pedir a @$other que ayude a @${view.me} con «${title.trim()}»?\n$whenText\n\nSolo sonará tu teléfono si @$other acepta. Tu amigo recibirá un aviso al empezar.",
                    )
                else
                    buildString {
                        append("${title.trim()}\n$whenText\n$repeatLabel · $zoneName\n\n")
                        append(
                            tr(
                                "For ${g.people()} in ${g.name}. Each phone rings independently.",
                                "Para ${g.people()} en ${g.name}. Cada teléfono sonará por separado.",
                            ),
                        )
                        if (old != null && old.days != 0)
                            append(
                                "\n" +
                                    tr(
                                        "Replaces all future repeats.",
                                        "Sustituye todas las repeticiones futuras.",
                                    ),
                            )
                        if (old == null || old.by == view.me) {
                            val permissions = others and (if (other == g.owner) 15 else g.grants)
                            append(
                                "\n\n@$other · " +
                                    when (permissions) {
                                        Rights.EDIT ->
                                            tr(
                                                "Can edit, cannot delete",
                                                "Puede editar, sin permiso para eliminar",
                                            )
                                        Rights.DELETE ->
                                            tr(
                                                "Can delete, cannot edit",
                                                "Puede eliminar, sin permiso para editar",
                                            )
                                        Rights.OTHERS ->
                                            tr("Can edit and delete", "Puede editar y eliminar")
                                        else ->
                                            tr(
                                                "Cannot edit or delete",
                                                "No puede editar ni eliminar",
                                            )
                                    },
                            )
                        }
                    }
            review(
                ReviewChange(
                    if (friend) tr("Ask your friend?", "¿Pedir ayuda?")
                    else if (old == null) tr("Add for both?", "¿Añadir para ambos?")
                    else tr("Update for both?", "¿Actualizar para ambos?"),
                    prompt,
                    body,
                ),
            )
        },
    ) {
        Text(
            if (friend)
                tr(
                    "Only you ring · @${g.other(view.me)} helps",
                    "Solo suena para ti · @${g.other(view.me)} te ayuda",
                )
            else g.people(),
            color = colors.primary,
            style = type.labelLarge,
        )
        OutlinedTextField(
            title,
            { title = it.take(48) },
            Modifier.fillMaxWidth(),
            label = { Text(tr("Shared label", "Nombre compartido")) },
            singleLine = true,
        )
        Action(
            if (DateFormat.is24HourFormat(a)) clock
            else
                base
                    .with(LocalTime.parse(clock))
                    .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a")),
            Icons.Outlined.Schedule,
        ) {
            val t = LocalTime.parse(clock)
            TimePickerDialog(
                    a,
                    { _, h, m -> clock = LocalTime.of(h, m).toString() },
                    t.hour,
                    t.minute,
                    DateFormat.is24HourFormat(a),
                )
                .show()
        }
        if (!friend) {
            Text(tr("Repeat", "Repetir"), style = type.titleSmall)
            Choices(
                Pattern.entries,
                if (custom.value) Pattern.CUSTOM
                else Pattern.entries.firstOrNull { it.days == repeat } ?: Pattern.CUSTOM,
                { it.label() },
            ) {
                custom.value = it == Pattern.CUSTOM
                if (!custom.value) repeat = it.days
                date = null
            }
            if (custom.value)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (d in DayOfWeek.entries) OptionChip(
                        repeat and d.bit() != 0,
                        d.shortName(),
                        Modifier,
                    ) {
                        repeat = repeat xor d.bit()
                    }
                }
        }
        if (repeat == 0 && !custom.value)
            OutlinedButton(
                {
                    val initial = Instant.ofEpochMilli(at).atZone(zone)
                    DatePickerDialog(
                            a,
                            { _, y, m, d -> date = LocalDate.of(y, m + 1, d).toString() },
                            initial.year,
                            initial.monthValue - 1,
                            initial.dayOfMonth,
                        )
                        .show()
                },
                Modifier.fillMaxWidth(),
            ) {
                Text(tr("Choose date", "Elegir fecha") + " · " + day(at))
            }
        if (at <= now)
            Text(tr("Choose a future time", "Elige una hora futura"), color = colors.error)
        else Hint(whenText + " · " + zoneName)
        if (friend) {
            Hint(
                tr(
                    "If they’re unavailable, a backup phrase opens after two minutes. You can always use a safety stop.",
                    "Si no puede responder, tendrás una frase alternativa tras dos minutos. Siempre puedes usar la salida de emergencia.",
                ),
            )
        } else if (old == null || old.by == view.me) {
            Text(
                tr("Permissions for this alarm", "Permisos de esta alarma"),
                style = type.titleSmall,
            )
            val member = g.other(view.me)
            Column {
                for ((bit, label) in rightsList(12, false)) {
                    val enabled = g.can(member, bit)
                    ToggleLine(label, enabled && others and bit != 0, enabled) {
                        others = others xor bit
                    }
                }
            }
            Hint(
                tr(
                    "Group permissions also apply. Only the alarm creator can change these limits.",
                    "También se aplican los permisos del grupo. Solo quien creó la alarma puede cambiar estos límites.",
                ),
            )
        }
    }
}
