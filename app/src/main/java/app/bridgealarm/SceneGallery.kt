package app.bridgealarm

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

@Composable
internal fun SceneGallery(
    a: MainActivity,
    owner: String,
    selected: AlarmFace?,
    busy: Boolean,
    onBusy: (Boolean) -> Unit,
    select: (AlarmFace?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf(false) }
    val revision by PersonalScene.revision.collectAsStateWithLifecycle()
    val hasImage = remember(owner, revision) { PersonalScene.exists(a, owner) }
    val settings = a.engine().options
    val clipId = remember(owner, revision) { settings.gifId(owner) }
    var gif by remember(owner, revision) { mutableStateOf(settings.gifPlayback(owner)) }
    val apply by rememberUpdatedState(select)
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null)
                scope.launch {
                    onBusy(true)
                    try {
                        error = !PersonalScene.choose(a, uri, owner)
                        if (!error) apply(AlarmFace.PHOTO)
                    } finally {
                        onBusy(false)
                    }
                }
        }
    fun choose() {
        if (!busy)
            runCatching {
                error = false
                picker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            }
                .onFailure { error = true }
    }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (pair in AlarmFace.entries.chunked(2)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (face in pair) {
                    Box(Modifier.weight(1f)) {
                        if (face == AlarmFace.PHOTO && !hasImage)
                            OutlinedButton(
                                ::choose,
                                Modifier.fillMaxWidth().heightIn(min = 120.dp),
                                enabled = !busy,
                                shape = Shell,
                            ) {
                                Column(
                                    horizontalAlignment =
                                        androidx.compose.ui.Alignment.CenterHorizontally,
                                ) {
                                    Icon(Icons.Outlined.AddPhotoAlternate, null)
                                    Text(tr("Photo or GIF", "Foto o GIF"))
                                }
                            }
                        else
                            FaceOption(a, RingScene(face, owner), face == selected, !busy) {
                                select(face)
                            }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (hasImage)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(::choose, enabled = !busy) { Text(tr("Replace", "Reemplazar")) }
            TextButton(
                {
                    if (selected == AlarmFace.PHOTO) select(null)
                    PersonalScene.remove(a, owner)
                    error = false
                },
                enabled = !busy,
            ) {
                Text(
                    if (gif != null) tr("Remove GIF", "Quitar GIF")
                    else tr("Remove photo", "Quitar foto"),
                )
            }
        }
    if (hasImage && clipId != null && selected == AlarmFace.PHOTO && !busy) {
        Toggle(tr("Play this GIF", "Animar este GIF"), gif == true) {
            settings.setGifPlayback(owner, clipId, it)
            gif = it
        }
        Hint(
            if (!settings.read().backgroundMotion)
                tr(
                    "Turn on Animate backgrounds below to see motion.",
                    "Activa Animar fondos más abajo para ver el movimiento.",
                )
            else
                tr(
                    "Avoid flashing clips. Preview the alarm before using it.",
                    "Evita los destellos. Prueba la alarma antes de usarla.",
                ),
        )
    }
    if (error)
        Text(
            tr(
                "Couldn’t open this file. Try a photo or a short GIF up to 8 MB and 1,440 px per side.",
                "No se pudo abrir el archivo. Prueba con una foto o un GIF corto de hasta 8 MB y 1,440 px por lado.",
            ),
            color = colors.error,
        )
    Hint(
        tr(
            "This phone keeps a private copy. Anyone looking at your lock screen may see it. After a restart, Dawn appears until you unlock once.",
            "La copia privada se guarda en el teléfono. Se puede ver en la pantalla bloqueada. Al reiniciar verás Alba hasta el primer desbloqueo.",
        ),
    )
}
