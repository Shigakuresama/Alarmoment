package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

internal fun checkLabel(state: String) =
    when (state) {
        "accepted" -> tr("Accepted", "Aceptado")
        "pending" -> tr("Waiting for consent", "Pendiente de aceptación")
        "declined" -> tr("Declined", "Rechazado")
        "cancelled" -> tr("Cancelled", "Cancelado")
        "confirmed" -> tr("Friend confirmed", "Confirmado por un amigo")
        "backup" -> tr("Backup used", "Se usó la alternativa")
        "skipped" -> tr("Skipped", "Omitido")
        "partner_timeout" ->
            tr("Partner timed out · unlocked fairly", "Tu amigo no respondió · desbloqueado")
        "cheated" -> tr("Bypassed (cheat recorded)", "Evadido (trampa registrada)")
        else -> tr("Expired", "Caducado")
    }

@Composable
internal fun FriendCard(
    a: MainActivity,
    view: SharedView,
    g: AlarmGroup,
    c: SharedCheck,
    review: (ReviewChange) -> Unit,
) {
    val mine = c.by == view.me
    val other = g.other(view.me)
    val due = System.currentTimeMillis() >= c.at
    val summary = c.title + " · " + a.stamp(c.at)
    fun act(action: String, label: String, reason: String) {
        review(
            ReviewChange(
                label + "?",
                g.people() + "\n" + summary + "\n\n" + reason,
                g.action(action, "check" to c.id),
            ),
        )
    }
    Panel {
        Info(Artwork.HIGH_FIVE, summary, checkLabel(c.state) + " · @" + other)
        if (c.strict) StrictSummary(c)
        if (c.state == "cheated" && c.cheatReason.isNotBlank()) Hint(cheatReasonLabel(c.cheatReason))
        if (c.strict && c.state == "accepted" && !mine) PartnerCheckin(a, g, c)
        if (c.state == "pending" && !mine) {
            Text(
                tr(
                    "@$other wants a friend code. Only their phone will ring. You’ll be notified at the alarm time.",
                    "@$other te pide un código. Solo sonará su teléfono. Recibirás un aviso a esa hora.",
                ),
            )
            Action(tr("Agree to help", "Aceptar ayudar")) {
                act(
                    "acceptCheck",
                    tr("Agree to help", "Aceptar ayudar"),
                    if (c.strict)
                        tr(
                            "Strict accountability: your friend needs your one-use code to stop this alarm. There is no backup phrase or safety stop. If you don’t answer a check-in in time, it unlocks fairly.",
                            "Responsabilidad estricta: tu amigo necesita tu código de un solo uso para detener esta alarma. No hay frase alternativa ni parada segura. Si no respondes a un aviso a tiempo, se desbloquea sin penalización.",
                        )
                    else
                        tr(
                            "Your friend will need your one-use code. A backup and safety stop stay available.",
                            "Tu amigo necesitará tu código de un solo uso. Mantiene una alternativa y salida de emergencia.",
                        ),
                )
            }
            PlainButton({
                act(
                    "declineCheck",
                    tr("Decline", "Rechazar"),
                    tr("No friend alarm will ring.", "No sonará el reto."),
                )
            }) {
                Text(tr("Decline", "Rechazar"))
            }
        }
        if (c.state == "accepted" && !mine && (due || c.strict)) {
            if (c.asked)
                Text(
                    tr(
                        "@$other · I’m awake. Please send my code.",
                        "@$other · Ya desperté. Envíame mi código.",
                    ),
                )
            if (c.code.isNotBlank()) {
                Text(
                    c.code,
                    style = type.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 5.sp,
                )
                if (!c.sent)
                    Action(tr("Send code", "Enviar código"), Icons.AutoMirrored.Outlined.Send) {
                        act(
                            "sendCode",
                            tr("Send code", "Enviar código"),
                            tr(
                                "Show your code to @$other for this alarm only.",
                                "Muestra tu código a @$other solo para este reto.",
                            ),
                        )
                    }
                else Hint(tr("Code shared", "Código compartido"))
            } else
                Hint(
                    tr("Reconnect to get the code.", "Vuelve a conectarte para obtener el código."),
                )
        }
        val cancelable =
            (mine && c.state == "pending") || c.state == "accepted" && (!mine || !due)
        // Inside a strict check-in's lock the service refuses the requester's cancel.
        if (mine && c.cancelLocked(System.currentTimeMillis()))
            Hint(
                tr(
                    "Locked · This check-in can no longer be cancelled.",
                    "Bloqueado · Ya no se puede cancelar este reto.",
                ),
            )
        else if (cancelable)
            PlainButton({
                act(
                    "cancelCheck",
                    tr("Cancel check-in", "Cancelar reto"),
                    tr("End this check-in for both of you.", "Finalizar este reto para ambos."),
                )
            }) {
                Text(tr("Cancel check-in", "Cancelar reto"))
            }
    }
}

