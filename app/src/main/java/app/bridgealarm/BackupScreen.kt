package app.bridgealarm

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import kotlinx.coroutines.*

private fun backupCounts(alarms: Int, reminders: Int): String {
    val personal =
        if (alarms == 1) tr("1 personal alarm", "1 alarma personal")
        else tr("$alarms personal alarms", "$alarms alarmas personales")
    val bubbles =
        if (reminders == 1) tr("1 reminder", "1 recordatorio")
        else tr("$reminders reminders", "$reminders recordatorios")
    return "$personal · $bubbles"
}

private fun RestoreSet.summary() = backupCounts(alarms.size, reminders.size)

private fun RestoreReport.message(): String =
    if (alarms == 0 && reminders == 0)
        tr(
            "Everything in this backup is already on this phone.",
            "Todo lo de esta copia ya está en el teléfono.",
        )
    else
        tr("Restored paused", "Restaurado en pausa") +
            " · " +
            backupCounts(alarms, reminders) +
            "\n" +
            tr("Existing items stayed the same.", "Se conservaron los elementos existentes.")

@Composable
internal fun BackupScreen(a: MainActivity, view: ViewData, open: (Destination) -> Unit) {
    val service = a.groups()
    val mode by service.access.mode.collectAsStateWithLifecycle()
    val session by service.state.collectAsStateWithLifecycle()
    when (mode) {
        SharingMode.PERSONAL,
        SharingMode.OFF ->
            Panel {
                Info(
                    Icons.Outlined.Lock,
                    tr("Personal alarms only", "Solo alarmas personales"),
                    tr(
                        "Online tools are off on this phone. Your alarms and reminders still work.",
                        "Las herramientas en línea están desactivadas. Tus alarmas y recordatorios siguen funcionando.",
                    ),
                )
                Action(tr("Go to alarms", "Ver alarmas")) { open(Destination.ALARMS) }
            }
        SharingMode.ASK ->
            Panel {
                var reviewed by remember { mutableStateOf(false) }
                var failed by remember { mutableStateOf(false) }
                if (reviewed) {
                    Info(
                        Icons.Outlined.Cloud,
                        tr("Optional online tools", "Herramientas en línea opcionales"),
                        tr(
                            "Continuing enables Groups and backups and may restore a previous sign-in. Nothing is backed up until you choose a destination and confirm. Only share with adults you know. Turn off Groups in Settings before lending the phone to a child.",
                            "Al continuar se habilitan Grupos y las copias. Se puede recuperar una sesión anterior. Solo se crea una copia si eliges un destino y confirmas. Comparte solo con adultos conocidos. Desactiva Grupos en Ajustes antes de prestar el teléfono a un menor.",
                        ),
                    )
                    Action(tr("Enable account tools", "Activar herramientas de cuenta")) {
                        if (service.access.choose(true)) service.restoreOnLaunch()
                        else failed = true
                    }
                    TextButton({ open(Destination.ALARMS) }) {
                        Text(tr("Use personal alarms", "Usar alarmas personales"))
                    }
                } else
                    BirthDate({ open(Destination.ALARMS) }) { adult ->
                        if (adult) reviewed = true else failed = !service.access.choose(false)
                    }
                if (failed) Text(tr("Try again.", "Vuelve a intentarlo."), color = colors.error)
                Privacy(a)
            }
        SharingMode.ADULT ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                FeatureGuide(a, Destination.BACKUP)
                key(session.view?.uid) { BackupControls(a, view, session, open) }
            }
    }
}

private enum class BackupChoice {
    FILE,
    ACCOUNT,
    READ,
}

