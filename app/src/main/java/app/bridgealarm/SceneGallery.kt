package app.bridgealarm

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

@Composable
internal fun SceneImage(
    scene: RingScene,
    modifier: Modifier,
    thumbnail: Boolean = false,
    moving: Boolean = false,
) {
    if (scene.face.landscape) {
        SceneLandscape(scene.face, modifier, moving && !thumbnail, thumbnail)
        return
    }
    val context = LocalContext.current
    val face = scene.face
    val revision by PersonalScene.revision.collectAsStateWithLifecycle()
    val image =
        key(scene, revision, thumbnail) {
            val loaded by
                produceState<ImageBitmap?>(null) {
                    if (face == AlarmFace.PHOTO)
                        value = PersonalScene.read(context, scene.owner, thumbnail)
                }
            loaded
        }
    Box(modifier) {
        val custom = image.takeIf { face == AlarmFace.PHOTO }
        if (custom == null)
            Image(
                painterResource(R.drawable.dawn),
                null,
                Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                alignment = androidx.compose.ui.Alignment.CenterStart,
            )
        else Image(custom, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(
            Modifier.matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to Ink.copy(alpha = .86f),
                        .31f to Ink.copy(alpha = if (custom == null) .20f else .49f),
                        .50f to Ink.copy(alpha = if (custom == null) .05f else .24f),
                        .82f to Ink.copy(alpha = .77f),
                        1f to Ink.copy(alpha = .91f),
                    ),
                ),
        )
    }
}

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
                                    Text(tr("Choose photo", "Elegir foto"))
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
            TextButton(::choose, enabled = !busy) { Text(tr("Change photo", "Cambiar foto")) }
            TextButton(
                {
                    if (selected == AlarmFace.PHOTO) select(null)
                    PersonalScene.remove(a, owner)
                    error = false
                },
                enabled = !busy,
            ) {
                Text(tr("Remove photo", "Quitar foto"))
            }
        }
    if (error)
        Text(
            tr(
                "Couldn’t use this picture. Choose another one.",
                "No se pudo usar esta imagen. Elige otra.",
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