@Composable
private fun StrictSummary(c: SharedCheck) {
    val parts =
        listOfNotNull(
            tr("Strict accountability", "Responsabilidad estricta"),
            tr(
                "check-in every ${durationLabel(c.checkinIntervalMs / MINUTE_MS)}",
                "aviso cada ${durationLabel(c.checkinIntervalMs / MINUTE_MS)}",
            ).takeIf { c.checkinIntervalMs > 0 },
            tr(
                "${durationLabel(c.responseWindowMs / MINUTE_MS)} to answer",
                "${durationLabel(c.responseWindowMs / MINUTE_MS)} para responder",
            ).takeIf { c.responseWindowMs > 0 },
        )
    Hint(parts.joinToString(" · "))
}

/** Partner's side of a strict check-in: say you're still there, or send the code at any time. */
@Composable
private fun PartnerCheckin(a: MainActivity, g: AlarmGroup, c: SharedCheck) {
    val service = a.groups()
    val state by service.state.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(c.id) {
        while (true) {
            now = System.currentTimeMillis()
            delay(15_000)
        }
    }
    val urgent = c.checkinDue
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (urgent) colors.errorContainer else colors.secondaryContainer,
    ) {
        Column(
            Modifier.padding(14.dp).semantics(mergeDescendants = true) {
                if (urgent) liveRegion = LiveRegionMode.Polite
            },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (urgent) {
                val left = minutesToDeadline(c.checkinDeadlineAt, now)
                Text(
                    tr(
                        "Check in now · Unlocks for your friend in $left min",
                        "Confirma ahora · Se desbloquea para tu amigo en $left min",
                    ),
                    color = colors.onErrorContainer,
                    fontWeight = FontWeight.SemiBold,
                )
            } else if (c.nextCheckinAt > now)
                Text(
                    tr(
                        "Next check-in in ${minutesToDeadline(c.nextCheckinAt, now)} min",
                        "Próximo aviso en ${minutesToDeadline(c.nextCheckinAt, now)} min",
                    ),
                    color = colors.onSecondaryContainer,
                )
            val dueNow = now >= c.at
            MainButton(
                { service.confirmPartner(g, c.id) },
                Modifier.fillMaxWidth().heightIn(min = 52.dp),
                enabled = !state.saving && dueNow,
            ) {
                Text(tr("I'm still available (keep locked)", "Sigo disponible (mantener bloqueo)"))
            }
            if (!dueNow)
                Hint(
                    tr(
                        "Available once your friend’s alarm starts.",
                        "Disponible cuando empiece la alarma de tu amigo.",
                    ),
                )
        }
    }
}

/**
 * This screen can run before the first unlock. A friend can only reply. Neither a remote
 * cancellation nor a network failure can lock the device or count as a solved challenge.
 */