@Composable
private fun BackupControls(
    a: MainActivity,
    view: ViewData,
    session: GroupState,
    open: (Destination) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val entries by a.bubbles.reminders.collectAsStateWithLifecycle()
    val snapshot = RestoreSet(view.alarms.filter { it.canExport() }, entries)
    val account = session.view
    val cloud = remember(account?.uid) { account?.let { CloudBackup(a.groups(), it.uid) } }
    var info by remember { mutableStateOf<CloudCopy?>(null) }
    var status by remember { mutableStateOf("") }
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var choice by remember { mutableStateOf<BackupChoice?>(null) }
    var busy by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<RestoreSet?>(null) }
    var restored by remember { mutableStateOf<RestoreReport?>(null) }
    var showAccount by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val hasData = view.ready && snapshot.size > 0

    fun runJob(action: suspend () -> Unit) {
        if (busy || !a.groups().access.allowed) return
        busy = true
        restored = null
        status = ""
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RemoteError) {
                info = null
                status =
                    tr(
                        "Couldn’t confirm the account backup. Check your connection and backup status before trying again.",
                        "No se pudo confirmar la copia de la cuenta. Revisa la conexión y el estado de la copia antes de reintentar.",
                    )
            } catch (large: OversizedBackup) {
                status = large.message.orEmpty()
            } catch (unsupported: UnsupportedBackupVersionException) {
                status =
                    unsupported.message
                        ?: tr(
                            "Update Alarmoment to restore this backup",
                            "Actualiza Alarmoment para restaurar esta copia",
                        )
            } catch (_: Exception) {
                status =
                    tr(
                        "Couldn’t finish. Check the file, available space and passphrase.",
                        "No se pudo completar. Revisa el archivo, el espacio disponible y la contraseña.",
                    )
            } finally {
                busy = false
            }
        }
    }

    val saveFile =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream"),
        ) { uri ->
            val content = bytes
            bytes = null
            if (uri != null && content != null)
                runJob {
                    BackupStorage.save(a, uri, content)
                    status =
                        tr(
                            "Encrypted file saved. Check your provider for upload status.",
                            "Archivo cifrado guardado. Comprueba la subida en tu proveedor.",
                        )
                }
            else if (uri != null)
                status = tr("Create the backup again.", "Vuelve a crear la copia.")
        }
    val openFile =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                runJob {
                    bytes = BackupStorage.load(a, uri)
                    choice = BackupChoice.READ
                }
        }

    fun reviewRestore() {
        val set = review ?: return
        review = null
        busy = true
        a.engine().restorePaused(set) { result ->
            restored = result
            busy = false
            status =
                result?.message()
                    ?: tr(
                        "Restore couldn’t finish. Review your alarms.",
                        "No se pudo terminar. Revisa tus alarmas.",
                    )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Illustration(Artwork.CLOUD, Modifier.size(54.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("Encrypted backup", "Copia cifrada"),
                        style = type.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Hint(snapshot.summary())
                }
            }
            Hint(
                tr(
                    "Includes personal alarm labels, times, repeat days, challenges and phrases, plus reminder text, schedules and styles, even when paused. Excludes calendars, groups, sign-in details, photos, GIFs, and audio files.",
                    "Incluye nombres, horas, días, retos y frases de las alarmas personales y el texto, los horarios y estilos de los recordatorios, incluso los pausados. Excluye calendarios, grupos, datos de acceso, fotos, GIF y archivos de audio.",
                ),
            )
            Hint(
                tr(
                    "Manual copies only. Keep your passphrase somewhere safe. We can’t recover it.",
                    "Copias manuales. Guarda tu contraseña en un lugar seguro. No podemos recuperarla.",
                ),
            )
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (status.isNotEmpty())
                Text(
                    status,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.primary,
                )
            restored?.let { saved ->
                if (saved.alarms > 0)
                    OutlinedButton({ open(Destination.ALARMS) }, Modifier.fillMaxWidth()) {
                        Text(tr("Review paused alarms", "Ver alarmas en pausa"))
                    }
                if (saved.reminders > 0)
                    OutlinedButton({ open(Destination.BUBBLES) }, Modifier.fillMaxWidth()) {
                        Text(tr("Review paused reminders", "Ver recordatorios en pausa"))
                    }
            }
        }
        Panel {
            Text(
                tr("Drive or another folder", "Drive u otra carpeta"),
                style = type.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Hint(
                tr(
                    "Choose Google Drive if it appears in the Android file picker, or save on this phone.",
                    "Elige Google Drive si aparece en el selector de Android o guarda en este teléfono.",
                ),
            )
            Button(
                { choice = BackupChoice.FILE },
                Modifier.fillMaxWidth(),
                enabled = !busy && hasData,
            ) {
                Text(tr("Save encrypted file", "Guardar archivo cifrado"))
            }
            OutlinedButton(
                {
                    runCatching { openFile.launch(arrayOf("*/*")) }
                        .onFailure {
                            status =
                                tr("No file picker available.", "No hay un selector de archivos.")
                        }
                },
                Modifier.fillMaxWidth(),
                enabled = !busy,
            ) {
                Text(tr("Restore from file", "Restaurar desde archivo"))
            }
        }
        if (pinned(BuildConfig.SHARING_ORIGIN))
            Panel {
                Text(
                    tr("Alarmoment account", "Cuenta de Alarmoment"),
                    style = type.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                val previous = info
                when {
                    !session.ready -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    account == null && pinned(session.server) -> {
                        Hint(
                            tr(
                                "Store one encrypted copy privately with Alarmoment. You don’t have to join a group.",
                                "Guarda una copia cifrada privada en Alarmoment. No tienes que unirte a ningún grupo.",
                            ),
                        )
                        OutlinedButton(
                            { showAccount = !showAccount },
                            Modifier.fillMaxWidth(),
                            enabled = !busy && !session.saving,
                        ) {
                            Text(
                                if (showAccount) tr("Hide sign-in", "Ocultar acceso")
                                else
                                    tr("Sign in or create an account", "Entrar o crear una cuenta"),
                            )
                        }
                    }
                    account == null ||
                        cloud == null ||
                        account.restored ||
                        !pinned(session.server) -> {
                        Hint(
                            tr(
                                "Sign out in Groups, then sign back in to confirm your account.",
                                "Cierra la sesión en Grupos y vuelve a entrar para confirmar tu cuenta.",
                            ),
                        )
                        OutlinedButton({ open(Destination.GROUPS) }, Modifier.fillMaxWidth()) {
                            Text(tr("Open Groups", "Abrir Grupos"))
                        }
                    }
                    previous == null -> {
                        Hint(
                            tr(
                                "Signed in as ${account.me}. The backup is private and never shared with groups.",
                                "Sesión de ${account.me}. La copia es privada y no se comparte con grupos.",
                            ),
                        )
                        OutlinedButton(
                            { runJob { info = cloud.status() } },
                            Modifier.fillMaxWidth(),
                            enabled = !busy && !session.saving,
                        ) {
                            Text(tr("Check backup status", "Consultar estado de la copia"))
                        }
                    }
                    else -> {
                        Hint(
                            if (previous.exists)
                                tr("Last backup · ", "Última copia · ") +
                                    day(previous.saved) +
                                    " · " +
                                    a.time(previous.saved)
                            else tr("No backup saved yet.", "Aún no hay una copia."),
                        )
                        Button(
                            { choice = BackupChoice.ACCOUNT },
                            Modifier.fillMaxWidth(),
                            enabled = !busy && hasData && !account.restricted,
                        ) {
                            Text(
                                if (previous.exists)
                                    tr("Replace account backup", "Reemplazar copia de la cuenta")
                                else tr("Back up to account", "Guardar en la cuenta"),
                            )
                        }
                        if (previous.exists) {
                            OutlinedButton(
                                {
                                    runJob {
                                        bytes = cloud.read(previous)
                                        choice = BackupChoice.READ
                                    }
                                },
                                Modifier.fillMaxWidth(),
                                enabled = !busy && !account.restricted,
                            ) {
                                Text(tr("Restore from account", "Restaurar desde la cuenta"))
                            }
                            TextButton({ deleting = true }, enabled = !busy) {
                                Text(
                                    tr("Delete account backup", "Eliminar copia de la cuenta"),
                                    color = colors.error,
                                )
                            }
                        }
                    }
                }
            }
        if (showAccount && session.ready && account == null && pinned(session.server)) {
            SignIn(a, session, forBackup = true)
        }
    }

    choice?.let { operation ->
        val writing = operation != BackupChoice.READ
        val previous = info
        BackupPassword(
            writing,
            operation == BackupChoice.ACCOUNT && previous?.exists == true,
            cancel = {
                choice = null
                bytes = null
            },
        ) { pass ->
            choice = null
            runJob {
                try {
                    if (writing) {
                        val archive =
                            withContext(Dispatchers.Default) { BackupArchive.lock(snapshot, pass) }
                        if (operation == BackupChoice.FILE) {
                            bytes = archive
                            saveFile.launch("Alarmoment-${LocalDate.now()}.alarmoment")
                        } else {
                            info = checkNotNull(cloud).write(checkNotNull(previous), archive)
                            status = tr("Account backup saved.", "Copia guardada en la cuenta.")
                        }
                    } else {
                        val data = checkNotNull(bytes)
                        review =
                            withContext(Dispatchers.Default) { BackupArchive.unlock(data, pass) }
                        bytes = null
                    }
                } finally {
                    pass.fill('\u0000')
                }
            }
        }
    }
    review?.let { set ->
        AlertDialog(
            onDismissRequest = { review = null },
            title = { Text(tr("Review restore", "Revisar restauración")) },
            text = {
                Text(
                    set.summary() +
                        "\n\n" +
                        tr(
                            "New copies will be paused. Existing items won’t be replaced. Restored alarms use your current sound.",
                            "Se añadirán en pausa sin reemplazar los existentes. Las alarmas usarán el sonido actual.",
                        ),
                )
            },
            dismissButton = { TextButton({ review = null }) { Text(tr("Cancel", "Cancelar")) } },
            confirmButton = {
                Button({ reviewRestore() }) { Text(tr("Restore paused", "Restaurar en pausa")) }
            },
        )
    }
    if (deleting && info != null && cloud != null)
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(tr("Delete this backup?", "¿Eliminar esta copia?")) },
            text = {
                Text(
                    tr(
                        "Only the encrypted copy on Alarmoment’s server will be removed. Your account and alarms stay intact.",
                        "Solo se eliminará la copia cifrada del servidor de Alarmoment. Tu cuenta y alarmas se conservarán.",
                    ),
                )
            },
            dismissButton = { TextButton({ deleting = false }) { Text(tr("Cancel", "Cancelar")) } },
            confirmButton = {
                TextButton({
                    deleting = false
                    runJob {
                        info = cloud.delete(checkNotNull(info))
                        status = tr("Backup deleted.", "Copia eliminada.")
                    }
                }) {
                    Text(tr("Delete", "Eliminar"), color = colors.error)
                }
            },
        )
}

