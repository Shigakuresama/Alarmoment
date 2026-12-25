// minSdk 28: the platform ExifInterface reads orientation from a stream without a new dependency.
@file:Suppress("ExifInterface")

package app.bridgealarm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * A display name and picture kept only on this phone. Nothing here is sent to Alarmoment's
 * server: the service keeps usernames only.
 */
internal data class AccountProfile(
    val displayName: String = "",
    val avatarArt: Artwork? = null,
    val photoPath: String = "",
) {
    val isEmpty
        get() = displayName.isBlank() && avatarArt == null && photoPath.isBlank()
}

/** Built-in illustrations people can pick instead of a photo. */
internal val AVATAR_CHOICES =
    listOf(
        Artwork.SUN,
        Artwork.MOON,
        Artwork.COFFEE,
        Artwork.PAW,
        Artwork.LEAF,
        Artwork.GAME,
        Artwork.STARS,
        Artwork.PAINT,
        Artwork.WORK,
        Artwork.SPORT,
    )

internal const val DISPLAY_NAME_MAX = 40

internal fun avatarArt(name: String?): Artwork? = AVATAR_CHOICES.firstOrNull { it.name == name }

// Bidirectional overrides and isolates can make a name read differently from what it stores.
private fun isBidiControl(c: Char) =
    c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' || c == '\u200E' || c == '\u200F'

/** Cut at [max] characters without splitting a surrogate pair. */
internal fun cleanCut(text: String, max: Int): String {
    if (text.length <= max) return text
    var end = max
    if (end > 0 && Character.isHighSurrogate(text[end - 1])) end--
    return text.substring(0, end)
}

/** One line, no control characters, single spaces, at most 40 characters. */
internal fun sanitizeDisplayName(raw: String): String {
    val spaced = buildString(raw.length) {
        var space = false
        for (c in raw) {
            if (isBidiControl(c)) continue
            if (c.isWhitespace() || Character.isISOControl(c) || c == '\u00A0') {
                space = true
                continue
            }
            if (space && isNotEmpty()) append(' ')
            space = false
            append(c)
        }
    }
    return cleanCut(spaced, DISPLAY_NAME_MAX).trimEnd()
}

/** The largest power of two that keeps the shorter side at or above [target] pixels. */
internal fun photoSampleSize(width: Int, height: Int, target: Int): Int {
    var sample = 1
    val side = min(width, height)
    while (side / (sample * 2) >= target) sample *= 2
    return sample
}

/** Local display names and pictures for your own account and for friends, never uploaded. */
internal class AccountProfileStore(private val app: Context) {
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Shared by every store on this process, so any screen updates when one saves. */
    val revision: StateFlow<Int> = changes.asStateFlow()

    private val folder
        get() = File(app.filesDir, FOLDER)

    fun ownKey(uid: String) = "own." + digest(uid)

    private fun peerIndexKey(ownerUid: String) = "peers." + digest(ownerUid)

    // Scoped by local account UID so a second account on the same phone never inherits peers.
    fun peerKey(ownerUid: String, handle: String) =
        "peer." + digest("$ownerUid:${handle.trim().removePrefix("@").lowercase()}")

    fun readOwn(uid: String) = read(ownKey(uid))

    fun saveOwn(uid: String, profile: AccountProfile) = save(ownKey(uid), profile)

    fun clearOwn(uid: String) {
        val index = peerIndexKey(uid)
        for (peer in prefs.getStringSet(index, emptySet()).orEmpty()) clear(peer)
        prefs.edit { remove(index) }
        clear(ownKey(uid))
    }

    fun readPeer(ownerUid: String, handle: String) = read(peerKey(ownerUid, handle))

    fun savePeer(ownerUid: String, handle: String, profile: AccountProfile): AccountProfile {
        val key = peerKey(ownerUid, handle)
        val index = peerIndexKey(ownerUid)
        val saved = save(key, profile)
        val existing = prefs.getStringSet(index, emptySet()).orEmpty()
        prefs.edit {
            if (saved.isEmpty) putStringSet(index, existing - key)
            else putStringSet(index, existing + key)
        }
        return saved
    }

    fun clearPeer(ownerUid: String, handle: String) {
        val key = peerKey(ownerUid, handle)
        val index = peerIndexKey(ownerUid)
        val existing = prefs.getStringSet(index, emptySet()).orEmpty()
        prefs.edit { putStringSet(index, existing - key) }
        clear(key)
    }

    private fun photoFile(key: String) = File(folder, digest(key) + ".jpg")

    private fun draftFile(key: String) = photoFile(draftKey(key))

