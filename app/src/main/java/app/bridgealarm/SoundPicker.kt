package app.bridgealarm

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.*
import java.net.URI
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
        openLink(link)
    }

    fun openLink(link: String) {
        stop()
        error.value = ""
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
    var savedSpotify by rememberSaveable {
        mutableStateOf(SpotifySound.links(selected).distinct().joinToString(" "))
    }
    val validSpotify = SpotifySound.links(savedSpotify).distinct()
    val spotify = validSpotify.takeIf { it.isNotEmpty() }?.joinToString(" ")
    var draft by rememberSaveable { mutableStateOf("") }
    var showInput by rememberSaveable { mutableStateOf(validSpotify.isEmpty()) }
    var spotifyProblem by rememberSaveable { mutableStateOf("") }
    fun addSpotifyLinks(raw: String) {
        val pasted = SpotifySound.read(raw)
        if (pasted == null) {
            spotifyProblem = SpotifySound.problem(raw)
            return
        }
        val merged =
            SpotifySound.read(
                if (validSpotify.isEmpty()) pasted
                else "${validSpotify.joinToString(" ")} $pasted",
            )
        if (merged == null) {
            spotifyProblem =
                tr("Use up to ${SpotifySound.LIMIT} links.", "Usa hasta ${SpotifySound.LIMIT} enlaces.")
            return
        }
        savedSpotify = merged
        draft = ""
        spotifyProblem = ""
        showInput = false
    }
    fun removeSpotifyLink(link: String) {
        val remaining = validSpotify.filterNot { it == link }
        savedSpotify = remaining.joinToString(" ")
        spotifyProblem = ""
        if (remaining.isEmpty()) showInput = true
    }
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
                            SoundRow(
                                Sound(spotify ?: SPOTIFY, "Spotify", 0),
                                choice == SPOTIFY,
                                false,
                                {
                                    choice = SPOTIFY
                                    player.stop()
                                },
                                { player.toggle(Sound(spotify ?: SPOTIFY, "Spotify", 0)) },
                                null,
                                playable = validSpotify.isNotEmpty(),
                            )
                        }
                        if (choice == SPOTIFY) {
                            items(validSpotify, key = { "spotify-embed:$it" }) { link ->
                                SpotifyEmbedCard(
                                    a = a,
                                    link = link,
                                    pausePreview = playing != null,
                                    open = { player.openLink(link) },
                                    remove = { removeSpotifyLink(link) },
                                )
                            }
                            item("spotify-controls") {
                                SpotifyControls(
                                    a = a,
                                    valid = validSpotify,
                                    draft = draft,
                                    showInput = validSpotify.isEmpty() || showInput,
                                    problem = spotifyProblem,
                                    onDraft = { next ->
                                        spotifyProblem = ""
                                        val trimmed = next.take(4096)
                                        if (SpotifySound.read(trimmed) != null)
                                            addSpotifyLinks(trimmed)
                                        else draft = trimmed
                                    },
                                    onPaste = { addSpotifyLinks(a.copiedText()) },
                                    onShowInput = {
                                        spotifyProblem = ""
                                        showInput = true
                                    },
                                )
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

private enum class EmbedState { LOADING, READY, OFFLINE }

private fun Context.hasInternet(): Boolean {
    val connectivity = getSystemService(ConnectivityManager::class.java) ?: return false
    val network = connectivity.activeNetwork ?: return false
    val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

@SuppressLint("SetJavaScriptEnabled")
private fun configureSpotifyWebView(
    webView: WebView,
    url: String,
    open: () -> Unit,
    onReady: () -> Unit,
    onFailed: () -> Unit,
) {
    webView.layoutParams =
        ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
    webView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    webView.isVerticalScrollBarEnabled = false
    webView.isHorizontalScrollBarEnabled = false
    webView.overScrollMode = WebView.OVER_SCROLL_NEVER
    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        mediaPlaybackRequiresUserGesture = true
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        setSupportMultipleWindows(false)
    }
    var failed = false
    webView.webViewClient =
        object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                val target = request.url.toString()
                if (request.isForMainFrame && SpotifySound.isAllowedEmbedUrl(target)) return false
                val uri = runCatching { URI(target) }.getOrNull()
                if (
                    target.startsWith("spotify:") ||
                        (uri?.scheme == "https" && uri.rawAuthority == "open.spotify.com")
                )
                    open()
                return true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (!failed) onReady()
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (request.isForMainFrame) {
                    failed = true
                    onFailed()
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse,
            ) {
                if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                    failed = true
                    onFailed()
                }
            }
        }
    webView.loadUrl(url)
}

