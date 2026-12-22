package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.*
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.launch

internal fun groupError(code: String) =
    when (code) {
        "offline" ->
            tr(
                "Groups is offline. Alarms already scheduled on this phone can still ring. Reconnect to check for changes.",
                "Grupos sin conexión. Las alarmas programadas en este teléfono pueden seguir sonando. Conéctate para ver los cambios.",
            )
        "locked" ->
            tr(
                "This check-in is locked. Changes are no longer allowed this close to the alarm.",
                "Este reto está bloqueado. Ya no se permiten cambios tan cerca de la alarma.",
            )
        "restricted" ->
            tr(
                "Sharing is restricted for this account.",
                "Esta cuenta tiene restringido el acceso a grupos.",
            )
        "check_result" ->
            tr(
                "Check the previous save before starting another.",
                "Comprueba el guardado anterior antes de continuar.",
            )
        "unknown_save" ->
            tr(
                "This confirmation is too old to verify. The service may already have saved it. Compare your draft with the current schedule before making a new change.",
                "La confirmación es demasiado antigua. El servicio podría haber guardado el cambio. Compara tu borrador con el horario actual antes de hacer otro cambio.",
            )
        "not_saved" ->
            tr(
                "The service has no record of this save. Your draft is here. Review before retrying.",
                "El servicio no tiene este cambio. Se conserva tu borrador. Revísalo antes de volver a enviarlo.",
            )
        "terms" ->
            tr(
                "To register, read and accept the group terms.",
                "Para registrarte, lee y acepta las condiciones de los grupos.",
            )
        "upgrade" -> tr("Update Alarmoment to continue.", "Actualiza Alarmoment para continuar.")
        "previous_server" ->
            tr(
                "This account belongs to an earlier service. No data has been transferred.",
                "Esta cuenta pertenece a un servicio anterior. No se han transferido datos.",
            )
        "clock" ->
            tr(
                "Use automatic date and time on this phone, then sync again.",
                "Activa la hora y fecha automáticas y vuelve a sincronizar.",
            )
        "calendar_changed" ->
            tr(
                "Calendar changed. Review its current times before sharing.",
                "El calendario cambió. Revisa los horarios antes de compartir.",
            )
        "replacement" ->
            tr(
                "This account already has a phone. Confirm to move it here.",
                "La cuenta ya tiene un teléfono. Confirma para trasladarla aquí.",
            )
        "session" ->
            tr(
                "This session ended. Sign in again to receive group alarms.",
                "Sesión finalizada. Vuelve a entrar para recibir alarmas del grupo.",
            )
        "stale" ->
            tr(
                "The group changed during review. Check the new details before confirming again.",
                "El grupo cambió mientras revisabas. Comprueba los datos antes de confirmar otra vez.",
            )
        "permission" ->
            tr(
                "You no longer have permission to make this change.",
                "Ya no tienes permiso para este cambio.",
            )
        "unavailable",
        "missing" ->
            tr(
                "This item is no longer available. Check the latest group details.",
                "Este elemento ya no está disponible. Revisa los detalles del grupo.",
            )
        "login" -> tr("Check your username and password.", "Revisa tu usuario y contraseña.")
        "handle" ->
            tr(
                "Use 3–24 letters, numbers or underscores. Start with a letter.",
                "Usa de 3 a 24 letras, números o guiones bajos. Empieza con una letra.",
            )
        "password" ->
            tr(
                "Choose a password between 12 and 128 characters.",
                "Elige una contraseña de 12 a 128 caracteres.",
            )
        "name_used" ->
            tr("That username is taken. Choose another.", "Ese usuario ya existe. Elige otro.")
        "google_off" ->
            tr(
                "Google sign-in is unavailable. Use your Alarmoment username.",
                "Google no está disponible. Usa tu usuario de Alarmoment.",
            )
        "no_google" ->
            tr(
                "Add a Google account on this device or sign in with an Alarmoment username.",
                "Añade una cuenta de Google en este teléfono o usa tu nombre de usuario de Alarmoment.",
            )
        "google_failed" ->
            tr(
                "Google sign-in wasn’t verified. Try again.",
                "No se pudo verificar el acceso con Google. Intenta de nuevo.",
            )
        "linked" ->
            tr(
                "That Google account already has a connection.",
                "Esa cuenta de Google ya está conectada.",
            )
        "slow" ->
            tr(
                "Too many requests. Wait a minute and retry.",
                "Demasiados intentos. Espera un minuto.",
            )
        "time" ->
            tr(
                "Choose a future time within the next year.",
                "Elige una hora futura dentro del próximo año.",
            )
        "recent_login" ->
            tr(
                "Sign out and back in first. You can also delete your account in Settings → About & privacy.",
                "Cierra la sesión y vuelve a entrar. También puedes eliminar tu cuenta en Ajustes → Información y privacidad.",
            )
        "duplicate" ->
            tr(
                "Already connected. Check the existing group or calendar.",
                "Ya está conectado. Revisa el grupo o calendario.",
            )
        "self" -> tr("Invite someone with a different username.", "Invita a otra persona.")
        "no_match" ->
            tr(
                "Couldn’t send the invitations. Check each Alarmoment username.",
                "No se pudieron enviar las invitaciones. Revisa cada usuario de Alarmoment.",
            )
        "private_group" ->
            tr(
                "Create a new group to keep this calendar, check-in or member’s alarm private.",
                "Crea otro grupo para mantener en privado el calendario, el reto o la alarma de otro miembro.",
            )
        "calendar_limit" ->
            tr(
                "Narrow this calendar rule to 60 upcoming times.",
                "Reduce la regla a 60 horas próximas.",
            )
        "limit" -> tr("This group has reached its limit.", "El grupo alcanzó su límite.")
        "server",
        "redirect" ->
            tr(
                "A secure connection to Alarmoment is unavailable. Try again later.",
                "No se pudo establecer una conexión segura con Alarmoment. Vuelve a intentarlo más tarde.",
            )
        else ->
            tr(
                "Couldn’t finish. Refresh the group before trying again.",
                "No se pudo completar. Actualiza el grupo antes de reintentar.",
            )
    }

