package app.bridgealarm

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.*
import kotlinx.coroutines.flow.MutableStateFlow

private class Preview(context: MainActivity) {
    private val chime = Chime(context)
    val playing = MutableStateFlow<String?>(null)
    val error = MutableStateFlow(false)

    fun toggle(sound: Sound) {
        val same = playing.value == sound.id
        stop()
        error.value = false
        if (!same) {
            playing.value = sound.id
            chime.preview(sound) { success ->
                error.value = !success
                playing.value = null
            }
        }
    }

    fun stop() {
        chime.stop()
        playing.value = null
    }
}

@Composable
private fun preview(a: MainActivity): Preview {
    val player = remember(a) { Preview(a) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(player, owner) {
        val events = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) player.stop()
        }
        owner.lifecycle.addObserver(events)
        onDispose {
            player.stop()
            owner.lifecycle.removeObserver(events)
        }
    }
    return player
}

@Composable
private fun SoundError(player: Preview) {
    val error by player.error.collectAsStateWithLifecycle()
    if (error)
        Text(
            tr(
                "This sound is unavailable. Alarms will use Sunrise.",
                "Este sonido no está disponible. Las alarmas usarán Amanecer.",
            ),
            style = type.bodyMedium,
            color = colors.error,
        )
}

@Composable
private fun soundSnapshot(a: MainActivity): Pair<String, List<Sound>> {
    val library = a.engine().sounds
    val rev by library.revision.collectAsStateWithLifecycle()
    return remember(a, rev) { library.defaultId to library.available() }
}

@Composable
fun SoundPanel(a: MainActivity) {
    val player = preview(a)
    val playing by player.playing.collectAsStateWithLifecycle()
    val (id, sounds) = soundSnapshot(a)
    val chosen = sounds.find { it.id == id } ?: sounds.first()
    var open by rememberSaveable { mutableStateOf(false) }
    if (open)
        SoundPicker(a, chosen.id, false, { open = false }) {
            a.engine().sounds.defaultId = it
            open = false
        }
    Panel {
        Info(
            Artwork.NOTES,
            tr("Alarm sound", "Sonido de alarma"),
            chosen.name + "  ·  " + chosen.length,
            true,
        ) {
            FilledTonalIconButton({ player.toggle(chosen) }, Modifier.size(48.dp)) {
                Icon(
                    if (playing == null) Icons.Outlined.PlayArrow else Icons.Outlined.Stop,
                    if (playing == null) tr("Preview sound", "Probar sonido")
                    else tr("Stop preview", "Detener prueba"),
                )
            }
        }
        SoundError(player)
        SoftButton(
            {
                player.stop()
                open = true
            },
            Modifier.fillMaxWidth(),
        ) {
            Text(tr("Choose or add a sound", "Elegir o añadir un sonido"))
        }
    }
}