@Composable
private fun SpotifyEmbedCard(
    a: MainActivity,
    link: String,
    pausePreview: Boolean,
    open: () -> Unit,
    remove: () -> Unit,
) {
    val kind = SpotifySound.itemKind(link)
    val dark = isSystemInDarkTheme()
    val url = remember(link, dark) { SpotifySound.embedUrl(link, dark = dark) }
    var reloadKey by remember(link) { mutableIntStateOf(0) }
    var embedState by remember(link, reloadKey) {
        mutableStateOf(if (a.hasInternet()) EmbedState.LOADING else EmbedState.OFFLINE)
    }
    var webViewRef by remember(link, reloadKey) { mutableStateOf<WebView?>(null) }
    val owner = LocalLifecycleOwner.current
    val currentPause by rememberUpdatedState(pausePreview)
    LaunchedEffect(pausePreview, webViewRef) {
        val view = webViewRef ?: return@LaunchedEffect
        if (pausePreview) view.onPause()
        else if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onResume()
    }
    DisposableEffect(owner, link, reloadKey) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> webViewRef?.onPause()
                Lifecycle.Event.ON_RESUME -> if (!currentPause) webViewRef?.onResume()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Surface(color = colors.surface, shape = RoundedCornerShape(16.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                WholeWords(
                    "Spotify · $kind",
                    Modifier.weight(1f).padding(start = 4.dp),
                    style = type.titleSmall,
                    maxLines = 2,
                )
                IconButton(open, Modifier.size(44.dp)) {
                    Icon(
                        Icons.Outlined.OpenInNew,
                        tr("Open in Spotify", "Abrir en Spotify") + " · $kind",
                        tint = colors.primary,
                    )
                }
                IconButton(remove, Modifier.size(44.dp)) {
                    Icon(
                        Icons.Outlined.Close,
                        tr("Remove", "Eliminar") + " · $kind",
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
            if (embedState == EmbedState.OFFLINE) {
                Surface(
                    color = colors.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Illustration(Artwork.NOTES, Modifier.size(32.dp))
                        WholeWords(
                            tr(
                                "Connect to the internet to see the Spotify preview.",
                                "Conéctate a internet para ver la vista previa de Spotify.",
                            ),
                            Modifier.weight(1f),
                            style = type.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        PlainButton({
                            if (a.hasInternet()) reloadKey++
                        }) {
                            Text(tr("Retry", "Reintentar"))
                        }
                    }
                }
            } else {
                Box(Modifier.fillMaxWidth().height(152.dp).clip(RoundedCornerShape(12.dp))) {
                    key(reloadKey) {
                        AndroidView(
                            factory = { context ->
                                WebView(context).also { view ->
                                    webViewRef = view
                                    configureSpotifyWebView(
                                        webView = view,
                                        url = url,
                                        open = open,
                                        onReady = {
                                            if (embedState == EmbedState.LOADING)
                                                embedState = EmbedState.READY
                                        },
                                        onFailed = { embedState = EmbedState.OFFLINE },
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                            onRelease = { view ->
                                if (webViewRef === view) webViewRef = null
                                view.stopLoading()
                                view.onPause()
                                view.loadUrl("about:blank")
                                view.clearHistory()
                                view.removeAllViews()
                                view.destroy()
                            },
                        )
                    }
                    if (embedState == EmbedState.LOADING) {
                        Surface(Modifier.fillMaxSize(), color = colors.surfaceContainer) {
                            Box(
                                Modifier.fillMaxSize().padding(12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                WholeWords(
                                    tr(
                                        "Loading Spotify preview…",
                                        "Cargando vista previa de Spotify…",
                                    ),
                                    style = type.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotifyControls(
    a: MainActivity,
    valid: List<String>,
    draft: String,
    showInput: Boolean,
    problem: String,
    onDraft: (String) -> Unit,
    onPaste: () -> Unit,
    onShowInput: () -> Unit,
) {
    val backup = remember(a) { a.engine().sounds.backup().name }
    val stopTyping = stopTyping()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showInput)
            OutlinedTextField(
                draft,
                onDraft,
                Modifier.fillMaxWidth(),
                label = { Text(tr("Spotify link", "Enlace de Spotify")) },
                maxLines = 3,
                isError = draft.isNotBlank() && SpotifySound.read(draft) == null,
            )
        if (valid.size < SpotifySound.LIMIT) {
            SoftButton(
                {
                    stopTyping()
                    onPaste()
                },
                Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (valid.isEmpty()) tr("Paste link", "Pegar enlace")
                    else tr("Paste another link", "Pegar otro enlace"),
                )
            }
            if (valid.isNotEmpty() && !showInput)
                PlainButton(onShowInput, Modifier.fillMaxWidth()) {
                    Text(tr("Enter link manually", "Escribir enlace manualmente"))
                }
        }
        val wrong =
            problem.ifEmpty {
                if (draft.isBlank() || SpotifySound.read(draft) != null) ""
                else SpotifySound.problem(draft)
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
                "The backup sound rang instead because Android routed media to headphones or Bluetooth. Disconnect Bluetooth, set up the speaker routine in Sound & snooze (under Speaker or System), or choose Bluetooth if you want Spotify there.",
                "Sonó el respaldo porque Android envió el audio multimedia a audífonos o Bluetooth. Desconecta Bluetooth, configura la rutina de altavoz en Sonido y posponer (en Altavoz o Sistema), o elige Bluetooth si quieres Spotify ahí.",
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
