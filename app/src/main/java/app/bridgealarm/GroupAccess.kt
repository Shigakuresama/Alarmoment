package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
internal fun sharingConnection(service: GroupService, server: String): ServiceHealth? {
    var attempt by remember { mutableIntStateOf(0) }
    var checking by remember(server) { mutableStateOf(pinned(server)) }
    var result by remember(server) { mutableStateOf<ServiceHealth?>(null) }
    var issue by remember(server) { mutableStateOf("") }
    var instructions by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(server, attempt) {
        if (!pinned(server)) return@LaunchedEffect
        checking = true
        issue = ""
        try {
            result = withContext(Dispatchers.IO) { service.checkConnection(server) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            issue = (error as? RemoteError)?.kind ?: "offline"
        } finally {
            checking = false
        }
    }
    Panel(Modifier.animateContentSize()) {
        Info(
            Icons.Outlined.Groups,
            tr("One alarm, two phones", "Una alarma, dos teléfonos"),
            tr(
                "Use a separate account on each phone. Invite a friend by username. You each decide when to snooze or stop.",
                "Usen cuentas distintas en cada teléfono. Invita por nombre de usuario. Cada persona decide cuándo posponer o parar.",
            ),
        )
        when {
            !pinned(server) ->
                Hint(
                    tr(
                        "Online sharing isn’t enabled in this build. Personal alarms and calendars still work.",
                        "Esta versión no tiene activado el servicio en línea. Las alarmas personales y los calendarios siguen funcionando.",
                    ),
                )
            checking -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Hint(tr("Checking the sharing service…", "Comprobando el servicio…"))
            }
            result != null ->
                CheckLine(tr("Connected to Alarmoment", "Conectado a Alarmoment"), true)
            else -> {
                Hint(groupError(issue))
                OutlinedButton({ attempt++ }, Modifier.fillMaxWidth()) {
                    Text(tr("Check connection", "Comprobar conexión"))
                }
            }
        }
        TextButton({ instructions = !instructions }) {
            Icon(Icons.AutoMirrored.Outlined.HelpOutline, null)
            Spacer(Modifier.width(8.dp))
            Text(tr("How to connect", "Cómo conectarse"))
        }
        AnimatedVisibility(instructions) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint(
                    tr(
                        "1. Install a version with online sharing on both phones and connect to the internet.",
                        "1. Instalen una versión con el servicio en línea en ambos teléfonos y conéctense a internet.",
                    ),
                )
                Hint(
                    tr(
                        "2. Create a group and accept the invitation on the other phone. Wait for “Scheduled on both”.",
                        "2. Crea un grupo y acepta la invitación en el otro teléfono. Espera a ver «Programada en ambos».",
                    ),
                )
                Hint(
                    tr(
                        "3. For a friend check-in, the helper accepts first. At alarm time they can send a six-digit code. Open Groups on both phones to sync.",
                        "3. Para un reto con amigo, tu contacto debe aceptar. Al sonar la alarma puede enviar un código de seis dígitos. Abran Grupos en ambos teléfonos para sincronizar.",
                    ),
                )
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    return result
}

@Composable
internal fun PreviousService(a: MainActivity) {
    var confirm by remember { mutableStateOf(false) }
    Panel {
        Info(
            Icons.Outlined.CloudOff,
            tr("Previous sharing account", "Cuenta compartida anterior"),
            tr(
                "This device still has alarms from an earlier service. Nothing was sent to a new server. Sign out to remove the old group alarms from this phone.",
                "Hay alarmas de un servicio anterior. No se ha enviado nada a otro servidor. Cierra la sesión para quitar las alarmas de esos grupos del teléfono.",
            ),
        )
        OutlinedButton({ confirm = true }) {
            Text(tr("Sign out on this phone", "Cerrar sesión en este teléfono"))
        }
    }
    if (confirm)
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = {
                Text(tr("Remove old group alarms?", "¿Quitar las alarmas de grupos anteriores?"))
            },
            text = {
                Text(
                    tr(
                        "Personal alarms, the old service and your partner’s phone stay unchanged.",
                        "Las alarmas personales, el servicio anterior y el teléfono de tu compañero no cambian.",
                    ),
                )
            },
            confirmButton = {
                TextButton({
                    confirm = false
                    a.groups().signOut()
                }) {
                    Text(tr("Sign out", "Cerrar sesión"))
                }
            },
            dismissButton = { TextButton({ confirm = false }) { Text(tr("Cancel", "Cancelar")) } },
        )
}

// Official, unmodified gradient G. No credential or brand button appears before a compatible check.
@Composable
internal fun SignInWithGoogle(enabled: Boolean, onClick: () -> Unit) {
    val ink = Color(0xFF1F1F1F)
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        border = BorderStroke(1.dp, Color(0xFF747775)),
        colors =
            ButtonDefaults.outlinedButtonColors(
                containerColor = Color.White,
                contentColor = ink,
                disabledContainerColor = Color.White,
                disabledContentColor = ink.copy(alpha = .5f),
            ),
        enabled = enabled,
        contentPadding = PaddingValues(12.dp, 8.dp),
    ) {
        Image(painterResource(R.drawable.google_g), null, Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            tr("Continue with Google", "Continuar con Google"),
            fontFamily = FontFamily(Font(R.font.google_sans, FontWeight.Medium)),
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
        )
    }
}

@Composable
internal fun RestrictedAccount(open: () -> Unit) {
    Panel {
        Info(
            Icons.Outlined.Info,
            tr("Sharing restricted", "Grupos restringidos"),
            tr(
                "Sharing was restricted after a review. Your groups ended. Your personal alarms still work. Open your account to read the policy, sign out or delete the account.",
                "Tras una revisión se restringió el acceso y se cerraron tus grupos. Tus alarmas personales siguen funcionando. Abre tu cuenta para ver la política, cerrar sesión o eliminar la cuenta.",
            ),
        )
        if (BuildConfig.SUPPORT_EMAIL.isNotBlank()) {
            Text(
                tr("Request a review at ", "Solicita una revisión en ") + BuildConfig.SUPPORT_EMAIL,
            )
        }
        Action(tr("Manage account", "Gestionar cuenta"), Icons.Outlined.PersonOutline, open)
    }
}

@Composable
internal fun WebDeletion(origin: String = BuildConfig.SHARING_ORIGIN) {
    if (endpoint(origin) != origin) return
    val url = origin + tr("/delete-account", "/es/delete-account")
    val handler = androidx.compose.ui.platform.LocalUriHandler.current
    var showAddress by remember(url) { mutableStateOf(false) }
    TextButton(
        {
            showAddress = runCatching { handler.openUri(url) }.isFailure
        },
        Modifier.fillMaxWidth(),
    ) {
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(tr("Delete account online", "Eliminar cuenta en la web"), color = colors.error)
    }
    if (showAddress) androidx.compose.foundation.text.selection.SelectionContainer { Text(url) }
}
