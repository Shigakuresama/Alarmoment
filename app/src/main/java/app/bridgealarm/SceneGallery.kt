package app.bridgealarm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keep just a scaled, metadata-free copy. No saved URI, gallery permission, or Android backup. */
internal object PersonalScene {
    private const val EDGE = 1800
    var revision by mutableIntStateOf(0)
        private set

    private fun file(c: Context) = AtomicFile(File(c.noBackupFilesDir, "ring-scene.jpg"))

    suspend fun choose(c: Context, uri: Uri): Boolean {
        if (!c.unlocked() || uri.scheme != "content") return false
        val ok =
            withContext(Dispatchers.IO) {
                runCatching {
                    val source = ImageDecoder.createSource(c.contentResolver, uri)
                    val image =
                        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                            val w = info.size.width
                            val h = info.size.height
                            require(w in 1..40000 && h in 1..40000 && w.toLong() * h <= 180_000_000)
                            val scale = minOf(1f, EDGE.toFloat() / maxOf(w, h))
                            decoder.setTargetSize(
                                maxOf(1, (w * scale).roundToInt()),
                                maxOf(1, (h * scale).roundToInt()),
                            )
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                    try {
                        val target = file(c)
                        val output = target.startWrite()
                        try {
                            check(image.compress(Bitmap.CompressFormat.JPEG, 91, output))
                            target.finishWrite(output)
                        } catch (error: Throwable) {
                            target.failWrite(output)
                            throw error
                        }
                    } finally {
                        image.recycle()
                    }
                }
                    .isSuccess
            }
        if (ok) revision++
        return ok
    }

    suspend fun read(c: Context): ImageBitmap? =
        withContext(Dispatchers.IO) {
            if (!c.unlocked()) return@withContext null
            runCatching {
                file(c).openRead().use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }
                .getOrNull()
        }

    fun exists(c: Context) = c.unlocked() && file(c).baseFile.exists()

    fun remove(c: Context) {
        if (c.unlocked()) file(c).delete()
        revision++
    }
}

@Composable
internal fun SceneImage(face: AlarmFace, modifier: Modifier) {
    val context = LocalContext.current
    val image by
        produceState<ImageBitmap?>(null, face, PersonalScene.revision) {
            value = if (face == AlarmFace.PHOTO) PersonalScene.read(context) else null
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
internal fun SceneGallery(a: MainActivity, options: WakeOptions, update: (WakeOptions) -> Unit) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val current by rememberUpdatedState(options)
    val hasImage = remember(PersonalScene.revision) { PersonalScene.exists(a) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null)
                scope.launch {
                    working = true
                    try {
                        error = !PersonalScene.choose(a, uri)
                        if (!error) update(current.copy(face = AlarmFace.PHOTO))
                    } finally {
                        working = false
                    }
                }
        }
    fun choose() {
        if (!working)
            runCatching {
                picker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            }
                .onFailure { error = true }
    }
    for (pair in AlarmFace.entries.chunked(2)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (face in pair) {
                Box(Modifier.weight(1f)) {
                    if (face == AlarmFace.PHOTO && !hasImage)
                        OutlinedButton(
                            ::choose,
                            Modifier.fillMaxWidth().heightIn(min = 120.dp),
                            enabled = !working,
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
                        FaceOption(a, face, face == options.face) {
                            update(options.copy(face = face))
                        }
                }
            }
        }
    }
    if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (hasImage)
        Row {
            TextButton(::choose, enabled = !working) { Text(tr("Change photo", "Cambiar foto")) }
            TextButton(
                {
                    PersonalScene.remove(a)
                    if (options.face == AlarmFace.PHOTO) update(options.copy(face = AlarmFace.DAWN))
                },
                enabled = !working,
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
            "This phone keeps a private copy for your alarm. It can appear on the lock screen. After a restart, Dawn appears until you unlock once.",
            "Este teléfono guarda una copia privada para la alarma. Puede verse en la pantalla bloqueada. Al reiniciar verás Alba hasta el primer desbloqueo.",
        ),
    )
}