    private fun read(key: String): AccountProfile {
        val raw = prefs.getString(key, null) ?: return AccountProfile()
        return try {
            val json = JSONObject(raw)
            val photo = json.optString("photo")
            AccountProfile(
                sanitizeDisplayName(json.optString("name")),
                avatarArt(json.optString("art")),
                photo.takeIf { it == photoFile(key).absolutePath && safePhoto(app, it) != null }
                    .orEmpty(),
            )
        } catch (_: org.json.JSONException) {
            AccountProfile()
        }
    }

    /**
     * Saves the profile. A photo picked in the editor sits in a draft file until now: it replaces
     * the saved photo. A blank photo removes the saved one.
     */
    fun save(key: String, profile: AccountProfile): AccountProfile {
        val final = photoFile(key)
        val draft = draftFile(key)
        var replaceFailed = false
        val photo =
            when (profile.photoPath) {
                final.absolutePath -> final.takeIf { it.isFile }?.absolutePath.orEmpty()
                draft.absolutePath ->
                    if (draft.isFile && move(draft, final)) final.absolutePath
                    else {
                        replaceFailed = true
                        final.takeIf { it.isFile }?.absolutePath.orEmpty()
                    }
                else -> ""
            }
        if (profile.photoPath.isEmpty() && !replaceFailed) final.delete()
        draft.delete()
        val clean =
            AccountProfile(sanitizeDisplayName(profile.displayName), profile.avatarArt, photo)
        prefs.edit {
            if (clean.isEmpty) remove(key)
            else
                putString(
                    key,
                    JSONObject()
                        .put("name", clean.displayName)
                        .put("art", clean.avatarArt?.name.orEmpty())
                        .put("photo", clean.photoPath)
                        .toString(),
                )
        }
        bump()
        return clean
    }

    fun clear(key: String) {
        prefs.edit { remove(key) }
        photoFile(key).delete()
        draftFile(key).delete()
        bump()
    }

    /** Drop a photo picked in an editor that was then cancelled. */
    fun discardDraft(key: String) {
        if (draftFile(key).delete()) bump()
    }

    /**
     * Copies a picked image into private storage as a square JPEG of at most 256 pixels. Decoding
     * and re-encoding leaves the location and camera tags behind. Call off the main thread.
     */
    fun importPhoto(uri: Uri, key: String): String? =
        try {
            val resolver = app.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null
            else {
                val orientation =
                    try {
                        resolver.openInputStream(uri)?.use {
                            ExifInterface(it).getAttributeInt(
                                ExifInterface.TAG_ORIENTATION,
                                ExifInterface.ORIENTATION_NORMAL,
                            )
                        } ?: ExifInterface.ORIENTATION_NORMAL
                    } catch (_: Exception) {
                        ExifInterface.ORIENTATION_NORMAL
                    }
                val options =
                    BitmapFactory.Options().apply {
                        inSampleSize = photoSampleSize(bounds.outWidth, bounds.outHeight, PHOTO_SIZE)
                    }
                val decoded =
                    resolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, options)
                    }
                if (decoded == null) null
                else {
                    val square = square(decoded, orientation)
                    try {
                        write(square, photoFile(key))
                    } finally {
                        if (square !== decoded) square.recycle()
                        decoded.recycle()
                    }
                }
            }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }

    private fun write(image: Bitmap, target: File): String? {
        val dir = folder
        if (!dir.isDirectory && !dir.mkdirs()) return null
        val temp = File.createTempFile("photo", ".tmp", dir)
        try {
            val ok = temp.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (!ok || !move(temp, target)) return null
        } finally {
            temp.delete()
        }
        bump()
        return target.absolutePath
    }

    companion object {
        const val PREFS = "account_profiles"
        const val FOLDER = "profiles"
        const val PHOTO_SIZE = 256
        private val changes = MutableStateFlow(0)

        val changesFlow: StateFlow<Int>
            get() = changes

        fun draftKey(key: String) = "$key#draft"

        private fun bump() = changes.update { it + 1 }

        private fun move(from: File, to: File) =
            try {
                Files.move(
                    from.toPath(),
                    to.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
                true
            } catch (_: Exception) {
                false
            }

        /** Apply all 8 EXIF orientations (rotation, horizontal/vertical flip, transpose, transverse). */
        internal fun orientationTransform(orientation: Int): Pair<Int, Boolean> =
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0 to true
                ExifInterface.ORIENTATION_ROTATE_180 -> 180 to false
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180 to true
                // In Y-down coordinates, postScale(-1, 1) then postRotate(270) yields (x,y)->(y,x) (TRANSPOSE)
                // and postScale(-1, 1) then postRotate(90) yields (x,y)->(-y,-x) (TRANSVERSE).
                ExifInterface.ORIENTATION_TRANSPOSE -> 270 to true
                ExifInterface.ORIENTATION_ROTATE_90 -> 90 to false
                ExifInterface.ORIENTATION_TRANSVERSE -> 90 to true
                ExifInterface.ORIENTATION_ROTATE_270 -> 270 to false
                else -> 0 to false
            }

        /** Center crop to a square, orient upright (all 8 EXIF values) and scale to at most 256 px. */
        private fun square(source: Bitmap, orientation: Int): Bitmap {
            val side = min(source.width, source.height)
            val x = (source.width - side) / 2
            val y = (source.height - side) / 2
            val (turn, flipX) = orientationTransform(orientation)
            val matrix = Matrix()
            if (side > PHOTO_SIZE) matrix.postScale(PHOTO_SIZE / side.toFloat(), PHOTO_SIZE / side.toFloat())
            // Flip horizontally before rotating around the center matches EXIF spec for 2, 4, 5, 7.
            if (flipX) matrix.postScale(-1f, 1f)
            if (turn != 0) matrix.postRotate(turn.toFloat())
            return Bitmap.createBitmap(source, x, y, side, side, matrix, true)
        }

        /** Only files directly inside this app's profiles folder are ever decoded. */
        fun safePhoto(context: Context, path: String): File? {
            if (path.isBlank()) return null
            return try {
                val dir = File(context.filesDir, FOLDER).canonicalFile
                val file = File(path).canonicalFile
                file.takeIf { it.parentFile == dir && it.name.endsWith(".jpg") && it.isFile }
            } catch (_: Exception) {
                null
            }
        }
    }
}