@Composable
internal fun FriendRing(a: RingActivity, row: Alarm, count: Int) {
    val engine = a.engine()
    val options = engine.options.read()
    val service = a.groups()
    val state by service.state.collectAsStateWithLifecycle()
    val account = state.view?.takeIf { it.uid == row.series }
    val g = account?.group(row.source.removePrefix("check:"))
    val item = g?.checks?.find { it.id == row.event && it.by == account.me }
    // Someone who could not leave a group reads why in Groups. Nothing here is ever "locked".
    val issue = state.issue.takeUnless { it == "locked" }.orEmpty()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var code by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var backup by rememberSaveable { mutableStateOf(false) }
    var wrong by rememberSaveable { mutableStateOf(false) }
    var ask by remember { mutableStateOf<ReviewChange?>(null) }
    var finished by remember { mutableStateOf(false) }
    var exitReview by rememberSaveable { mutableStateOf(false) }
    // Strict: no snooze, no backup phrase and no safety stop. Stored on the local alarm row so
    // it stays enforced even before the first unlock after a reboot.
    val strict = row.strictAccountability || item?.strict == true
    val seconds = ((row.start + 120000L - now + 999L) / 1000L).coerceAtLeast(0)
    val guard = a.getSystemService(android.app.KeyguardManager::class.java)
    val unlocked = remember(now) { a.unlocked() && !guard.isDeviceLocked }
    val ready =
        unlocked &&
            item != null &&
            !state.offline &&
            item.state == "accepted" &&
            item.remaining > 0 &&
            now >= row.start
    WhileVisible(a, true)
    LaunchedEffect(row.id) {
        var tick = 0
        while (true) {
            now = System.currentTimeMillis()
            if (tick++ % 30 == 0) AccountabilityLock.noteBattery(a)
            delay(1000)
        }
    }
    LaunchedEffect(strict, item?.id) {
        if (strict && item != null && !finished)
            AccountabilityLock.start(a, row.id, item.id, g.id, row.series)
    }
    fun exit(outcome: String) {
        if (finished) return
        finished = true
        service.finishCheck(row, outcome)
    }
    val capReached = strict && item != null && item.at > 0L && now >= item.at + 3L * 86_400_000L
    LaunchedEffect(item?.state, strict, capReached) {
        val stateNow = item?.state
        if (stateNow == "confirmed" && !finished) {
            finished = true
            AccountabilityLock.clear(a, row.id)
            engine.audio.solved(row.id)
            engine.complete(row.id)
        }
        // Strict checks only: partner timeout, 72h cap (including offline), or cancellation unlocks fairly.
        if (
            strict &&
                !finished &&
                (capReached || stateNow in setOf("partner_timeout", "expired", "cancelled"))
        ) {
            finished = true
            AccountabilityLock.clear(a, row.id)
            android.widget.Toast.makeText(
                    a,
                    when (stateNow) {
                        "cancelled" ->
                            tr(
                                "Your friend cancelled this check-in. Unlocked fairly.",
                                "Tu amigo canceló este reto. Desbloqueado sin penalización.",
                            )
                        "expired" ->
                            tr(
                                "This check-in expired. Unlocked fairly.",
                                "Este reto caducó. Desbloqueado sin penalización.",
                            )
                        else ->
                            tr(
                                "Your friend didn't respond in time. Unlocked fairly.",
                                "Tu amigo no respondió a tiempo. Desbloqueado sin penalización.",
                            )
                    },
                    android.widget.Toast.LENGTH_LONG,
                )
                .show()
            engine.audio.solved(row.id)
            engine.complete(row.id)
        }
    }
    if (exitReview)
        AlertDialog(
            onDismissRequest = { exitReview = false },
            title = { Text(tr("Use the emergency exit?", "¿Usar la salida de emergencia?")) },
            text = {
                Text(
                    tr(
                        "This stops the alarm now and counts as cheating. Your friend is told, and a reminder stays on Home for 7 days.",
                        "Detiene la alarma ahora y cuenta como trampa. Se avisará a tu amigo y verás un recordatorio en Inicio durante 7 días.",
                    ),
                )
            },
            confirmButton = {
                PlainButton({
                    exitReview = false
                    if (!finished) {
                        finished = true
                        val groupId = g?.id ?: row.source.removePrefix("check:")
                        val checkId = item?.id ?: row.event
                        service.emergencyExit(row, groupId, checkId)
                    }
                }) {
                    Text(tr("Exit and record cheat", "Salir y registrar trampa"), color = colors.error)
                }
            },
            dismissButton = {
                PlainButton({ exitReview = false }) { Text(tr("Stay", "Quedarme")) }
            },
        )
    ask?.let { review ->
        ConfirmChange(
            review,
            state.saving,
            { ask = null },
            message = issue.takeIf { it.isNotEmpty() }?.let(::groupError).orEmpty(),
        ) {
            service.mutate(review.body) { ok -> if (ok) ask = null }
        }
    }
    AlarmScene(a.engine().options.scene(fallback = options.face), a.time(row.fire), count) {
        Panel {
            val failed by engine.delivery.failed.collectAsStateWithLifecycle()
            val pause by engine.audio.pause.collectAsStateWithLifecycle()
            if (options.quiet && !failed) SoundStatus(pause?.alarmId == row.id)
            if (failed)
                Text(
                    tr(
                        "Normal audio couldn’t start. Check backup sound in Settings.",
                        "El audio no se inició. Revisa el respaldo en Ajustes.",
                    ),
                    color = colors.error,
                )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr("Friend code", "Código de amigo"),
                    Modifier.weight(1f),
                    style = type.titleMedium,
                )
                if (!strict)
                    PlainButton({ exit("skipped") }, enabled = !finished) {
                        Text(tr("Safety stop", "Parada segura"), color = colors.error)
                    }
            }
            if (strict) {
                Hint(
                    tr(
                        "Strict accountability · Only your friend's code ends this. If your friend stops checking in, it unlocks fairly.",
                        "Responsabilidad estricta · Solo el código de tu amigo lo termina. Si tu amigo deja de responder, se desbloquea sin penalización.",
                    ),
                )
                SoftButton(
                    { exitReview = true },
                    Modifier.fillMaxWidth(),
                    enabled = !finished,
                ) {
                    Text(
                        tr("Emergency exit (counts as cheating)", "Salida de emergencia (cuenta como trampa)"),
                        color = colors.error,
                    )
                }
            } else
                Hint(
                    tr(
                        "Safety stop ends the alarm now and marks it skipped.",
                        "La parada segura silencia la alarma y marca el reto como omitido.",
                    ),
                )
            if (!backup) {
                if (!unlocked)
                    SoftButton({ guard.requestDismissKeyguard(a, null) }) {
                        Text(
                            tr(
                                "Unlock to reach your friend",
                                "Desbloquear para contactar con tu amigo",
                            ),
                        )
                    }
                else if (strict && (state.offline || item?.state != "accepted"))
                    Text(
                        tr(
                            "Friend code unavailable. Reconnect, or wait for your friend.",
                            "Código no disponible. Vuelve a conectarte o espera a tu amigo.",
                        ),
                    )
                else if (state.offline || item == null || item.state != "accepted")
                    Text(
                        tr(
                            "Friend code unavailable. You can still use the backup or safety stop.",
                            "Código no disponible. Puedes usar la alternativa o la parada segura.",
                        ),
                    )
                if (unlocked && item != null && item.state == "accepted") {
                    if (item.sent && item.code.isNotBlank()) {
                        Text(
                            tr("Your friend replied", "Tu amigo respondió"),
                            style = type.labelLarge,
                        )
                        Text(
                            item.code,
                            style = type.headlineLarge,
                            letterSpacing = 5.sp,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    } else if (item.asked) {
                        Text(
                            tr(
                                "Code requested · Waiting for your friend",
                                "Código solicitado · Esperando a tu amigo",
                            ),
                        )
                    } else if (ready) {
                        SoftButton(
                            {
                                ask =
                                    ReviewChange(
                                        tr("Ask for the code?", "¿Pedir el código?"),
                                        tr(
                                            "Send “I’m awake. Please send my code.” to your friend for this alarm only.",
                                            "Enviar «Ya desperté. Envíame mi código.» a tu amigo para este reto.",
                                        ),
                                        g.action("askCode", "check" to item.id),
                                        tr("Send request", "Enviar solicitud"),
                                    )
                            },
                            Modifier.fillMaxWidth(),
                            enabled = !state.saving,
                        ) {
                            Text(tr("Message my friend", "Escribir a mi amigo"))
                        }
                    }
                    if (item.remaining == 0)
                        Text(
                            if (strict)
                                tr(
                                    "No attempts left. Ask your friend to cancel this check-in, or wait for the next check-in window to unlock fairly.",
                                    "Sin intentos. Pide a tu amigo que cancele este reto o espera la próxima ventana de aviso para desbloquear sin penalización.",
                                )
                            else
                                tr(
                                    "No attempts left. Use backup or safety stop.",
                                    "Sin intentos. Usa la alternativa o la parada segura.",
                                ),
                        )
                }
                OutlinedTextField(
                    code,
                    { next ->
                        if (next.length <= 6 && next.all { it in '0'..'9' }) {
                            if (code != next && options.quiet) engine.audio.interact(row.id)
                            code = next
                            wrong = false
                        }
                    },
                    Modifier.fillMaxWidth().onFocusChanged {
                        if (it.isFocused && options.quiet) engine.audio.interact(row.id)
                    },
                    singleLine = true,
                    enabled = ready && !finished && !state.saving,
                    isError = wrong,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    label = { Text(tr("Six-digit code", "Código de seis cifras")) },
                )
                if (wrong)
                    Text(
                        tr(
                            "Check the code. Attempts left",
                            "Revisa el código. Intentos restantes",
                        ) + " · " + (item?.remaining ?: 0),
                        color = colors.error,
                    )
                if (issue.isNotEmpty() && issue != "offline") Hint(groupError(issue))
                MainButton(
                    {
                        if (item != null) {
                            val previous = item.remaining
                            service.mutate(
                                g.action("verifyCode", "check" to item.id, "code" to code),
                            ) { ok ->
                                val remaining =
                                    service.state.value.view
                                        ?.group(g.id)
                                        ?.checks
                                        ?.find { it.id == item.id }
                                        ?.remaining
                                if (ok && remaining != null && remaining < previous) {
                                    wrong = true
                                    code = ""
                                }
                            }
                        }
                    },
                    Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    enabled = ready && code.length == 6 && !state.saving && !finished,
                ) {
                    Text(tr("Verify and stop", "Verificar y parar"))
                }
                if (unlocked && g != null) FriendDialer(a, row, state.contacts[g.id].orEmpty())
                if (strict) Unit
                else if (seconds > 0)
                    Hint(tr("Backup phrase in $seconds s", "Frase alternativa en $seconds s"))
                else
                    SoftButton(
                        {
                            backup = true
                            wrong = false
                        },
                        Modifier.fillMaxWidth(),
                    ) {
                        Text(tr("Use backup phrase", "Usar frase alternativa"))
                    }
            } else {
                val tones = letterColors(colors.surface)
                Text(
                    remember(row.phrase, answer, tones) { markedText(answer, row.phrase, tones) },
                    style = type.titleLarge,
                )
                Hint(
                    tr(
                        "Type this phrase to record Backup used.",
                        "Escribe la frase para registrar Alternativa utilizada.",
                    ),
                )
                OutlinedTextField(
                    answer,
                    {
                        val next = it.take(100)
                        if (answer != next && options.quiet) engine.audio.interact(row.id)
                        answer = next
                        wrong = false
                    },
                    Modifier.fillMaxWidth().onFocusChanged {
                        if (it.isFocused && options.quiet) engine.audio.interact(row.id)
                    },
                    singleLine = true,
                    label = { Text(tr("Backup phrase", "Frase alternativa")) },
                    isError = wrong,
                )
                Action(tr("Stop with backup", "Parar con alternativa")) {
                    if (Puzzle(row.phrase, row.phrase).matches(answer)) exit("backup")
                    else {
                        wrong = true
                    }
                }
                PlainButton({
                    backup = false
                    wrong = false
                }) {
                    Text(tr("Enter friend code", "Introducir código de amigo"))
                }
            }
        }
    }
}
