package app.bridgealarm

import android.content.ClipboardManager
import android.os.Build
import android.provider.Settings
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

private class Preview(private val context: MainActivity) {
    private val chime = Chime(context)
    val playing = MutableStateFlow<String?>(null)
    val error = MutableStateFlow("")

    fun toggle(sound: Sound) {
        val same = playing.value == sound.id
        stop()
        error.value = ""
        if (SpotifySound.owns(sound.id)) return openSpotify(sound.id)
        if (!same) {
            playing.value = sound.id
            chime.preview(sound) { success ->
                if (!success)
                    error.value =
                        tr(
                            "This sound is unavailable. Alarms will use Sunrise.",
                            "Este sonido no está disponible. Las alarmas usarán Amanecer.",
                        )
                playing.value = null
            }
        }
    }

    /** Only Spotify can play its links, so a try opens it. */
    private fun openSpotify(sound: String) {
        val link = SpotifySound.pick(sound, null) ?: return
        if (runCatching { SpotifySound.launch(context, link) }.isFailure)
            error.value = tr("Spotify did not open.", "Spotify no se abrió.")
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
    if (error.isNotEmpty()) Text(error, style = type.bodyMedium, color = colors.error)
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
    val chosen = sounds.named(id)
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
                    if (playing != null) tr("Stop preview", "Detener prueba")
                    else if (SpotifySound.owns(id)) tr("Open in Spotify", "Abrir en Spotify")
                    else tr("Preview sound", "Probar sonido"),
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
    val chosen = sounds.named(selection.ifBlank { id })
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
            else tr("Sound · ", "Sonido · ")) + chosen.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The choice in the picker while its link can still change. */
private const val SPOTIFY = "spotify:"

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
    var choice by rememberSaveable {
        mutableStateOf(if (SpotifySound.owns(selected)) SPOTIFY else selected)
    }
    var links by rememberSaveable { mutableStateOf(SpotifySound.text(selected)) }
    val spotify = SpotifySound.read(links)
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
                // Spotify, two section labels, import button and optional default row.
                list.animateScrollToItem(index + 4 + if (allowDefault) 1 else 0)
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
                                val defaultSound = sounds.named(defaultId)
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
                        item("spotify") {
                            SpotifyChoice(
                                a,
                                Sound(spotify ?: SPOTIFY, "Spotify", 0),
                                choice == SPOTIFY,
                                links,
                                {
                                    choice = SPOTIFY
                                    player.stop()
                                },
                                { player.toggle(Sound(spotify ?: SPOTIFY, "Spotify", 0)) },
                            ) {
                                links = it
                            }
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
                            pick(
                                when {
                                    choice == SPOTIFY -> spotify.orEmpty()
                                    allowDefault && choice.isEmpty() -> ""
                                    else -> current.id
                                },
                            )
                        },
                        Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        enabled = !importing && (choice != SPOTIFY || spotify != null),
                    ) {
                        Text(tr("Use sound", "Usar sonido"))
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotifyChoice(
    a: MainActivity,
    sound: Sound,
    selected: Boolean,
    links: String,
    choose: () -> Unit,
    play: () -> Unit,
    change: (String) -> Unit,
) {
    val valid = SpotifySound.links(sound.id)
    val backup = remember(a) { a.engine().sounds.backup().name }
    var problem by rememberSaveable { mutableStateOf("") }
    val stopTyping = stopTyping()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SoundRow(sound, selected, false, choose, play, null, playable = valid.isNotEmpty())
        if (!selected) return@Column
        OutlinedTextField(
            links,
            {
                problem = ""
                change(it.take(4096))
            },
            Modifier.fillMaxWidth(),
            label = { Text(tr("Spotify link", "Enlace de Spotify")) },
            maxLines = 5,
            isError = links.isNotBlank() && valid.isEmpty(),
        )
        if (valid.size < SpotifySound.LIMIT)
            SoftButton(
                {
                    stopTyping()
                    val copied = a.copiedText()
                    val pasted = SpotifySound.read(copied)
                    problem = if (pasted != null) "" else SpotifySound.problem(copied)
                    val kept = if (valid.isEmpty()) "" else sound.id
                    if (pasted != null)
                        change(SpotifySound.text(SpotifySound.read("$kept $pasted") ?: pasted))
                },
                Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (valid.isEmpty()) tr("Paste link", "Pegar enlace")
                    else tr("Paste another link", "Pegar otro enlace"),
                )
            }
        val wrong =
            problem.ifEmpty {
                if (links.isBlank() || valid.isNotEmpty()) "" else SpotifySound.problem(links)
            }
        if (wrong.isNotEmpty())
            Text(
                wrong,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = type.bodyMedium,
                color = colors.error,
            )
        Hint(
            when (valid.size) {
                0 ->
                    tr(
                        "In Spotify, tap Share and then Copy link. Paste it here.",
                        "En Spotify, toca Compartir y luego Copiar enlace. Pégalo aquí.",
                    )
                1 ->
                    tr(
                        "Add more links to hear a different one each time.",
                        "Añade más enlaces para oír uno distinto cada vez.",
                    )
                else -> tr("A different one plays each time.", "Cada vez suena uno distinto.")
            },
        )
        Hint(
            tr(
                "Plays at your alarm volume. If Spotify stays silent for about 10 seconds, $backup rings.",
                "Suena con el volumen de alarma. Si Spotify sigue en silencio unos 10 segundos, suena $backup.",
            ),
        )
        // Read again on return from Android's settings or its app store.
        var installed by remember { mutableStateOf(true) }
        var fullScreen by remember { mutableStateOf(true) }
        LifecycleResumeEffect(Unit) {
            installed = SpotifySound.installed(a)
            fullScreen = a.full()
            onPauseOrDispose {}
        }
        val warning =
            when {
                !installed ->
                    tr(
                        "Spotify is not on this phone. Until you install it, $backup rings.",
                        "Spotify no está en este teléfono. Hasta que lo instales, suena $backup.",
                    )
                !fullScreen ->
                    tr(
                        "While your phone is locked, Spotify only plays if alarms can open full screen.",
                        "Con el teléfono bloqueado, Spotify solo suena si las alarmas pueden abrirse a pantalla completa.",
                    )
                a.engine().prefs.contains(SpotifyPlayer.MISSED) ->
                    spotifyMissedMessage(SpotifyPlayer.lastMissReason(a.engine().prefs))
                else -> ""
            }
        if (warning.isNotEmpty()) Text(warning, style = type.bodyMedium, color = colors.error)
        if (installed && !fullScreen && Build.VERSION.SDK_INT >= 34)
            SoftButton(
                { a.settings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT) },
                Modifier.fillMaxWidth(),
            ) {
                Text(tr("Allow full-screen alarms", "Permitir pantalla completa"))
            }
    }
}