@Composable
private fun BackupPassword(
    writing: Boolean,
    replacing: Boolean,
    cancel: () -> Unit,
    submit: (CharArray) -> Unit,
) {
    // Never save passphrases in the activity bundle or persist them on disk.
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val valid = password.length >= 12 && password.isNotBlank() && (!writing || password == repeat)
    AlertDialog(
        onDismissRequest = cancel,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = {
            Text(
                if (writing) tr("Protect your backup", "Protege tu copia")
                else tr("Unlock backup", "Desbloquear copia"),
            )
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (replacing)
                    Text(
                        tr(
                            "Saving replaces your current account backup.",
                            "Guardar reemplaza la copia actual de tu cuenta.",
                        ),
                    )
                Hint(
                    tr(
                        "Use a separate passphrase of at least 12 characters. It stays on this phone.",
                        "Usa una contraseña distinta de al menos 12 caracteres. No sale de este teléfono.",
                    ),
                )
                @Composable
                fun field(value: String, label: String, change: (String) -> Unit) {
                    OutlinedTextField(
                        value,
                        { change(it.take(150)) },
                        label = { Text(label) },
                        singleLine = true,
                        keyboardOptions =
                            KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false,
                            ),
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
                field(password, tr("Backup passphrase", "Contraseña de la copia")) { password = it }
                if (writing)
                    field(repeat, tr("Repeat passphrase", "Repite la contraseña")) { repeat = it }
            }
        },
        dismissButton = { TextButton(cancel) { Text(tr("Cancel", "Cancelar")) } },
        confirmButton = {
            Button(
                {
                    submit(password.toCharArray())
                    password = ""
                    repeat = ""
                },
                enabled = valid,
            ) {
                Text(
                    if (writing) tr("Encrypt & save", "Cifrar y guardar")
                    else tr("Review restore", "Revisar restauración"),
                )
            }
        },
    )
}
