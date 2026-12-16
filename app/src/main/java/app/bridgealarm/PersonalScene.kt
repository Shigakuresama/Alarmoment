package app.bridgealarm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One private, metadata-free image per scope. Keep the original in the system picker. */
internal object PersonalScene {
    private const val EDGE = 1800
    private const val PREVIEW_EDGE = 480
    private val changes = MutableStateFlow(0)
    val revision = changes.asStateFlow()

    // A thumbnail can repair playback settings and refresh the UI without changing any file.
    // Only a replacement or removal can invalidate a picker result. Access under this lock.
    private var fileRevision = 0L

    private fun legacy(c: Context) = AtomicFile(File(c.noBackupFilesDir, "ring-scene.jpg"))

    private fun target(c: Context, owner: String): AtomicFile {
        val suffix = if (owner.isEmpty()) "" else "-" + digest(owner)
        return AtomicFile(File(c.noBackupFilesDir, "ring-scene$suffix.media"))
    }

    // A category must never display a different category's image for even a single frame.
    private fun existing(c: Context, owner: String): AtomicFile? {
        val current = target(c, owner)
        if (current.baseFile.exists()) return current
        return if (owner.isEmpty()) legacy(c).takeIf { it.baseFile.exists() } else null
    }

    private fun still(
        source: ImageDecoder.Source,
        edge: Int,
        inspect: (ImageDecoder.ImageInfo) -> Unit = {},
    ) =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            inspect(info)
            val w = info.size.width
            val h = info.size.height
            require(w in 1..40000 && h in 1..40000 && w.toLong() * h <= 180_000_000)
            val scale = minOf(1f, edge.toFloat() / maxOf(w, h))
            decoder.setTargetSize(
                maxOf(1, (w * scale).roundToInt()),
                maxOf(1, (h * scale).roundToInt()),
            )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    private fun clip(data: ByteBuffer): AnimatedImageDrawable {
        val source = ImageDecoder.createSource(data)
        val drawable = ImageDecoder.decodeDrawable(source) as AnimatedImageDrawable
        drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        return drawable
    }

    // New clips carry a private, per-import ID in the same atomic write as the bytes.
    // A previous opt-in cannot play a replacement, even if Android kills the picker
    // between the file commit and the preferences write. JPEGs keep their old format.
    private val clipHeader = "AMG1".toByteArray(Charsets.US_ASCII)
    private const val ID_LENGTH = 36

    private data class Import(val bytes: ByteArray, val clipId: String? = null)

    private data class Media(val data: ByteBuffer, val clipId: String?)

    private fun media(raw: ByteArray): Media {
        val data = ByteBuffer.wrap(raw)
        if (
            raw.size < clipHeader.size + ID_LENGTH ||
                !clipHeader.indices.all { raw[it] == clipHeader[it] }
        )
            return Media(data, null)
        val id = String(raw, clipHeader.size, ID_LENGTH, Charsets.US_ASCII)
        data.position(clipHeader.size + ID_LENGTH)
        return Media(data.slice(), id)
    }

    private fun encode(c: Context, uri: Uri): Import {
        val resolver = c.contentResolver
        // Bound GIF work before passing the file to Android, even on older phones.
        val clean =
            if (resolver.getType(uri) == "image/gif")
                checkNotNull(resolver.openInputStream(uri)).use { SceneGif(it).clean() }
            else null
        val source =
            if (clean != null) ImageDecoder.createSource(ByteBuffer.wrap(clean))
            else ImageDecoder.createSource(resolver, uri)
        var animated = false
        val bitmap =
            still(source, EDGE) { info ->
                animated = clean != null && info.isAnimated
            }
        return try {
            if (clean != null && animated) {
                clip(ByteBuffer.wrap(clean))
                Import(clean, UUID.randomUUID().toString())
            } else
                ByteArrayOutputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 91, it))
                    Import(it.toByteArray())
                }
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun choose(c: Context, uri: Uri, owner: String = ""): Boolean {
        if (!c.unlocked() || uri.scheme != "content") return false
        val version = synchronized(this) { fileRevision }
        return withContext(Dispatchers.IO) {
            try {
                val (bytes, clipId) = encode(c, uri)
                ensureActive()
                synchronized(this@PersonalScene) {
                    // Ignore a late picker result if its slot was removed or replaced.
                    if (version != fileRevision) return@synchronized false
                    val file = target(c, owner)
                    val output = file.startWrite()
                    try {
                        if (clipId != null) {
                            output.write(clipHeader)
                            output.write(clipId.toByteArray(Charsets.US_ASCII))
                        }
                        output.write(bytes)
                        file.finishWrite(output)
                    } catch (failure: Throwable) {
                        file.failWrite(output)
                        throw failure
                    }
                    fileRevision++
                    if (owner.isEmpty()) legacy(c).delete()
                    c.engine().options.replaceGif(owner, clipId)
                    changes.value++
                    true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }
    }

    @Synchronized
    private fun stored(c: Context, owner: String): Media? {
        if (!c.unlocked()) return null
        val image = existing(c, owner)?.readFully()?.let(::media) ?: return null
        val settings = c.engine().options
        // Recover an interrupted write as a new still import, never as an opt-in.
        if (image.clipId != settings.gifId(owner)) {
            settings.replaceGif(owner, image.clipId)
            changes.value++
        }
        return image
    }

    suspend fun read(c: Context, owner: String = "", thumbnail: Boolean = false): ImageBitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val image = stored(c, owner) ?: return@withContext null
                still(
                        ImageDecoder.createSource(image.data),
                        if (thumbnail) PREVIEW_EDGE else EDGE,
                    )
                    .asImageBitmap()
            }
                .getOrNull()
        }

    suspend fun animation(c: Context, owner: String): AnimatedImageDrawable? =
        withContext(Dispatchers.IO) {
            try {
                val image = stored(c, owner) ?: return@withContext null
                if (image.clipId != null && c.engine().options.approvedGif(owner) == image.clipId)
                    clip(image.data)
                else null
            } catch (_: Exception) {
                null
            }
        }

    fun exists(c: Context, owner: String = "") = c.unlocked() && existing(c, owner) != null

    @Synchronized
    fun remove(c: Context, owner: String = "") {
        fileRevision++
        if (c.unlocked()) {
            target(c, owner).delete()
            c.engine().options.replaceGif(owner, null)
            if (owner.isEmpty()) legacy(c).delete()
        }
        changes.value++
    }
}