private fun MainActivity.google(
    server: String,
    name: String,
    linking: Boolean,
    register: Boolean = false,
) {
    val service = groups()
    service.googleStart(server) { setup ->
        if (setup != null && service.access.allowed && !isFinishing && !isDestroyed)
            lifecycleScope.launch {
                try {
                    val option =
                        GetSignInWithGoogleOption.Builder(setup.client)
                            .setNonce(setup.nonce)
                            .build()
                    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                    val result =
                        CredentialManager.create(this@google)
                            .getCredential(this@google, request)
                            .credential
                    require(
                        result is CustomCredential &&
                            result.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL,
                    )
                    service.googleFinish(
                        server,
                        name,
                        GoogleIdTokenCredential.createFrom(result.data).idToken,
                        linking,
                        register,
                    )
                } catch (_: GetCredentialCancellationException) {
                    service.dismiss()
                } catch (_: NoCredentialException) {
                    service.state.value = service.state.value.copy(issue = "no_google")
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    service.state.value = service.state.value.copy(issue = "google_failed")
                }
            }
    }
}

@Composable
internal fun GroupProblem(a: MainActivity, s: GroupState) {
    if (s.issue.isNotEmpty())
        Surface(color = colors.tertiaryContainer, shape = Shell) {
            Row(
                Modifier.fillMaxWidth()
                    .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    groupError(s.issue),
                    style = type.bodyMedium,
                    color = colors.onTertiaryContainer,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                IconButton({ a.groups().dismiss() }) {
                    Icon(Icons.Outlined.Close, tr("Dismiss message", "Ocultar aviso"))
                }
            }
        }
}

@Composable
internal fun SignIn(a: MainActivity, s: GroupState, forBackup: Boolean = false) {
    val health = sharingConnection(a.groups(), s.server, showGroupGuide = !forBackup) ?: return
    AccountForm(a, s, health)
}

