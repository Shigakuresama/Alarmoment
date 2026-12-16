package app.bridgealarm

import android.app.Activity
import android.app.KeyguardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** No network or credential manager is used while this screen is visible. */
@Composable
internal fun FamilyMode(a: MainActivity, mode: SharingMode, toAlarms: () -> Unit) {
    val service = a.groups()
    var reviewed by remember(mode) { mutableStateOf(false) }
    var problem by remember(mode) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(mode, reviewed) { scroll.scrollTo(0) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 570.dp)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(scroll)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Heading(tr("Groups", "Grupos"))
            // Keep the age check neutral. GroupPage shows the guide after the person opts in.
            SunriseReveal(Modifier.fillMaxWidth().aspectRatio(3.65f).clip(Shell))
            Panel(Modifier.animateContentSize()) {
                when {
                    mode != SharingMode.ASK -> {
                        Info(
                            Icons.Outlined.Alarm,
                            tr("Personal alarms only", "Solo alarmas personales"),
                            tr(
                                "Groups are off on this phone. You can set alarms, practice and use your calendar without an account.",
                                "Grupos está desactivado en este teléfono. Puedes crear alarmas, practicar y usar tu calendario sin una cuenta.",
                            ),
                        )
                        Action(tr("Go to alarms", "Ver alarmas"), Icons.Outlined.Alarm, toAlarms)
                    }
                    reviewed -> {
                        Info(
                            Icons.Outlined.VerifiedUser,
                            tr("Before you connect", "Antes de conectarte"),
                            tr(
                                "Only share with adults you know in real life. Your schedule can reveal when you’re away.",
                                "Comparte solo con adultos que conozcas en la vida real. Tu horario puede revelar cuándo estás fuera.",
                            ),
                        )
                        Text(
                            tr(
                                "Keep your school, address, passwords and phone number private. Use Report and block if someone makes you uncomfortable.",
                                "Mantén en privado tu escuela, dirección, contraseñas y teléfono. Si alguien te incomoda, usa Denunciar y bloquear.",
                            ),
                        )
                        Hint(
                            tr(
                                "Continuing connects to Alarmoment and checks for a previous sign-in on this phone. Turn off Groups in Settings before giving the phone to a child.",
                                "Al continuar te conectas a Alarmoment y se busca una sesión anterior en este teléfono. Desactiva Grupos en Ajustes antes de prestarle el teléfono a un menor.",
                            ),
                        )
                        Action(tr("Continue to Groups", "Continuar a Grupos")) {
                            if (service.access.choose(true)) service.restoreOnLaunch()
                            else problem = true
                        }
                        TextButton(toAlarms, Modifier.fillMaxWidth()) {
                            Text(tr("Use personal alarms", "Usar alarmas personales"))
                        }
                    }
                    else ->
                        BirthDate(toAlarms) { adult ->
                            if (adult) reviewed = true
                            else if (!service.access.choose(false)) problem = true
                        }
                }
                if (problem)
                    Text(
                        tr("Couldn’t save. Try again.", "No se pudo guardar. Intenta de nuevo."),
                        color = colors.error,
                    )
            }
            Privacy(a)
        }
    }
}

@Composable
internal fun BirthDate(skip: () -> Unit, submit: (Boolean) -> Unit) {
    // Neither saved instance state nor preferences ever receive a date.
    var year by remember { mutableStateOf("") }
    var month by remember { mutableStateOf("") }
    var day by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Info(
        Icons.Outlined.DateRange,
        tr("When were you born?", "¿Cuándo naciste?"),
        tr(
            "Your phone uses the date to show the right options for you. Alarmoment doesn’t save or send it.",
            "Tu teléfono usa la fecha para mostrarte las opciones adecuadas. Alarmoment no la guarda ni la envía.",
        ),
    )
    BoxWithConstraints {
        val stacked = maxWidth < 260.dp || LocalDensity.current.fontScale > 1.3f
        @Composable
        fun dateFields(modifier: Modifier) {
            val monthInput =
                @Composable {
                    DateNumber(tr("Month", "Mes"), month, modifier) {
                        month = it
                        invalid = false
                    }
                }
            if (!BridgeLanguage.spanish) monthInput()
            DateNumber(tr("Day", "Día"), day, modifier) {
                day = it
                invalid = false
            }
            if (BridgeLanguage.spanish) monthInput()
            DateNumber(tr("Year", "Año"), year, modifier, true) {
                year = it
                invalid = false
            }
        }
        if (stacked)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dateFields(Modifier.fillMaxWidth())
            }
        else
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dateFields(Modifier.weight(1f))
            }
    }
    if (invalid)
        Text(
            tr(
                "Enter a valid date with a four-digit year.",
                "Escribe una fecha válida con un año de cuatro cifras.",
            ),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = colors.error,
        )
    Action(tr("Continue", "Continuar")) {
        focus.clearFocus()
        val adult = ageCheck(year, month, day)
        if (adult == null) invalid = true
        else {
            year = ""
            month = ""
            day = ""
            submit(adult)
        }
    }
    OutlinedButton(skip, Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
        Text(tr("Use personal alarms", "Usar alarmas personales"))
    }
}