internal fun spotifyMissedMessage(reason: SpotifyPlayer.MissReason?): String =
    when (reason) {
        SpotifyPlayer.MissReason.OTHER_OUTPUT ->
            tr(
                "Spotify did not open for your last alarm because media was routed to headphones or Bluetooth. Choose Bluetooth in Sound & snooze if you want it there.",
                "Spotify no se abrió en tu última alarma porque el audio salía por audífonos o Bluetooth. Elige Bluetooth en Sonido y posponer si quieres usarlo ahí.",
            )
        SpotifyPlayer.MissReason.DND ->
            tr(
                "Spotify did not open for your last alarm because Do Not Disturb silenced media.",
                "Spotify no se abrió en tu última alarma porque No molestar silenció el audio multimedia.",
            )
        SpotifyPlayer.MissReason.MUTED_MEDIA ->
            tr(
                "Spotify did not open for your last alarm because Bluetooth media volume was off.",
                "Spotify no se abrió en tu última alarma porque el volumen multimedia de Bluetooth estaba apagado.",
            )
        SpotifyPlayer.MissReason.NO_SCREEN ->
            tr(
                "Spotify could not open for your last alarm because the alarm screen did not open in time. Turn on Open over other apps in Alarm setup if you test while unlocked.",
                "Spotify no pudo abrirse en tu última alarma porque la pantalla de alarma no se abrió a tiempo. Activa Abrir sobre otras apps en Configurar alarmas si pruebas sin bloquear el teléfono.",
            )
        SpotifyPlayer.MissReason.LOCKED_SILENT ->
            tr(
                "Spotify did not start while the phone was locked, so the backup sound rang. Some phones block Spotify behind the lock screen.",
                "Spotify no pudo empezar con el teléfono bloqueado, así que sonó el respaldo. Algunos teléfonos bloquean Spotify detrás de la pantalla de bloqueo.",
            )
        SpotifyPlayer.MissReason.OPEN_FAILED ->
            tr(
                "Android could not open Spotify for your last alarm, so the backup sound rang.",
                "Android no pudo abrir Spotify en tu última alarma, así que sonó el respaldo.",
            )
        SpotifyPlayer.MissReason.DIRECT_BOOT ->
            tr(
                "Your phone had just restarted, so the backup sound rang.",
                "Tu teléfono se reinició hace poco, así que sonó el respaldo.",
            )
        SpotifyPlayer.MissReason.IN_CALL ->
            tr(
                "You were on a call during your last alarm, so the backup sound rang.",
                "Estabas en una llamada durante tu última alarma, así que sonó el respaldo.",
            )
        else ->
            tr(
                "Spotify did not play for your last alarm, so the backup sound rang.",
                "Spotify no sonó en tu última alarma, así que sonó el sonido de respaldo.",
            )
    }

private fun MainActivity.copiedText(): String =
    getSystemService(ClipboardManager::class.java)
        ?.primaryClip
        ?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)
        ?.coerceToText(this)
        ?.toString()
        .orEmpty()

@Composable
private fun SoundRow(
    sound: Sound,
    selected: Boolean,
    playing: Boolean,
    choose: () -> Unit,
    play: () -> Unit,
    remove: (() -> Unit)?,
    playable: Boolean = true,
) {
    Surface(
        color = if (selected) colors.secondaryContainer else colors.surface,
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(play, Modifier.size(48.dp), enabled = playable) {
                Icon(
                    if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                    if (SpotifySound.owns(sound.id)) tr("Open in Spotify", "Abrir en Spotify")
                    else
                        (if (playing) tr("Stop preview", "Detener prueba")
                        else tr("Preview", "Probar")) + " · " + sound.name,
                    tint = if (playable) colors.primary else colors.onSurfaceVariant,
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
