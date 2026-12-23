package app.bridgealarm

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class AfterDestination(val picture: Artwork) {
    NONE(Artwork.DONE),
    MUSIC(Artwork.HEADPHONES),
    APP(Artwork.APP),
    WEB(Artwork.GLOBE);

    fun label() =
        when (this) {
            NONE -> tr("Nothing", "Nada")
            MUSIC -> tr("Spotify", "Spotify")
            APP -> tr("An app", "Una app")
            WEB -> tr("A website", "Una web")
        }
}

private fun AfterActions.summary() = buildList {
    if (links.isNotEmpty()) add(tr("Opens Spotify", "Abre Spotify"))
    if (app.isNotEmpty()) add(tr("Opens an app", "Abre una app"))
    if (site.isNotEmpty()) add(tr("Opens a website", "Abre una web"))
    if (speak) add(tr("Says the time", "Dice la hora"))
    if (flash) add(tr("Flashlight", "Linterna"))
    if (volume >= 0) add(tr("Media volume", "Volumen multimedia"))
    if (routine.isNotEmpty()) add(tr("Routine", "Rutina"))
}
    .joinToString(" · ")
    .ifEmpty { AfterDestination.NONE.label() }

@Composable
internal fun AfterRow(a: MainActivity, raw: String, title: String, change: (String) -> Unit) {
    val heading = tr("After the alarm", "Después de la alarma")
    val saved = remember(raw) { AfterActions.read(raw) }
    var open by rememberSaveable { mutableStateOf(false) }
    val stopTyping = stopTyping()
    Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button) {
                    stopTyping()
                    open = true
                }
                .heightIn(min = 56.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Illustration(Artwork.ROUTINE, Modifier.size(40.dp))
            Column(Modifier.weight(1f)) {
                Text(heading, style = type.titleMedium)
                Text(
                    saved.summary(),
                    color = colors.onSurfaceVariant,
                    style = type.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = colors.onSurfaceVariant)
        }
    }
    if (!open) return
    var target by rememberSaveable {
        mutableStateOf(
            when {
                saved.links.isNotEmpty() -> AfterDestination.MUSIC
                saved.app.isNotEmpty() -> AfterDestination.APP
                saved.site.isNotEmpty() -> AfterDestination.WEB
                else -> AfterDestination.NONE
            },
        )
    }
    var music by rememberSaveable { mutableStateOf(saved.links.joinToString("\n")) }
    var random by rememberSaveable { mutableStateOf(saved.random) }
    var app by rememberSaveable { mutableStateOf(saved.app) }
    var site by rememberSaveable { mutableStateOf(saved.site) }
    var speak by rememberSaveable { mutableStateOf(saved.speak) }
    var flash by rememberSaveable { mutableStateOf(saved.flash) }
    var volume by rememberSaveable { mutableIntStateOf(saved.volume) }
    var routine by rememberSaveable { mutableStateOf(saved.routine) }
    var notify by rememberSaveable { mutableStateOf(saved.routine.isNotEmpty()) }
    val camera =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            flash = it
        }
    val items = music.split(Regex("\\s+")).filter { it.isNotEmpty() }
    val links = items.mapNotNull(::spotifyLink).distinct()
    val musicOk = links.size in 1..20 && links.size == items.size
    val draft =
        AfterActions(
            links = if (target == AfterDestination.MUSIC) links else emptyList(),
            random = target == AfterDestination.MUSIC && random && links.size > 1,
            site = if (target == AfterDestination.WEB) site.trim() else "",
            app = if (target == AfterDestination.APP) app else "",
            speak = speak,
            flash = flash,
            volume = volume,
            routine = if (notify) routine.trim() else "",
        )
    val encoded = draft.encode()
    val valid =
        (draft == AfterActions() || encoded.isNotEmpty()) &&
            (!notify || routine.isNotBlank()) &&
            when (target) {
                AfterDestination.NONE -> true
                AfterDestination.APP -> app.isNotBlank()
                AfterDestination.MUSIC -> musicOk
                AfterDestination.WEB -> validSite(site.trim())
            }
    FormSheet(
        heading,
        tr("Done", "Listo"),
        valid,
        { open = false },
        {
            change(encoded)
            open = false
        },
    ) {
        Hint(
            tr(
                "Your alarm rings as usual. These actions start when you stop it.",
                "Tu alarma suena como siempre. Estas acciones empiezan cuando la detienes.",
            ),
        )
        Text(tr("Open", "Abrir"), style = type.titleMedium)
        Choices(
            AfterDestination.entries,
            target,
            AfterDestination::label,
            art = AfterDestination::picture,
        ) {
            target = it
        }
        when (target) {
            AfterDestination.MUSIC -> {
                OutlinedTextField(
                    music,
                    { music = it.take(8192) },
                    Modifier.fillMaxWidth(),
                    label = { Text(tr("Spotify links", "Enlaces de Spotify")) },
                    maxLines = 6,
                    isError = music.isNotBlank() && !musicOk,
                )
                Hint(
                    tr(
                        "Paste up to 20 different Spotify links, one per line. Spotify may ask you to tap Play.",
                        "Pega hasta 20 enlaces distintos de Spotify, uno por línea. Quizá tengas que tocar Reproducir.",
                    ),
                )
                if (links.size > 1) {
                    SwitchCell(
                        tr("Play a different one each time", "Reproducir uno distinto cada vez"),
                        random,
                        Artwork.DICE,
                    ) {
                        random = it
                    }
                    if (!random) Hint(tr("Opens the first link.", "Se abre el primer enlace."))
                }
                Hint(
                    tr(
                        "Spotify keeps shuffle as you left it.",
                        "Spotify mantiene la reproducción aleatoria como la dejaste.",
                    ),
                )
            }
            AfterDestination.APP -> AfterAppPicker(a, app) { app = it }
            AfterDestination.WEB ->
                OutlinedTextField(
                    site,
                    { site = it.take(2049) },
                    Modifier.fillMaxWidth(),
                    label = { Text(tr("Website (https://)", "Web (https://)")) },
                    singleLine = true,
                    isError = site.isNotBlank() && !validSite(site.trim()),
                )
            AfterDestination.NONE -> Unit
        }
        HorizontalDivider()
        SwitchCell(
            tr("Say the time and alarm title", "Decir la hora y el título de la alarma"),
            speak,
            Artwork.MEGAPHONE,
        ) {
            speak = it
        }
        if (a.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH) || flash)
            SwitchCell(
                tr("Flashlight for one minute", "Linterna por un minuto"),
                flash,
                Artwork.FLASHLIGHT,
            ) {
                if (
                    it &&
                        a.checkSelfPermission(Manifest.permission.CAMERA) !=
                            PackageManager.PERMISSION_GRANTED
                )
                    camera.launch(Manifest.permission.CAMERA)
                else flash = it
            }
        if (flash && !a.exact())
            Hint(
                tr(
                    "Allow exact alarms to use the flashlight.",
                    "Permite las alarmas exactas para usar la linterna.",
                ),
            )
        SwitchCell(
            tr("Set media volume", "Ajustar el volumen multimedia"),
            volume >= 0,
            Artwork.SPEAKER,
        ) {
            volume = if (it) 50 else -1
        }
        if (volume >= 0) {
            Text(tr("$volume% · Stays at this level", "$volume% · Se mantiene en este nivel"))
            Slider(volume.toFloat(), { volume = it.roundToInt() }, valueRange = 0f..100f)
        }
        SwitchCell(
            tr("Start a phone routine", "Iniciar una rutina del teléfono"),
            notify,
            Artwork.ROUTINE,
        ) {
            notify = it
        }
        if (notify) {
            OutlinedTextField(
                routine,
                { routine = it.take(60) },
                Modifier.fillMaxWidth(),
                label = { Text(tr("Routine name", "Nombre de la rutina")) },
                singleLine = true,
            )
            Hint(
                tr(
                    "1. Allow Alarmoment notifications.\n2. In Modes and Routines, Tasker or MacroDroid, choose a notification from Alarmoment containing this name.\n3. Choose what to do. Try it now sends a silent notification.",
                    "1. Permite las notificaciones de Alarmoment.\n2. En Modos y Rutinas, Tasker o MacroDroid, elige una notificación de Alarmoment con este nombre.\n3. Elige la acción. Al probar, se envía una notificación silenciosa.",
                ),
            )
        }
        SoftButton(
            { startAfter(a, draft, title) },
            Modifier.fillMaxWidth(),
            enabled = valid && encoded.isNotEmpty(),
        ) {
            Text(tr("Try it now", "Probar ahora"))
        }
    }
}