@Composable
internal fun AccountForm(a: MainActivity, s: GroupState, health: ServiceHealth) {
    val focus = LocalFocusManager.current
    var register by rememberSaveable { mutableStateOf(true) }
    val server = s.server
    var name by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var agreed by rememberSaveable { mutableStateOf(false) }
    val handle = userHandle.matches(name.trim())
    val valid = !s.saving && (!register || (agreed && handle))
    var move by remember { mutableStateOf(false) }
    var google by remember { mutableStateOf(false) }
    if (move || google) {
        AlertDialog(
            onDismissRequest = {
                move = false
                google = false
            },
            title = {
                Text(
                    if (google) tr("Continue with Google?", "¿Continuar con Google?")
                    else tr("Use this phone?", "¿Usar este teléfono?"),
                )
            },
            text = {
                Text(
                    tr(
                        "Signing in here makes this the only phone for your Alarmoment account. A previous phone may still ring until it reconnects. No calendars will be shared.",
                        "Este será el único teléfono de tu cuenta de Alarmoment. Un teléfono anterior podría sonar hasta volver a conectarse. No se compartirán calendarios.",
                    ),
                )
            },
            confirmButton = {
                TextButton({
                    if (google) a.google(server, name, false, register)
                    else
                        a.groups().signIn(server, name, password, false, true) {
                            if (it) password = ""
                        }
                    move = false
                    google = false
                }) {
                    Text(tr("Confirm", "Confirmar"))
                }
            },
            dismissButton = {
                TextButton({
                    move = false
                    google = false
                }) {
                    Text(tr("Cancel", "Cancelar"))
                }
            },
        )
    }
    Panel {
        Choices(
            listOf(true, false),
            register,
            { if (it) tr("Create account", "Crear cuenta") else tr("Sign in", "Entrar") },
        ) {
            focus.clearFocus()
            register = it
            a.groups().dismiss()
        }

        @Composable
        fun GoogleOption() {
            if (!health.google) return
            Hint(
                if (register)
                    tr(
                        "Choose a username and accept the terms above. With Google, you don’t need an Alarmoment password.",
                        "Elige un usuario y acepta las condiciones de arriba. Con Google no necesitas una contraseña de Alarmoment.",
                    )
                else
                    tr(
                        "Use the Google account you linked. This does not give Alarmoment calendar access.",
                        "Usa la cuenta de Google que vinculaste. Esto no da acceso a tus calendarios.",
                    ),
            )
            SignInWithGoogle(valid) { google = true }
            Text(tr("Or use a password", "O usa una contraseña"), style = type.titleSmall)
        }
        if (!register) GoogleOption()
        OutlinedTextField(
            name,
            { name = it.take(24) },
            Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
            label = { Text(tr("Username", "Usuario")) },
            prefix = { Text("@") },
            isError = name.isNotBlank() && !handle,
            supportingText = {
                Text(
                    if (!handle)
                        tr(
                            "Start with a letter. Use 3–24 letters, numbers or underscores.",
                            "Empieza por una letra. Usa de 3 a 24 letras, números o guiones bajos.",
                        )
                    else
                        tr(
                            "Friends invite you by this name.",
                            "Tus amigos te invitan con este nombre.",
                        ),
                )
            },
        )
        if (register) {
            Hint(
                tr(
                    "Group alarms share labels and times. You and the organizer share time zones and alarm status. Account backups are optional and encrypted.",
                    "El grupo recibe nombres y horarios de alarmas. Tú y quien organiza comparten zona horaria y estado de la alarma. Las copias de la cuenta son opcionales y cifradas.",
                ),
            )
            Row {
                Box(Modifier.weight(1f)) { Privacy(a, terms = true) }
                Box(Modifier.weight(1f)) { Privacy(a) }
            }
            ToggleLine(
                tr("I accept the group terms", "Acepto las condiciones de los grupos"),
                agreed,
            ) {
                agreed = it
            }
        }
        if (register) GoogleOption()
        OutlinedTextField(
            password,
            { password = it.take(128) },
            Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(tr("Password", "Contraseña")) },
            keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            visualTransformation =
                if (show) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton({ show = !show }) {
                    Icon(
                        if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        if (show) tr("Hide password", "Ocultar contraseña")
                        else tr("Show password", "Mostrar contraseña"),
                    )
                }
            },
            supportingText = { Text(tr("12–128 characters", "De 12 a 128 caracteres")) },
        )
        GroupProblem(a, s)
        if (s.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(
            {
                if (register)
                    a.groups().signIn(server, name, password, true) { if (it) password = "" }
                else move = true
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            enabled = valid && handle && password.trim().length >= 12,
        ) {
            Text(
                if (register) tr("Create Alarmoment account", "Crear cuenta de Alarmoment")
                else tr("Sign in to Alarmoment", "Entrar en Alarmoment"),
            )
        }
    }
}

/** Marks an account that has Premium. */
@Composable
internal fun PremiumBadge() {
    Surface(
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        shape = RoundedCornerShape(50),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Outlined.WorkspacePremium, null, Modifier.size(16.dp))
            Text(tr("Premium", "Premium"), style = type.labelLarge)
        }
    }
}

