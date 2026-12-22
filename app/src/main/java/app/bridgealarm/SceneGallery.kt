package app.bridgealarm

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*

@Composable
internal fun SceneGallery(
    a: MainActivity,
    owner: String,
    selected: AlarmFace?,
    categories: List<Category>,
    onDeleted: (List<String>) -> Unit,
    busy: Boolean,
    onBusy: (Boolean) -> Unit,
    select: (AlarmFace?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf("") }
    val items by SceneStore.items.collectAsStateWithLifecycle()
    val settings = a.engine().options
    var deleting by remember { mutableStateOf<MediaItem?>(null) }
    var focus by remember { mutableStateOf("") }
    var limit by remember { mutableIntStateOf(10) }
    val apply by rememberUpdatedState(select)
    val deleted by rememberUpdatedState(onDeleted)
    val invalid =
        tr(
            "Choose a photo or a GIF up to 8 MB, 1,440 px per side and 180 frames.",
            "Elige una foto o un GIF de hasta 8 MB, 1.440 px por lado y 180 fotogramas.",
        )
    fun work(action: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            onBusy(true)
            error = ""
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: LibraryFull) {
                error =
                    tr(
                        "Library full (50 items or 100 MB). Remove a photo or GIF first.",
                        "Biblioteca llena (50 archivos o 100 MB). Elimina una foto o un GIF.",
                    )
            } catch (_: StorageLow) {
                error = storageMessage()
            } catch (_: Exception) {
                error =
                    tr(
                        "Could not save changes. Try again.",
                        "No se pudieron guardar los cambios. Inténtalo de nuevo.",
                    )
            } finally {
                onBusy(false)
            }
        }
    }
    LaunchedEffect(Unit) {
        try {
            withContext(Dispatchers.IO) { SceneStore.open(a) }
        } catch (_: StorageLow) {
            error = storageMessage()
        } catch (_: LibraryFull) {
            error =
                tr(
                    "Library full. Original files are safe.",
                    "Biblioteca llena. Se conservan los originales.",
                )
        } catch (_: Exception) {
            error = tr("Could not load saved images.", "No se pudieron cargar las imágenes.")
        }
    }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null)
                work {
                    val id =
                        try {
                            PersonalScene.importMedia(a, uri, owner)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: LibraryFull) {
                            throw e
                        } catch (e: StorageLow) {
                            throw e
                        } catch (_: Exception) {
                            error = invalid
                            return@work
                        }
                    apply(AlarmFace.PHOTO)
                    limit =
                        maxOf(
                            limit,
                            SceneStore.items.value.asReversed().indexOfFirst { it.mediaId == id } +
                                1,
                        )
                    focus = id
                }
        }
    val revision by PersonalScene.revision.collectAsStateWithLifecycle()
    val chosen =
        remember(selected, owner, revision, items) {
            if (selected == AlarmFace.PHOTO) settings.mediaId(owner) else ""
        }
    // The switch sits by the preview button, where a still GIF gets noticed.
    items
        .find { it.mediaId == chosen && it.isGif }
        ?.let { gif ->
            Toggle(tr("Play this GIF", "Animar este GIF"), gif.gifApproved) { enabled ->
                work { withContext(Dispatchers.IO) { PersonalScene.approve(a, chosen, enabled) } }
            }
            Hint(
                tr(
                    "Applies everywhere this GIF is used, including other categories. Avoid flashing clips.",
                    "Se aplica a todas las categorías que usan este GIF. Evita los destellos.",
                ),
            )
            if (!settings.read().backgroundMotion)
                Hint(
                    tr(
                        "Turn on Animate backgrounds below to see motion.",
                        "Activa Animar fondos más abajo para ver el movimiento.",
                    ),
                )
        }
    // At large text one column, so a name such as "Medianoche" doesn't break mid-word.
    val columns = if (LocalDensity.current.fontScale > 1.3f) 1 else 2
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in AlarmFace.entries.filterNot { it == AlarmFace.PHOTO }.chunked(columns)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (face in row) Box(Modifier.weight(1f)) {
                    FaceOption(a, RingScene(face, owner), face == selected, !busy) { select(face) }
                }
                if (row.size < columns) Spacer(Modifier.weight(1f))
            }
        }
    }
    Text(tr("Your images & GIFs", "Tus imágenes y GIF"), style = type.titleMedium)
    OutlinedButton(
        {
            runCatching {
                picker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            }
                .onFailure { error = tr("Could not open picker.", "No se pudo abrir el selector.") }
        },
        Modifier.fillMaxWidth(),
        enabled = !busy,
    ) {
        Icon(Icons.Outlined.AddPhotoAlternate, null)
        Text(tr("Add photo or GIF", "Añadir foto o GIF"))
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotEmpty()) Text(error, color = colors.error)
    val ordered = items.asReversed()
    for (pair in ordered.take(limit).chunked(2)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (entry in pair) key(entry.mediaId) {
                val id = entry.mediaId
                val number = items.indexOf(entry) + 1
                val request = remember { BringIntoViewRequester() }
                Column(Modifier.weight(1f).bringIntoViewRequester(request)) {
                    val title =
                        if (!entry.isGif) tr("Photo", "Foto")
                        else if (entry.gifApproved) "GIF" else tr("GIF · Still", "GIF · Fijo")
                    FaceOption(
                        a,
                        RingScene(
                            AlarmFace.PHOTO,
                            owner,
                            settings.read().backgroundMotion,
                            entry.gifApproved,
                            id,
                        ),
                        chosen == id,
                        !busy,
                        "$title $number",
                    ) {
                        work {
                            PersonalScene.select(a, owner, id)
                            focus = ""
                            apply(AlarmFace.PHOTO)
                        }
                    }
                    TextButton({ deleting = entry }, enabled = !busy) {
                        Text(tr("Remove", "Eliminar") + " $number")
                    }
                    if (focus == id && chosen == id) {
                        Text(
                            tr("Saved and selected", "Guardado y seleccionado"),
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        LaunchedEffect(id) {
                            withFrameNanos {}
                            request.bringIntoView()
                        }
                    }
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    if (limit < items.size) TextButton({ limit += 10 }) { Text(tr("Show more", "Mostrar más")) }
    deleting?.let { target ->
        val affected = settings.ownersUsing(target.mediaId, categories)
        val names = categories.filter { it.id in affected }.joinToString { it.name }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(tr("Remove from library?", "¿Eliminar de la biblioteca?")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if ("" in affected)
                        Text(
                            tr(
                                "Default background will switch to Dawn.",
                                "El fondo general cambiará a Alba.",
                            ),
                        )
                    if (names.isNotEmpty())
                        Text(
                            tr(
                                "These categories will use the default background: $names",
                                "Estas categorías usarán el fondo general: $names",
                            ),
                        )
                    Text(
                        tr(
                            "Your original file will stay where it is.",
                            "Se conservará el archivo original.",
                        ),
                    )
                }
            },
            confirmButton = {
                TextButton({
                    deleting = null
                    work {
                        withContext(Dispatchers.IO) { PersonalScene.delete(a, target.mediaId) }
                        deleted(affected)
                    }
                }) {
                    Text(tr("Remove", "Eliminar"))
                }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(tr("Cancel", "Cancelar")) } },
        )
    }
    Hint(
        tr(
            "This phone keeps a private copy. Anyone looking at your lock screen may see it. After a restart, Dawn appears until you unlock once.",
            "La copia privada se guarda en el teléfono. Se puede ver en la pantalla bloqueada. Al reiniciar verás Alba hasta el primer desbloqueo.",
        ),
    )
}
