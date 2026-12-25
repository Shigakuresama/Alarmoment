package app.bridgealarm

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.edit
import java.io.*
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow

data class Sound(val id: String, val name: String, val seconds: Int, val raw: Int = 0) {
    val imported
        get() = SoundFiles.valid(id)

    val length
        get() =
            when {
                SpotifySound.owns(id) -> SpotifySound.kind(id)
                seconds < 60 -> "$seconds s"
                else -> "%d:%02d".format(seconds / 60, seconds % 60)
            }

    /** Every Spotify sound has the same name, so say what it plays. */
    val title
        get() = if (SpotifySound.owns(id)) "$name · $length" else name
}

/** A sound that is gone rings as the first one, Sunrise. */
internal fun List<Sound>.named(id: String): Sound =
    if (SpotifySound.links(id).isNotEmpty()) Sound(id, "Spotify", 0)
    else find { it.id == id } ?: first()

const val DEFAULT_SOUND = "sunrise"

fun builtInSounds() =
    listOf(
        Sound(DEFAULT_SOUND, tr("Sunrise", "Amanecer"), 4, R.raw.chime),
        Sound("harbor", tr("Harbor bells", "Campanas del puerto"), 10, R.raw.harbor),
        Sound("terrace", tr("Terrace marimba", "Marimba en la terraza"), 8, R.raw.terrace),
        Sound("treetops", tr("Treetops", "Aves al alba"), 12, R.raw.treetops),
        Sound("tide", tr("Low tide", "Marea baja"), 12, R.raw.tide),
        Sound("afterglow", tr("Afterglow", "Luz del atardecer"), 10, R.raw.afterglow),
        Sound("rain", tr("Rain garden", "Lluvia en el jardín"), 12, R.raw.rain),
        Sound("beacon", tr("Beacon", "Señal"), 4, R.raw.beacon),
    )

class ImportTooLarge : IOException()

class UnsupportedSound : IOException()

object SoundFiles {
    const val LIMIT = 25L * 1024 * 1024
    private val key = Regex("[a-f0-9]{64}")

    fun valid(id: String) = key.matches(id)

    fun display(name: String?): String =
        name
            .orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .substringBeforeLast('.')
            .replace(Regex("[\\p{C}]+"), " ")
            .trim()
            .take(60)
            .trim()
            .ifBlank { tr("My sound", "Mi sonido") }

    // Bound the stream itself. Size and extension supplied by document providers are untrusted.
    fun copy(
        input: InputStream,
        dest: OutputStream,
        limit: Long = LIMIT,
        beforeWrite: (Long) -> Unit = {},
    ): String {
        val sha = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        var bytes = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (n == 0) throw UnsupportedSound()
            bytes += n
            if (bytes > limit) throw ImportTooLarge()
            beforeWrite(bytes)
            dest.write(buf, 0, n)
            sha.update(buf, 0, n)
        }
        if (bytes == 0L) throw UnsupportedSound()
        return sha.digest().joinToString("") { "%02x".format(it) }
    }
}

sealed interface ImportResult {
    data class Added(val sound: Sound) : ImportResult

    data class Failed(val reason: String) : ImportResult
}

// Imported tracks are small, validated, immutable files. They do not depend on
// a media-store index, a retained URI grant, cloud availability or first unlock.
class SoundLibrary(private val device: Context) {
    private val folder
        get() = File(device.filesDir, "tones")

    private val index = device.getSharedPreferences("toneIndex", Context.MODE_PRIVATE)
    val revision = MutableStateFlow(0)

    fun custom(): List<Sound> =
        index.all.keys
            .asSequence()
            .filter(SoundFiles::valid)
            .mapNotNull { id ->
                val name = index.getString(id, null) ?: return@mapNotNull null
                Sound(id, name, index.getInt("length:$id", 0))
            }
            .sortedBy { it.name.lowercase() }
            .toList()

    var defaultId: String
        get() = index.getString("default", DEFAULT_SOUND) ?: DEFAULT_SOUND
        set(value) {
            index.edit { putString("default", value) }
            revision.value++
        }

