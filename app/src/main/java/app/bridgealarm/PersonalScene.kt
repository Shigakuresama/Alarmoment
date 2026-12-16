package app.bridgealarm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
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

    private fun still(source: ImageDecoder.Source, edge: Int) =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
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

    private fun encode(c: Context, uri: Uri): ByteArray {
        val bitmap = still(ImageDecoder.createSource(c.contentResolver, uri), EDGE)
        return try {
            ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 91, it))
                it.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun choose(c: Context, uri: Uri, owner: String = ""): Boolean {
        if (!c.unlocked() || uri.scheme != "content") return false
        val version = changes.value
        return withContext(Dispatchers.IO) {
            try {
                val bytes = encode(c, uri)
                ensureActive()
                synchronized(this@PersonalScene) {
                    // Ignore a late picker result if its slot was removed or replaced.
                    if (version != changes.value) return@synchronized false
                    val file = target(c, owner)
                    val output = file.startWrite()
                    try {
                        output.write(bytes)
                        file.finishWrite(output)
                    } catch (failure: Throwable) {
                        file.failWrite(output)
                        throw failure
                    }
                    if (owner.isEmpty()) legacy(c).delete()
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
    private fun bytes(c: Context, owner: String): ByteArray? =
        if (c.unlocked()) existing(c, owner)?.readFully() else null

    suspend fun read(c: Context, owner: String = "", thumbnail: Boolean = false): ImageBitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val data = bytes(c, owner) ?: return@withContext null
                still(
                        ImageDecoder.createSource(ByteBuffer.wrap(data)),
                        if (thumbnail) PREVIEW_EDGE else EDGE,
                    )
                    .asImageBitmap()
            }
                .getOrNull()
        }

    fun exists(c: Context, owner: String = "") = c.unlocked() && existing(c, owner) != null

    @Synchronized
    fun remove(c: Context, owner: String = "") {
        if (c.unlocked()) {
            target(c, owner).delete()
            if (owner.isEmpty()) legacy(c).delete()
        }
        changes.value++
    }
}
