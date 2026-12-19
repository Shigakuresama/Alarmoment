package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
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
        Info(Icons.Outlined.Handshake, summary, checkLabel(c.state) + " · @" + other)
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
                    tr(
                        "Your friend will need your one-use code. A backup and safety stop stay available.",
                        "Tu amigo necesitará tu código de un solo uso. Mantiene una alternativa y salida de emergencia.",
                    ),
                )
            }
            TextButton({
                act(
                    "declineCheck",
                    tr("Decline", "Rechazar"),
                    tr("No friend alarm will ring.", "No sonará el reto."),
                )
            }) {
                Text(tr("Decline", "Rechazar"))
            }
        }
        if (c.state == "accepted" && !mine && due) {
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
        if ((mine && c.state == "pending") || c.state == "accepted" && (!mine || !due))
            TextButton({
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
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var code by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var backup by rememberSaveable { mutableStateOf(false) }
    var wrong by rememberSaveable { mutableStateOf(false) }
    var ask by remember { mutableStateOf<ReviewChange?>(null) }
    var finished by remember { mutableStateOf(false) }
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
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    fun exit(outcome: String) {
        if (finished) return
        finished = true
        service.finishCheck(row, outcome)
    }
    LaunchedEffect(item?.state) {
        if (item?.state == "confirmed" && !finished) {
            finished = true
            engine.audio.solved(row.id)
            engine.complete(row.id)
        }
    }
    ask?.let { review ->
        ConfirmChange(
            review,
            state.saving,
            { ask = null },
            message = state.issue.takeIf { it.isNotEmpty() }?.let(::groupError).orEmpty(),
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
                TextButton({ exit("skipped") }, enabled = !finished) {
                    Text(tr("Safety stop", "Parada segura"), color = colors.error)
                }
            }
            Hint(
                tr(
                    "Safety stop ends the alarm now and marks it skipped.",
                    "La parada segura silencia la alarma y marca el reto como omitido.",
                ),
            )
            if (!backup) {
                if (!unlocked)
                    OutlinedButton({ guard.requestDismissKeyguard(a, null) }) {
                        Text(
                            tr(
                                "Unlock to reach your friend",
                                "Desbloquear para contactar con tu amigo",
                            ),
                        )
                    }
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
                        OutlinedButton(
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
                if (state.issue.isNotEmpty() && state.issue != "offline")
                    Hint(groupError(state.issue))
                Button(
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
                if (seconds > 0)
                    Hint(tr("Backup phrase in $seconds s", "Frase alternativa en $seconds s"))
                else
                    OutlinedButton(
                        {
                            backup = true
                            wrong = false
                        },
                        Modifier.fillMaxWidth(),
                    ) {
                        Text(tr("Use backup phrase", "Usar frase alternativa"))
                    }
            } else {
                Text(row.phrase, style = type.titleLarge)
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
                TextButton({
                    backup = false
                    wrong = false
                }) {
                    Text(tr("Enter friend code", "Introducir código de amigo"))
                }
            }
        }
    }
}