@Composable
fun SoundChoice(a: MainActivity, selection: String, onSelect: (String) -> Unit) {
    val (id, sounds) = soundSnapshot(a)
    val chosen = sounds.find { it.id == selection.ifBlank { id } } ?: sounds.first()
    var open by rememberSaveable { mutableStateOf(false) }
    if (open)
        SoundPicker(a, selection, true, { open = false }) {
            onSelect(it)
            open = false
        }
    val stopTyping = stopTyping()
    val show = {
        stopTyping()
        open = true
    }
    SoftButton(show, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Illustration(Artwork.NOTES, Modifier.size(26.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            (if (selection.isBlank()) tr("Default · ", "Por defecto · ")
            else tr("Sound · ", "Sonido · ")) + chosen.name,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SoundPicker(
    a: MainActivity,
    selected: String,
    allowDefault: Boolean,
    close: () -> Unit,
    pick: (String) -> Unit,
) {
    val e = a.engine()
    val (defaultId, sounds) = soundSnapshot(a)
    var choice by rememberSaveable { mutableStateOf(selected) }
    var remove by remember { mutableStateOf<Sound?>(null) }
    val current = sounds.find { it.id == choice } ?: sounds.first()
    val player = preview(a)
    val playing by player.playing.collectAsStateWithLifecycle()
    val importing by e.importing.collectAsStateWithLifecycle()
    val imported by e.imported.collectAsStateWithLifecycle()
    var status by rememberSaveable { mutableStateOf("") }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            if (it != null) e.importSound(it)
        }
    val list = rememberLazyListState()
    LaunchedEffect(imported, sounds) {
        val result = imported ?: return@LaunchedEffect
        when (result) {
            is ImportResult.Failed -> status = result.reason
            is ImportResult.Added -> {
                choice = result.sound.id
                status =
                    tr(
                        "Saved on this phone. Tap Use sound to select it.",
                        "Guardado en el teléfono. Toca Usar sonido para elegirlo.",
                    )
                val index = sounds.indexOfFirst { it.id == choice }
                if (index < 0) return@LaunchedEffect
                // Two section labels, import button and optional default row.
                list.animateScrollToItem(index + 3 + if (allowDefault) 1 else 0)
            }
        }
        e.imported.compareAndSet(result, null)
    }

    remove?.let { target ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text(tr("Remove this sound?", "¿Eliminar sonido?")) },
            text = {
                val view by e.data.collectAsStateWithLifecycle()
                val alarms = view.alarms.count { it.sound == target.id }
                val calendars = view.sources.count { it.sound == target.id }
                val uses = buildList {
                    if (defaultId == target.id)
                        add(tr("Default alarm sound", "Sonido de alarma predeterminado"))
                    if (alarms > 0) add(tr("Alarms: $alarms", "Alarmas: $alarms"))
                    if (calendars > 0) add(tr("Calendars: $calendars", "Calendarios: $calendars"))
                }
                Text(
                    buildString {
                        if (uses.isNotEmpty())
                            append(
                                uses.joinToString(" · ") +
                                    tr(
                                        "\nThese will switch to Sunrise. ",
                                        "\nCambiarán a Amanecer. ",
                                    ),
                            )
                        append(
                            tr(
                                "Your original file will stay where it is.",
                                "Se conserva el archivo original.",
                            ),
                        )
                    },
                )
            },
            confirmButton = {
                PlainButton({
                    player.stop()
                    if (choice == target.id) choice = DEFAULT_SOUND
                    e.forgetSound(target.id)
                    remove = null
                }) {
                    Text(tr("Remove", "Eliminar"))
                }
            },
            dismissButton = { PlainButton({ remove = null }) { Text(tr("Cancel", "Cancelar")) } },
        )
    }
    Dialog(
        onDismissRequest = close,
        properties =
            DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            Modifier.fillMaxSize().safeDrawingPadding().padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                Modifier.widthIn(max = 550.dp).fillMaxWidth().heightIn(max = 790.dp),
                shape = Shell,
                color = colors.background,
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tr("Sounds", "Sonidos"),
                            Modifier.weight(1f),
                            style = type.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        IconButton(close) { Icon(Icons.Outlined.Close, tr("Close", "Cerrar")) }
                    }
                    LazyColumn(
                        Modifier.weight(1f, fill = false),
                        state = list,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (allowDefault)
                            item("default") {
                                val defaultSound =
                                    sounds.find { it.id == defaultId } ?: sounds.first()
                                SoundRow(
                                    defaultSound.copy(
                                        name =
                                            tr("Default · ", "Por defecto · ") + defaultSound.name,
                                    ),
                                    choice == "",
                                    playing == defaultSound.id,
                                    {
                                        choice = ""
                                        player.stop()
                                    },
                                    { player.toggle(defaultSound) },
                                    null,
                                )
                            }
                        item("builtlabel") { Text("Alarmoment", style = type.titleMedium) }
                        items(sounds.filterNot { it.imported }, key = { it.id }) { sound ->
                            SoundRow(
                                sound,
                                choice == sound.id,
                                playing == sound.id,
                                {
                                    choice = sound.id
                                    player.stop()
                                },
                                { player.toggle(sound) },
                                null,
                            )
                        }
                        val own = sounds.filter { it.imported }
                        item("mylabel") {
                            Text(tr("My sounds", "Mis sonidos"), style = type.titleMedium)
                        }
                        item("import") {
                            SoftButton(
                                {
                                    player.stop()
                                    status = ""
                                    runCatching { launcher.launch(arrayOf("audio/*")) }
                                        .onFailure {
                                            status =
                                                tr(
                                                    "Could not open the file picker.",
                                                    "No se pudo abrir el selector.",
                                                )
                                        }
                                },
                                Modifier.fillMaxWidth(),
                                enabled = !importing,
                            ) {
                                Icon(Icons.Outlined.Add, null)
                                Text(
                                    if (importing) tr("Checking audio…", "Comprobando audio…")
                                    else tr("Add my own sound", "Añadir mi sonido"),
                                )
                            }
                            if (status.isNotBlank())
                                Text(
                                    status,
                                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    style = type.bodyMedium,
                                    color = colors.primary,
                                )
                            else
                                Hint(
                                    tr(
                                        "Private copy · Up to 25 MB and 15 min. Preview plays at alarm volume.",
                                        "Copia privada · Hasta 25 MB y 15 min. La prueba usa el volumen de alarma.",
                                    ),
                                )
                        }
                        items(own, key = { it.id }) { sound ->
                            SoundRow(
                                sound,
                                choice == sound.id,
                                playing == sound.id,
                                {
                                    choice = sound.id
                                    player.stop()
                                },
                                { player.toggle(sound) },
                                {
                                    player.stop()
                                    remove = sound
                                },
                            )
                        }
                    }
                    SoundError(player)
                    MainButton(
                        {
                            player.stop()
                            pick(if (allowDefault && choice.isEmpty()) "" else current.id)
                        },
                        Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        enabled = !importing,
                    ) {
                        Text(tr("Use sound", "Usar sonido"))
                    }
                }
            }
        }
    }
}

@Composable
private fun SoundRow(
    sound: Sound,
    selected: Boolean,
    playing: Boolean,
    choose: () -> Unit,
    play: () -> Unit,
    remove: (() -> Unit)?,
) {
    Surface(
        color = if (selected) colors.secondaryContainer else colors.surface,
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(play, Modifier.size(48.dp)) {
                Icon(
                    if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                    (if (playing) tr("Stop preview", "Detener prueba")
                    else tr("Preview", "Probar")) + " · " + sound.name,
                    tint = colors.primary,
                )
            }
            Row(
                Modifier.weight(1f)
                    .selectable(selected, onClick = choose, role = Role.RadioButton)
                    .heightIn(min = 54.dp)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        sound.name,
                        style = type.titleSmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(sound.length, style = type.bodySmall, color = colors.onSurfaceVariant)
                }
                RadioButton(selected, null, Modifier.padding(6.dp))
            }
            if (remove != null)
                IconButton(remove) {
                    val label = tr("Remove", "Eliminar") + " · " + sound.name
                    Illustration(
                        Artwork.TRASH,
                        Modifier.size(26.dp).semantics { contentDescription = label },
                    )
                }
        }
    }
}