@Composable
internal fun AccountSheet(a: MainActivity, state: GroupState, view: SharedView, close: () -> Unit) {
    var request by remember { mutableStateOf("") }
    val store = remember(a) { AccountProfileStore(a) }
    val revision by store.revision.collectAsStateWithLifecycle()
    val profile = remember(revision, view.uid) { store.readOwn(view.uid) }
    var editing by remember { mutableStateOf(false) }
    if (editing)
        ProfileEditorDialog(
            a,
            tr("Name & picture", "Nombre e imagen"),
            profile,
            view.me,
            store.ownKey(view.uid),
            { store.saveOwn(view.uid, it) },
        ) {
            editing = false
        }
    else if (request.isNotEmpty()) {
        val delete = request == "delete"
        val link = request == "google"
        val invites = request == "invites"
        AlertDialog(
            onDismissRequest = { request = "" },
            title = {
                Text(
                    when {
                        delete -> tr("Delete account?", "¿Eliminar cuenta?")
                        invites ->
                            if (view.muted)
                                tr("Allow new invitations?", "¿Permitir invitaciones nuevas?")
                            else tr("Mute new invitations?", "¿Silenciar invitaciones nuevas?")
                        link -> tr("Connect Google?", "¿Conectar Google?")
                        else -> tr("Sign out?", "¿Cerrar sesión?")
                    },
                )
            },
            text = {
                Text(
                    when {
                        delete ->
                            tr(
                                "Delete @${view.me}, the account backup and your group memberships. Groups you organize will end. Personal alarms stay here. This cannot be undone.",
                                "Se eliminará @${view.me}, su copia y tu participación en los grupos. Se cerrarán los que organizas. Conservas tus alarmas personales. Es irreversible.",
                            )
                        invites ->
                            tr(
                                "This changes whether @${view.me} can receive new group invitations. Current groups and pending invitations stay as they are.",
                                "Cambia si @${view.me} recibe nuevas invitaciones a grupos. Se conservan los grupos e invitaciones pendientes.",
                            )
                        link ->
                            tr(
                                "Link Google to @${view.me} for sign-in. This grants no calendar access.",
                                "Usa Google para entrar como @${view.me}. No da acceso al calendario.",
                            )
                        else ->
                            tr(
                                "Group alarms on this phone will be removed. Your partner’s alarms and your personal alarms stay scheduled.",
                                "Se quitarán las alarmas del grupo de este teléfono. Se conservarán las de tu compañero y tus alarmas personales.",
                            )
                    },
                )
            },
            confirmButton = {
                TextButton({
                    when {
                        link -> a.google(state.server, view.me, true)
                        invites ->
                            a.groups().mutate(groupAction("invitations", "muted" to !view.muted))
                        else -> a.groups().signOut(delete)
                    }
                    close()
                }) {
                    Text(tr("Confirm", "Confirmar"))
                }
            },
            dismissButton = { TextButton({ request = "" }) { Text(tr("Cancel", "Cancelar")) } },
        )
    } else
        AlertDialog(
            onDismissRequest = close,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ProfileAvatar(profile, view.me, 44.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(profile.displayName.ifBlank { "@" + view.me })
                        if (profile.displayName.isNotBlank()) Hint("@" + view.me)
                        if (view.premium) PremiumBadge()
                    }
                }
            },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (view.premium)
                        Hint(
                            tr(
                                "Premium includes the AI alarm assistant, AI phrases, wake-up planning and smart calendar phrases.",
                                "Premium incluye el asistente de IA, las frases de IA, la ayuda para planear cuándo despertar y las frases inteligentes del calendario.",
                            ),
                        )
                    OutlinedButton({ editing = true }) {
                        Icon(Icons.Outlined.Face, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Edit name & picture", "Editar nombre e imagen"))
                    }
                    Hint(
                        tr(
                            "Display names, pictures and private messages stay on this phone and never reach Alarmoment’s server.",
                            "Los nombres, imágenes y mensajes privados se quedan en este teléfono y nunca llegan al servidor de Alarmoment.",
                        ),
                    )
                    if (view.restored)
                        Hint(
                            tr(
                                "Android restored your sign-in. Sign out and sign in again to link Google. To delete your account, verify your identity on the deletion page.",
                                "Android recuperó tu sesión. Para vincular Google, cierra la sesión y vuelve a entrar. Para eliminar tu cuenta, verifica tu identidad en la página de eliminación.",
                            ),
                        )
                    Privacy(a, terms = true)
                    Privacy(a)
                    if (view.linked) Text(tr("Google connected", "Google conectado"))
                    else if (
                        !view.restored && view.google && pinned(state.server) && !state.offline
                    )
                        SignInWithGoogle(!state.saving) { request = "google" }
                    Text(
                        tr(
                            "Signing in on another phone moves this account there. An offline phone can still ring until it checks in.",
                            "Al entrar en otro teléfono se traslada la cuenta. Un teléfono sin conexión podría sonar hasta que sincronice.",
                        ),
                    )
                    if (!view.restricted)
                        OutlinedButton({ request = "invites" }) {
                            Text(
                                if (view.muted)
                                    tr("Allow new invitations", "Permitir nuevas invitaciones")
                                else tr("Mute new invitations", "Silenciar nuevas invitaciones"),
                            )
                        }
                    if (state.leaving > 0)
                        Hint(
                            tr(
                                "Reconnect before signing out or the other phone may still see your group.",
                                "Vuelve a conectarte antes de cerrar la sesión o el otro teléfono podría seguir viendo el grupo.",
                            ),
                        )
                    OutlinedButton({ request = "logout" }) { Text(tr("Sign out", "Cerrar sesión")) }
                    if (view.restored) WebDeletion()
                    else
                        TextButton({ request = "delete" }) {
                            Text(tr("Delete account", "Eliminar cuenta"), color = colors.error)
                        }
                }
            },
            confirmButton = { TextButton(close) { Text(tr("Close", "Cerrar")) } },
        )
}