    fun available() = builtInSounds() + custom()

    fun sound(id: String): Sound = available().named(id)

    /** What rings when Spotify does not. */
    fun backup(): Sound = sound(defaultId.takeUnless(SpotifySound::owns) ?: DEFAULT_SOUND)

    fun file(id: String): File? = if (SoundFiles.valid(id)) File(folder, id) else null

    private fun validate(file: File): Int {
        val extractor = MediaExtractor()
        try {
            FileInputStream(file).use { extractor.setDataSource(it.fd) }
            val tracks =
                (0 until extractor.trackCount).map {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty()
                }
            if (tracks.none { it.startsWith("audio/") } || tracks.any { it.startsWith("video/") })
                throw UnsupportedSound()
        } finally {
            extractor.release()
        }
        val probe = MediaPlayer()
        try {
            FileInputStream(file).use { probe.setDataSource(it.fd) }
            probe.prepare()
            val duration = probe.duration
            if (duration !in 500..900_000) throw UnsupportedSound()
            return (duration + 999) / 1000
        } finally {
            probe.release()
        }
    }

    // The caller must know whether the write reached disk before removing any audio files.
    @android.annotation.SuppressLint("UseKtx")
    @Synchronized
    fun importAudio(uri: Uri): ImportResult =
        try {
            require(uri.scheme == "content")
            val resolver = device.contentResolver
            val name =
                SoundFiles.display(
                    runCatching {
                        resolver
                            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use {
                                if (it.moveToFirst()) it.getString(0) else null
                            }
                    }
                        .getOrNull(),
                )
            check(folder.isDirectory || folder.mkdirs())
            folder.listFiles()?.filter { it.extension == "part" }?.forEach { it.delete() }
            val available = android.os.StatFs(folder.path).availableBytes
            reserve(available)
            val temp = File.createTempFile("incoming-", ".part", folder)
            try {
                val key =
                    (resolver.openInputStream(uri) ?: throw IOException()).use { source ->
                        FileOutputStream(temp).use { sink ->
                            SoundFiles.copy(source, sink) { reserve(available, it) }
                                .also { sink.fd.sync() }
                        }
                    }
                val seconds = validate(temp)
                val dest = checkNotNull(file(key))
                val pretty = index.getString(key, null) ?: name
                val other = custom().filterNot { it.id == key }
                LibraryQuota.AUDIO.check(other.map { file(it.id)!!.length() }, temp.length())
                reserve(android.os.StatFs(folder.path).availableBytes, 65536)
                check(temp.renameTo(dest))
                check(index.edit().putString(key, pretty).putInt("length:$key", seconds).commit())
                revision.value++
                ImportResult.Added(Sound(key, pretty, seconds))
            } finally {
                temp.delete()
            }
        } catch (_: StorageLow) {
            ImportResult.Failed(storageMessage())
        } catch (_: LibraryFull) {
            ImportResult.Failed(
                tr(
                    "My sounds is full (30 tracks or 150 MB). Remove a sound first.",
                    "Mis sonidos está lleno (30 pistas o 150 MB). Elimina un sonido.",
                ),
            )
        } catch (_: ImportTooLarge) {
            ImportResult.Failed(
                tr("Choose a file up to 25 MB.", "Elige un archivo de hasta 25 MB."),
            )
        } catch (_: Exception) {
            ImportResult.Failed(
                tr(
                    "Could not play this file. Choose audio between 0.5 seconds and 15 minutes.",
                    "No se pudo reproducir. Elige un audio de 0,5 segundos a 15 minutos.",
                ),
            )
        }

    // The caller must know whether the write reached disk before removing any audio files.
    @android.annotation.SuppressLint("UseKtx")
    @Synchronized
    fun remove(id: String) {
        val f = file(id) ?: return
        if (defaultId == id) defaultId = DEFAULT_SOUND
        check(!f.exists() || f.delete())
        check(index.edit().remove(id).remove("length:$id").commit())
        revision.value++
    }
}