private data class LauncherApp(val id: String, val name: String, val icon: ImageBitmap)

internal fun launcherQuery() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

@Composable
private fun AfterAppPicker(a: MainActivity, selected: String, choose: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf(selected.isEmpty()) }
    val apps by
        produceState<List<LauncherApp>?>(null, a) {
            value =
                withContext(Dispatchers.IO) {
                    val pm = a.packageManager
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(launcherQuery(), 0)
                        .filter {
                            it.activityInfo.exported && it.activityInfo.packageName != a.packageName
                        }
                        .distinctBy { it.activityInfo.packageName }
                        .mapNotNull { info ->
                            runCatching {
                                LauncherApp(
                                    info.activityInfo.packageName,
                                    info.loadLabel(pm).toString(),
                                    info.loadIcon(pm).toBitmap(96, 96).asImageBitmap(),
                                )
                            }
                                .getOrNull()
                        }
                        .sortedBy { it.name.lowercase() }
                }
        }
    if (apps == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    if (expanded)
        OutlinedTextField(
            query,
            { query = it },
            Modifier.fillMaxWidth(),
            label = { Text(tr("Search apps", "Buscar apps")) },
            singleLine = true,
        )
    val shown =
        remember(apps, expanded, query, selected) {
            apps
                .orEmpty()
                .filter { if (expanded) it.name.contains(query, true) else it.id == selected }
                .sortedByDescending { it.id == selected }
        }
    if (shown.isEmpty()) Hint(tr("App not found", "No se encontró la app"))
    else
        key(query, expanded) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).selectableGroup()) {
                items(shown, key = { it.id }) { item ->
                    val checked = item.id == selected
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(checked, role = Role.RadioButton) {
                                choose(item.id)
                                expanded = false
                            }
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Image(item.icon, null, Modifier.size(40.dp))
                        Text(item.name, Modifier.weight(1f))
                        RadioButton(checked, onClick = null)
                    }
                }
            }
        }
    if (!expanded)
        PlainButton({
            expanded = true
            query = ""
        }) {
            Text(tr("Change app", "Cambiar app"))
        }
}
