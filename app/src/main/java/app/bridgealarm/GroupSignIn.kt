package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.*
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.launch

internal fun groupError(code: String) =
    when (code) {
        "offline" ->
            tr(
                "Can’t reach the server. Already scheduled alarms stay on this phone. Reconnect and check for updates.",
                "Sin conexión con el servidor. Las alarmas programadas siguen en el teléfono. Conéctate y busca cambios.",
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
                "Google sign-in is off on this server. Use a Bridge username for the local beta.",
                "Google no está configurado en este servidor. Usa un usuario de Bridge para la beta local.",
            )
        "no_google" ->
            tr(
                "Add a Google account on this device or sign in with a Bridge username.",
                "Añade una cuenta de Google en este teléfono o usa tu nombre de usuario de Bridge.",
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
                "Sign out and back in before deleting this account.",
                "Cierra la sesión y vuelve a entrar para eliminar esta cuenta.",
            )
        "duplicate" ->
            tr(
                "Already connected. Check the existing group or calendar.",
                "Ya está conectado. Revisa el grupo o calendario.",
            )
        "self" -> tr("Invite someone with a different username.", "Invita a otra persona.")
        "no_match" ->
            tr(
                "This person can’t be invited. Check that both accounts use the same server.",
                "No es posible invitarle. Comprueba que ambas cuentas usan el mismo servidor.",
            )
        "calendar_limit" ->
            tr(
                "Narrow this calendar rule to 60 upcoming times.",
                "Reduce la regla a 60 horas próximas.",
            )
        "limit" ->
            tr("This group has reached its beta limit.", "El grupo alcanzó el límite de la beta.")
        "server",
        "redirect" ->
            tr(
                "Check the server address. Only a direct, secure connection is accepted.",
                "Revisa la dirección del servidor. Usa una conexión segura directa.",
            )
        else ->
            tr(
                "Couldn’t finish. Refresh the group before trying again.",
                "No se pudo completar. Actualiza el grupo antes de reintentar.",
            )
    }

private fun MainActivity.google(server: String, name: String, linking: Boolean) {
    val service = groups()
    service.googleStart(server) { setup ->
        if (setup != null && !isFinishing && !isDestroyed)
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
fun SignIn(a: MainActivity, s: GroupState) {
    var register by rememberSaveable { mutableStateOf(true) }
    var server by rememberSaveable { mutableStateOf(s.server) }
    var name by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(server.isBlank()) }
    val valid = endpoint(server) != null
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
                        "Signing in here makes this the only phone for this account on $server. A previous phone may still ring until it reconnects. No calendars will be shared.",
                        "Este será el único teléfono de esta cuenta en $server. Un teléfono anterior podría sonar hasta volver a conectarse. No se compartirán calendarios.",
                    ),
                )
            },
            confirmButton = {
                TextButton({
                    if (google) a.google(server, name, false)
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
        Info(
            Icons.Outlined.Groups,
            tr("One alarm, two phones", "Una alarma, dos teléfonos"),
            tr(
                "Invite one person. Once they join, new group alarms ring on both phones. Snooze and stop separately.",
                "Invita a una persona. Al aceptar, las alarmas del grupo sonarán en ambos teléfonos. Cada uno decide cuándo parar o posponer.",
            ),
        )
        Choices(
            listOf(true, false),
            register,
            { if (it) tr("Create account", "Crear cuenta") else tr("Sign in", "Entrar") },
        ) {
            register = it
            a.groups().dismiss()
        }
        OutlinedTextField(
            name,
            { name = it.take(24) },
            Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
            label = { Text(tr("Username", "Usuario")) },
            prefix = { Text("@") },
            supportingText = {
                Text(
                    tr(
                        "Friends invite you by this name.",
                        "Tus amigos te invitan con este nombre.",
                    ),
                )
            },
        )
        OutlinedTextField(
            password,
            { password = it.take(128) },
            Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(tr("Password", "Contraseña")) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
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
        Button(
            {
                if (register)
                    a.groups().signIn(server, name, password, true) { if (it) password = "" }
                else move = true
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            enabled = valid && !s.saving && name.isNotBlank() && password.isNotEmpty(),
        ) {
            Text(
                if (register) tr("Create Bridge account", "Crear cuenta de Bridge")
                else tr("Sign in to Bridge", "Entrar en Bridge"),
            )
        }
        if (server.trim().startsWith("http://")) Hint(groupError("google_off"))
        else {
            OutlinedButton(
                { google = true },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = valid && !s.saving,
            ) {
                Text(tr("Continue with Google", "Continuar con Google"))
            }
            Hint(
                tr(
                    "Google is optional. Personal alarms and calendar access stay separate.",
                    "Google es opcional. Los permisos del calendario y las alarmas personales se gestionan aparte.",
                ),
            )
        }
    }
    Spacer(Modifier.height(14.dp))
    Panel {
        Row(
            Modifier.fillMaxWidth().clickable { advanced = !advanced },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                Info(
                    Icons.Outlined.Dns,
                    if (server == LOCAL_BRIDGE) tr("Local beta", "Beta local")
                    else tr("Server", "Servidor"),
                    server.ifBlank { tr("Choose a server", "Elige un servidor") },
                )
            }
            Icon(Icons.Outlined.ExpandMore, null)
        }
        if (advanced) {
            OutlinedTextField(
                server,
                { server = it.take(240) },
                Modifier.fillMaxWidth(),
                singleLine = true,
                isError = !valid,
                label = { Text(tr("Server address", "Dirección del servidor")) },
                placeholder = { Text("https://…") },
            )
            Hint(
                tr(
                    "Only use a server you trust. Both phones must use the same service.",
                    "Usa solo un servidor de confianza. Ambos teléfonos deben usar el mismo servicio.",
                ),
            )
        }
        if (server == LOCAL_BRIDGE)
            Hint(
                tr(
                    "Keep the local server running and connect both phones by USB. Use a test password.",
                    "Mantén el servidor local en marcha y conecta ambos teléfonos por USB. Usa una contraseña de prueba.",
                ),
            )
    }
}

@Composable
internal fun AccountSheet(a: MainActivity, state: GroupState, view: SharedView, close: () -> Unit) {
    var request by remember { mutableStateOf("") }
    if (request.isNotEmpty()) {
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
                                "Remove @${view.me} and end all shared schedules for you and your partners at the next sync. Personal alarms stay here. This cannot be undone.",
                                "Se eliminará @${view.me} y los horarios compartidos finalizarán para todos al sincronizar. Se conservan tus alarmas personales. Es irreversible.",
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
            title = { Text("@" + view.me) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Hint(state.server)
                    if (view.linked) Text(tr("Google connected", "Google conectado"))
                    else if (view.google && state.server.startsWith("https://"))
                        OutlinedButton({ request = "google" }) {
                            Text(tr("Connect Google", "Conectar Google"))
                        }
                    else
                        Hint(
                            tr(
                                "Google sign-in is off for this server.",
                                "Google está desactivado en este servidor.",
                            ),
                        )
                    Text(
                        tr(
                            "Signing in on another phone moves this account there. An offline phone can still ring until it checks in.",
                            "Al entrar en otro teléfono se traslada la cuenta. Un teléfono sin conexión podría sonar hasta que sincronice.",
                        ),
                    )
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
                    TextButton({ request = "delete" }) {
                        Text(tr("Delete account", "Eliminar cuenta"), color = colors.error)
                    }
                }
            },
            confirmButton = { TextButton(close) { Text(tr("Close", "Cerrar")) } },
        )
}