@Composable
private fun DateNumber(
    label: String,
    value: String,
    modifier: Modifier,
    year: Boolean = false,
    update: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        {
            if (it.length <= (if (year) 4 else 2) && it.all { char -> char in '0'..'9' }) update(it)
        },
        modifier,
        singleLine = true,
        label = { Text(label) },
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = if (year) ImeAction.Done else ImeAction.Next,
            ),
    )
}

/** A device unlock returns to a blank age check. It cannot choose an age. */
@Composable
internal fun FamilySetting(a: MainActivity) {
    val service = a.groups()
    val mode by service.access.mode.collectAsStateWithLifecycle()
    val locked = mode == SharingMode.OFF || mode == SharingMode.PERSONAL
    var confirm by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    val unlock =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == Activity.RESULT_OK && !service.access.resetAfterUnlock())
                problem =
                    tr("Couldn’t reset. Try again.", "No se pudo restablecer. Intenta de nuevo.")
        }
    val label = tr("Family controls", "Controles familiares")
    SettingsLink(
        Icons.Outlined.FamilyRestroom,
        label,
        if (locked) tr("Online tools are off", "Herramientas en línea desactivadas")
        else tr("Turn off sharing and backup", "Desactivar grupos y copias"),
    ) {
        confirm = true
    }
    if (confirm)
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(label) },
            text = {
                Text(
                    when {
                        locked ->
                            tr(
                                "To start the age check again, confirm your phone’s screen lock. Only a parent or device owner should do this.",
                                "Para repetir la comprobación de edad, confirma el bloqueo del teléfono. Solo debe hacerlo un adulto responsable o el dueño del teléfono.",
                            )
                        mode.connected ->
                            tr(
                                "This signs you out, turns off backups and removes upcoming group alarms here. Stop any alarm already ringing before lending the phone. Other phones may still ring. Your account and personal alarms stay. Reopening Groups requires your screen lock and a new age check.",
                                "Se cerrará tu sesión, se bloquearán las copias y se quitarán las próximas alarmas de grupo. Si una ya suena, apágala antes de prestar el teléfono. Otros teléfonos pueden sonar. Conservas tu cuenta y tus alarmas personales. Para volver a Grupos, confirma el bloqueo y repite la comprobación de edad.",
                            )
                        else ->
                            tr(
                                "Keep alarm sharing, friend codes and sign-in off. To start the age check later, you’ll need to confirm your phone’s screen lock.",
                                "Mantén desactivados los grupos, códigos e inicio de sesión. Para comprobar la edad más adelante tendrás que confirmar el bloqueo de tu teléfono.",
                            )
                    },
                )
            },
            confirmButton = {
                TextButton({
                    confirm = false
                    if (locked) {
                        @Suppress("DEPRECATION")
                        val intent =
                            a.getSystemService(KeyguardManager::class.java)
                                .createConfirmDeviceCredentialIntent(label, null)
                        if (intent == null || runCatching { unlock.launch(intent) }.isFailure)
                            problem =
                                tr(
                                    "Set a screen lock in Android settings first.",
                                    "Primero configura un bloqueo de pantalla en Android.",
                                )
                    } else
                        service.turnOff { success ->
                            if (!success)
                                problem =
                                    tr(
                                        "Couldn’t turn off Groups. Try again.",
                                        "No se pudo desactivar Grupos. Intenta de nuevo.",
                                    )
                        }
                }) {
                    Text(
                        if (locked) tr("Verify screen lock", "Verificar bloqueo")
                        else tr("Turn off Groups", "Desactivar Grupos"),
                    )
                }
            },
            dismissButton = { TextButton({ confirm = false }) { Text(tr("Cancel", "Cancelar")) } },
        )
    if (problem.isNotBlank())
        AlertDialog(
            onDismissRequest = { problem = "" },
            title = { Text(label) },
            text = { Text(problem) },
            confirmButton = { TextButton({ problem = "" }) { Text(tr("Close", "Cerrar")) } },
        )
}