private fun decodePhoto(context: Context, path: String): ImageBitmap? {
    val file = AccountProfileStore.safePhoto(context, path) ?: return null
    return try {
        BitmapFactory.decodeFile(file.path)?.asImageBitmap()
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}

internal fun monogram(profile: AccountProfile, fallbackHandle: String): String {
    val source = profile.displayName.trim().ifBlank { fallbackHandle.trim().removePrefix("@") }
    if (source.isEmpty()) return "?"
    return String(Character.toChars(source.codePointAt(0))).uppercase()
}

// Signature kept as agreed with the screens that call it: size before modifier.
@Suppress("ModifierParameter")
@Composable
internal fun ProfileAvatar(
    profile: AccountProfile,
    fallbackHandle: String,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier,
    premium: Boolean = false,
) {
    val context = LocalContext.current
    val revision by AccountProfileStore.changesFlow.collectAsState()
    val photo = remember(profile.photoPath, revision) { decodePhoto(context, profile.photoPath) }
    val art = profile.avatarArt
    val innerSize =
        if (premium) (size - (size * 0.075f).coerceIn(2.dp, 3.5.dp) * 2 - 3.dp).coerceAtLeast(16.dp)
        else size
    val content: @Composable (Modifier) -> Unit = { target ->
        when {
            photo != null ->
                Image(
                    photo,
                    null,
                    target.clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
            art != null ->
                Box(
                    target.background(colors.secondaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Illustration(art, Modifier.size(innerSize * 0.78f))
                }
            else ->
                Box(
                    target.background(colors.primary.copy(alpha = .16f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        monogram(profile, fallbackHandle),
                        color = colors.primary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = (innerSize.value * 0.42f).sp,
                        maxLines = 1,
                    )
                }
        }
    }
    if (premium) {
        PremiumAvatarRing(
            modifier.size(size),
            ringWidth = (size * 0.075f).coerceIn(2.dp, 3.5.dp),
            gap = 1.5.dp,
        ) {
            content(Modifier.fillMaxSize())
        }
    } else {
        content(modifier.size(size))
    }
}

/** Avatar with "Name · @handle", or just "@handle" without a saved name. */
@Composable
internal fun ProfileLine(
    profile: AccountProfile,
    handle: String,
    size: Dp = 32.dp,
    premium: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProfileAvatar(profile, handle, size, premium = premium)
        Hint(
            if (profile.displayName.isBlank()) "@$handle"
            else profile.displayName + " · @" + handle,
        )
    }
}

internal fun profilePrivacyNote() =
    tr(
        "Saved only on this phone — never uploaded to Alarmoment’s server.",
        "Se guarda solo en este teléfono; nunca se sube al servidor de Alarmoment.",
    )

@Composable
internal fun ProfileEditorDialog(
    a: MainActivity,
    title: String,
    initial: AccountProfile,
    fallbackHandle: String,
    keyForPhoto: String,
    onSave: (AccountProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    val store = remember(a) { AccountProfileStore(a) }
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(initial.displayName) }
    var artName by rememberSaveable { mutableStateOf(initial.avatarArt?.name.orEmpty()) }
    var photo by rememberSaveable { mutableStateOf(initial.photoPath) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val art = avatarArt(artName)
    val draft = AccountProfile(name, art, photo)
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                busy = true
                failed = false
                scope.launch {
                    val path =
                        withContext(Dispatchers.IO) {
                            store.importPhoto(uri, AccountProfileStore.draftKey(keyForPhoto))
                        }
                    busy = false
                    if (path == null) failed = true else photo = path
                }
            }
        }
    val cancel = {
        store.discardDraft(keyForPhoto)
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = cancel,
        modifier = Modifier.safeDrawingPadding().imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(title) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ProfileAvatar(
                        draft,
                        fallbackHandle,
                        64.dp,
                        Modifier.semantics {
                            contentDescription = tr("Picture preview", "Vista previa de la imagen")
                        },
                    )
                    Column(Modifier.weight(1f)) {
                        WholeWords(
                            sanitizeDisplayName(name).ifBlank { "@$fallbackHandle" },
                            style = type.titleMedium,
                        )
                        if (name.isNotBlank()) Hint("@$fallbackHandle")
                    }
                }
                OutlinedTextField(
                    name,
                    { name = cleanCut(it.replace('\n', ' '), DISPLAY_NAME_MAX) },
                    Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Display name", "Nombre visible")) },
                    supportingText = {
                        Text(
                            tr("Optional", "Opcional") + " · ${name.length}/$DISPLAY_NAME_MAX",
                        )
                    },
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SoftButton({ picker.launch("image/*") }, enabled = !busy) {
                        Illustration(Artwork.SCENE, Modifier.size(24.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Pick photo", "Elegir foto"))
                    }
                    if (photo.isNotBlank())
                        PlainButton({ photo = "" }) { Text(tr("Remove photo", "Quitar foto")) }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed)
                    Text(
                        tr(
                            "That image couldn’t be opened. Try another photo.",
                            "No se pudo abrir esa imagen. Prueba con otra foto.",
                        ),
                        color = colors.error,
                        style = type.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                Text(tr("Or choose an illustration", "O elige una ilustración"), style = type.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (choice in AVATAR_CHOICES) {
                        val selected = choice == art
                        val label = avatarLabel(choice)
                        Box(
                            Modifier.size(52.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) colors.secondaryContainer
                                    else colors.surfaceVariant,
                                    CircleShape,
                                )
                                .border(
                                    if (selected) 2.dp else 0.dp,
                                    if (selected) colors.primary else colors.surfaceVariant,
                                    CircleShape,
                                )
                                .selectable(selected, role = Role.RadioButton) {
                                    artName = if (selected) "" else choice.name
                                }
                                .semantics { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) {
                            Illustration(choice, Modifier.size(40.dp))
                        }
                    }
                }
                if (photo.isNotBlank() && art != null)
                    Hint(
                        tr(
                            "Your photo shows here. Private cards you send use the illustration.",
                            "Aquí se ve tu foto. Las tarjetas privadas que envíes usan la ilustración.",
                        ),
                    )
                Hint(profilePrivacyNote())
            }
        },
        confirmButton = {
            PlainButton(
                {
                    onSave(AccountProfile(sanitizeDisplayName(name), art, photo))
                    onDismiss()
                },
                enabled = !busy,
            ) {
                Text(tr("Save", "Guardar"))
            }
        },
        dismissButton = { PlainButton(cancel) { Text(tr("Cancel", "Cancelar")) } },
    )
}

internal fun avatarLabel(art: Artwork) =
    when (art) {
        Artwork.SUN -> tr("Sun", "Sol")
        Artwork.MOON -> tr("Moon", "Luna")
        Artwork.COFFEE -> tr("Coffee", "Café")
        Artwork.PAW -> tr("Paw", "Huella")
        Artwork.LEAF -> tr("Leaf", "Hoja")
        Artwork.GAME -> tr("Game", "Juego")
        Artwork.STARS -> tr("Stars", "Estrellas")
        Artwork.PAINT -> tr("Paint", "Pintura")
        Artwork.WORK -> tr("Work", "Trabajo")
        Artwork.SPORT -> tr("Sport", "Deporte")
        else -> art.name.lowercase()
    }
