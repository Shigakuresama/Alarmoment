package app.bridgealarm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object PersonalScene {
    private const val EDGE = 1800
    private val io = Dispatchers.IO.limitedParallelism(2)
    private val started = AtomicBoolean()
    private val scope = CoroutineScope(SupervisorJob() + io)

    fun start(c: Context) {
        if (started.compareAndSet(false, true))
            scope.launch {
                try {
                    SceneStore.open(c)
                } catch (_: Exception) {
                    started.set(false)
                }
            }
    }

    private val thumbs =
        object : LruCache<String, ImageBitmap>(CACHE_BYTES) {
            override fun sizeOf(key: String, value: ImageBitmap) =
                value.asAndroidBitmap().allocationByteCount
        }
    private val changes = MutableStateFlow(0)
    val revision = changes.asStateFlow()
    private var generation = 0L

    internal fun notifyChanged() {
        changes.value++
    }

    fun thumbnail(data: ByteArray): ByteArray {
        val bitmap = still(ImageDecoder.createSource(ByteBuffer.wrap(data)), THUMB_EDGE)
        return try {
            val out = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out))
            out.toByteArray()
        } finally {
            bitmap.recycle()
        }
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

    private data class Import(val bytes: ByteArray, val gif: Boolean = false)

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
                Import(clean, true)
            } else
                ByteArrayOutputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 91, it))
                    Import(it.toByteArray())
                }
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun importMedia(c: Context, uri: Uri, owner: String): String =
        withContext(io) {
            require(c.unlocked() && uri.scheme == "content")
            val version = synchronized(SceneStore) { generation }
            val encoded = encode(c, uri)
            ensureActive()
            synchronized(SceneStore) {
                check(version == generation)
                val db = SceneStore.open(c)
                db.sweep()
                // A newly added GIF plays. Adding the same file again keeps the saved choice.
                val entry = db.add(encoded.bytes, encoded.gif, approved = true)
                c.engine().options.linkMedia(mapOf(owner to entry.mediaId))
                c.engine().options.syncApproval(db.items, clearLegacyKeys = db.migrationComplete)
                generation++
                SceneStore.items.value = db.items
                changes.value++
                entry.mediaId
            }
        }

    suspend fun select(c: Context, owner: String, id: String) =
        withContext(io) {
            synchronized(SceneStore) {
                check(SceneStore.open(c).items.any { it.mediaId == id })
                c.engine().options.linkMedia(mapOf(owner to id))
                generation++
                changes.value++
            }
        }

    suspend fun choose(c: Context, uri: Uri, owner: String = ""): Boolean =
        try {
            importMedia(c, uri, owner)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }

    suspend fun read(
        c: Context,
        owner: String = "",
        thumbnail: Boolean = false,
        mediaId: String = "",
    ): ImageBitmap? =
        withContext(io) {
            if (!c.unlocked()) return@withContext null
            try {
                val db = SceneStore.open(c)
                val id = mediaId.ifEmpty { c.engine().options.mediaId(owner) }
                if (!SoundFiles.valid(id)) return@withContext null
                if (thumbnail)
                    thumbs.get(id)?.let {
                        return@withContext it
                    }
                val source =
                    ImageDecoder.createSource(
                        if (thumbnail) db.folder.thumb(id) else db.folder.media(id),
                    )
                still(source, if (thumbnail) THUMB_EDGE else EDGE).asImageBitmap().also {
                    if (thumbnail) thumbs.put(id, it)
                }
            } catch (_: Exception) {
                null
            }
        }

    suspend fun animation(c: Context, owner: String, mediaId: String = ""): AnimatedImageDrawable? =
        withContext(io) {
            if (!c.unlocked()) return@withContext null
            try {
                val db = SceneStore.open(c)
                val id = mediaId.ifEmpty { c.engine().options.mediaId(owner) }
                if (SceneStore.items.value.none { it.mediaId == id && it.gifApproved && it.isGif })
                    return@withContext null
                clip(ByteBuffer.wrap(db.folder.media(id).readBytes()))
            } catch (_: Exception) {
                null
            }
        }

    fun exists(c: Context, owner: String = "") =
        c.unlocked() && SoundFiles.valid(c.engine().options.mediaId(owner))

    fun approve(c: Context, id: String, on: Boolean) =
        synchronized(SceneStore) {
            val db = SceneStore.open(c)
            db.approve(id, on)
            SceneStore.items.value = db.items
            c.engine().options.syncApproval(db.items, clearLegacyKeys = db.migrationComplete)
            changes.value++
        }

    fun delete(c: Context, id: String) =
        synchronized(SceneStore) {
            val db = SceneStore.open(c)
            db.delete(id) { c.engine().options.detach(id) }
            thumbs.remove(id)
            generation++
            SceneStore.items.value = db.items
            changes.value++
        }
}
