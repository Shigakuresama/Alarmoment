package app.bridgealarm

import android.content.Context
import android.os.StatFs
import android.util.AtomicFile
import androidx.core.content.edit
import java.io.*
import java.security.MessageDigest
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal const val MB = 1024L * 1024
internal const val THUMB_EDGE = 320
internal const val CACHE_BYTES = 16 * 1024 * 1024

internal class StorageLow : IOException()

internal class LibraryFull : IOException()

internal fun reserve(free: Long, pending: Long = 0) {
    if (free - pending < 100 * MB) throw StorageLow()
}

internal enum class LibraryQuota(val count: Int, val bytes: Long) {
    MEDIA(50, 100 * MB),
    AUDIO(30, 150 * MB);

    fun check(sizes: List<Long>, added: Long) {
        if (sizes.size >= count || added > bytes - sizes.sum()) throw LibraryFull()
    }
}

internal fun storageMessage() =
    tr(
        "Free up space to keep at least 100 MB available.",
        "Libera espacio para dejar al menos 100 MB disponibles.",
    )

internal data class MediaItem(
    val mediaId: String,
    val isGif: Boolean,
    val bytes: Long,
    val createdAt: Long,
    val gifApproved: Boolean = false,
)

internal fun mediaHash(bytes: ByteArray) =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

internal fun File.media(id: String) = File(this, "$id.media")

internal fun File.thumb(id: String) = File(this, "$id.thumb.jpg")

internal class MediaLibrary(
    val folder: File,
    private val free: () -> Long,
    private val thumbnail: (ByteArray) -> ByteArray,
    private val save: (List<MediaItem>, Boolean) -> Unit,
    initial: List<MediaItem>,
    private var migrated: Boolean,
) {
    var items = initial
        private set

    val migrationComplete
        get() = migrated

    private fun commit(next: List<MediaItem>, complete: Boolean = migrated) {
        save(next, complete)
        items = next
        migrated = complete
    }

    fun sweep() {
        val known = items.map { it.mediaId }.toSet()
        folder.listFiles()?.forEach {
            if (
                it.extension in listOf("part", "tmp") ||
                    (it.name.endsWith(".media") || it.name.endsWith(".thumb.jpg")) &&
                        it.name.substringBefore('.') !in known
            )
                it.delete()
        }
    }

    private fun write(file: File, data: ByteArray) {
        val temp = File.createTempFile("incoming-", ".part", folder)
        try {
            temp.outputStream().use {
                it.write(data)
                it.fd.sync()
            }
            check(temp.renameTo(file))
        } finally {
            temp.delete()
        }
    }

    fun add(
        data: ByteArray,
        gif: Boolean,
        approved: Boolean = false,
        enforceLimits: Boolean = true,
    ): MediaItem {
        val id = mediaHash(data)
        val old = items.find { it.mediaId == id }
        if (old != null && folder.media(id).exists() && folder.thumb(id).exists()) return old
        if (enforceLimits) reserve(free(), data.size.toLong())
        val preview = thumbnail(data)
        val total = data.size.toLong() + preview.size
        if (old == null && enforceLimits) LibraryQuota.MEDIA.check(items.map { it.bytes }, total)
        if (enforceLimits) reserve(free(), total + 65536)
        val entry = old ?: MediaItem(id, gif, total, System.currentTimeMillis(), gif && approved)
        write(folder.media(id), data)
        write(folder.thumb(id), preview)
        if (old == null) {
            try {
                if (enforceLimits) reserve(free(), 65536)
                commit(items + entry)
            } catch (e: StorageLow) {
                sweep()
                throw e
            }
        }
        return entry
    }

    fun approve(id: String, on: Boolean) {
        commit(items.map { if (it.mediaId == id && it.isGif) it.copy(gifApproved = on) else it })
    }

    /** GIFs saved before [time] were held still by default, not because anyone asked for it. */
    fun playOlderThan(time: Long) {
        if (items.any { it.isGif && !it.gifApproved && it.createdAt < time })
            commit(
                items.map { if (it.isGif && it.createdAt < time) it.copy(gifApproved = true) else it },
            )
    }

    fun delete(id: String, detach: () -> Unit) {
        if (items.none { it.mediaId == id }) return
        detach()
        commit(items.filterNot { it.mediaId == id })
        sweep()
    }

    // Leave all inputs intact until both stores are durable. Replay can only reduce consent.
    // Migrate per file without applying new-import quotas so one damaged or over-quota file
    // never blocks the rest of the library.
    fun migrate(
        unlocked: Boolean,
        owners: List<String>,
        approval: (String) -> String?,
        link: (Map<String, String>) -> Unit,
    ): Boolean {
        if (!unlocked) return false
        val root = folder.parentFile!!
        val paths = owners.associateBy {
            if (it.isEmpty()) "ring-scene.media" else "ring-scene-${digest(it)}.media"
        }
        val legacyName = Regex("ring-scene(?:-[a-f0-9]{64})?\\.media|ring-scene\\.jpg")
        // Android 9 AtomicFile leaves the last successful write in .bak on interruption.
        checkNotNull(root.listFiles())
            .filter { it.extension == "bak" && legacyName.matches(it.nameWithoutExtension) }
            .forEach {
                check(it.renameTo(File(root, it.nameWithoutExtension)))
            }
        val files =
            checkNotNull(root.listFiles()).filter {
                legacyName.matches(it.name)
            }
        if (!migrated) {
            val links = mutableMapOf<String, String>()
            val succeeded = mutableListOf<File>()
            val failed = mutableListOf<File>()
            for (file in files) {
                try {
                    val owner =
                        if (file.name == "ring-scene.jpg")
                            "".takeUnless { File(root, "ring-scene.media").exists() }
                        else paths[file.name]
                    val raw = file.readBytes()
                    val wrapped = raw.size > 40 && String(raw, 0, 4, Charsets.US_ASCII) == "AMG1"
                    val approved =
                        wrapped &&
                            owner != null &&
                            approval(owner) == String(raw, 4, 36, Charsets.US_ASCII)
                    val data =
                        if (wrapped) SceneGif(ByteArrayInputStream(raw, 40, raw.size - 40)).clean()
                        else raw
                    val entry = add(data, wrapped, approved, enforceLimits = false)
                    if (entry.gifApproved && !approved) approve(entry.mediaId, false)
                    if (owner != null) links[owner] = entry.mediaId
                    succeeded.add(file)
                } catch (_: Exception) {
                    failed.add(file)
                }
            }
            if (links.isNotEmpty()) link(links)
            val allDone = failed.isEmpty()
            commit(items, allDone)
            succeeded.forEach { it.delete() }
            return allDone
        }
        files.forEach { it.delete() }
        return true
    }
}

internal object SceneStore {
    // The day of 0.5.13. Up to 0.5.11 every GIF was held still, and nothing tells those apart from one
    // turned off in 0.5.12, which had been out for a day. A later one was turned off on purpose.
    // Files from before the library all count as old.
    private val PLAY_BY_DEFAULT = Instant.parse("2026-12-23T08:00:00Z").toEpochMilli()
    private const val OLD_CLIPS_PLAY = "oldClipsPlay"

    val items = MutableStateFlow<List<MediaItem>>(emptyList())
    private var library: MediaLibrary? = null

    fun folder(c: Context) = File(c.applicationContext.noBackupFilesDir, "scene-media")

    @Synchronized
    fun open(c: Context): MediaLibrary {
        check(c.unlocked())
        library?.let {
            return it
        }
        val dir = folder(c)
        check(dir.isDirectory || dir.mkdirs())
        val index = AtomicFile(File(dir, "media-index.json"))
        val json =
            try {
                JSONObject(index.openRead().bufferedReader().use { it.readText() })
            } catch (e: FileNotFoundException) {
                if (index.baseFile.exists()) throw e
                JSONObject()
            }
        val array = if (json.length() == 0) JSONArray() else json.getJSONArray("items")
        val initial =
            List(array.length()) { i ->
                val row = array.getJSONObject(i)
                MediaItem(
                    row.getString("mediaId").also { require(SoundFiles.valid(it)) },
                    row.getBoolean("isGif"),
                    row.getLong("bytes"),
                    row.getLong("createdAt"),
                    row.optBoolean("gifApproved"),
                )
            }
        val db =
            MediaLibrary(
                dir,
                { StatFs(dir.path).availableBytes },
                PersonalScene::thumbnail,
                { entries, done ->
                    val rows = JSONArray()
                    entries.forEach {
                        rows.put(
                            JSONObject()
                                .put("mediaId", it.mediaId)
                                .put("isGif", it.isGif)
                                .put("bytes", it.bytes)
                                .put("createdAt", it.createdAt)
                                .put("gifApproved", it.gifApproved),
                        )
                    }
                    val bytes =
                        JSONObject()
                            .put("items", rows)
                            .put("migrated", done)
                            .toString()
                            .toByteArray()
                    val stream = index.startWrite()
                    try {
                        stream.write(bytes)
                        stream.fd.sync()
                        index.finishWrite(stream)
                    } catch (t: Throwable) {
                        index.failWrite(stream)
                        throw t
                    }
                    check(index.readFully().contentEquals(bytes))
                },
                initial,
                json.optBoolean("migrated"),
            )
        db.sweep()
        val beforeItems = db.items
        val beforeMigrated = json.optBoolean("migrated")
        val e = c.engine()
        val complete =
            db.migrate(
                c.unlocked(),
                listOf("") + e.mediaCategories().map { it.id },
                e.options::approvedGif,
                e.options::linkMedia,
            )
        if (!e.prefs.getBoolean(OLD_CLIPS_PLAY, false)) {
            db.playOlderThan(if (beforeMigrated) PLAY_BY_DEFAULT else Long.MAX_VALUE)
            e.prefs.edit(commit = true) { putBoolean(OLD_CLIPS_PLAY, true) }
        }
        e.options.syncApproval(db.items, clearLegacyKeys = complete)
        items.value = db.items
        if (db.items != beforeItems || (!beforeMigrated && complete)) PersonalScene.notifyChanged()
        if (complete) library = db
        return db
    }
}
