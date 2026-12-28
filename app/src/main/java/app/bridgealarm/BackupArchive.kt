package app.bridgealarm

import java.io.InputStream
import java.security.SecureRandom
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

internal data class RestoreSet(val alarms: List<Alarm>, val reminders: List<BubbleEntry>) {
    val size
        get() = alarms.size + reminders.size
}

internal data class RestoreReport(val alarms: Int, val reminders: Int)

internal fun Alarm.canExport() =
    manual &&
        !shared &&
        !soundTest &&
        (active || state == State.PAUSED) &&
        clock.matches(Regex("""(?:[01]\d|2[0-3]):[0-5]\d"""))

private val stable = Regex("""copy-[a-f0-9]{64}""")

internal fun archiveId(original: String) =
    if (stable.matches(original)) original else "copy-" + digest(original)

/** A valid backup written by a newer Alarmoment, not a wrong passphrase or a damaged file. */
internal class UnsupportedBackupVersionException :
    Exception(
        tr("Update Alarmoment to restore this backup", "Actualiza Alarmoment para restaurar esta copia"),
    )

/**
 * ALM1 = header, random salt, random GCM nonce and authenticated JSON. Never serialize credentials,
 * contact details, media, file paths or calendar/group objects.
 */
internal class OversizedBackup : IllegalArgumentException(
    tr("Backup too large. Reduce the number of alarms or reminders.",
        "Copia demasiado grande. Reduce la cantidad de alarmas o recordatorios."))

internal object BackupArchive {
    const val LIMIT = 120 * 1024
    private const val ROUNDS = 600_000
    private const val HEADER_SIZE = 4 + 16 + 12
    private val magic = "ALM1".toByteArray()
    private val random = SecureRandom()

    fun read(stream: InputStream): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            require(count > 0 && output.size() + count <= LIMIT)
            output.write(buffer, 0, count)
        }
        return output.toByteArray().also { validate(it) }
    }

    private fun validate(bytes: ByteArray) {
        require(bytes.size in 64..LIMIT && bytes.copyOfRange(0, 4).contentEquals(magic))
    }

    private fun cipher(mode: Int, passphrase: CharArray, header: ByteArray): Cipher {
        require(passphrase.size in 12..150)
        val spec = PBEKeySpec(passphrase, header.copyOfRange(4, 20), ROUNDS, 256)
        val key =
            try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(
                    mode,
                    SecretKeySpec(key, "AES"),
                    GCMParameterSpec(128, header.copyOfRange(20, HEADER_SIZE)),
                )
                updateAAD(header)
            }
        } finally {
            key.fill(0)
        }
    }

    internal fun encode(items: RestoreSet): ByteArray {
        val alarms = JSONArray()
        for (a in items.alarms.filter { it.canExport() }) {
            alarms.put(
                payload(
                    "id" to archiveId(a.id),
                    "title" to a.title,
                    "clock" to a.clock,
                    "leadSeconds" to a.leadSeconds,
                    "days" to if (a.repeats) a.days.takeIf { it in 1..127 } ?: 127 else 0,
                    "date" to if (a.repeats) 0 else a.scheduledDay,
                    "task" to a.task.name,
                    "phrase" to a.phrase,
                    "mode" to a.phraseMode.name,
                ).apply {
                    AfterActions.read(a.after).encode().takeIf { it.isNotEmpty() }?.let { put("after", it) }
                    // Other sounds stay on the phone, but a link works on any.
                    if (SpotifySound.links(a.sound).isNotEmpty()) put("sound", a.sound)
                    if (a.anchor != 0L || a.isHourly || a.ticks > 0 || a.endDay > 0) {
                        val bound = if (a.ticks > 0) -a.ticks.toLong() else a.endDay
                        put("r", listOf(a.anchor, a.hours.toLong(), bound, if (a.bypassQuiet) 1L else 0L)
                            .joinToString(".") { it.toString(36) })
                    }
                },
            )
        }
        val reminders = JSONArray()
        for (entry in items.reminders.filter { it.rule.valid }) reminders.put(
            BubbleCodec.encode(entry.rule).put("id", archiveId(entry.id)),
        )
        require(alarms.length() + reminders.length() > 0)
        return payload("v" to 1, "alarms" to alarms, "reminders" to reminders)
            .toString()
            .toByteArray()
            .also { if (it.size + HEADER_SIZE + 16 > LIMIT) throw OversizedBackup() }
    }

    fun lock(items: RestoreSet, passphrase: CharArray): ByteArray {
        val plain = encode(items)
        val header = magic + ByteArray(28).also(random::nextBytes)
        return try {
            header + cipher(Cipher.ENCRYPT_MODE, passphrase, header).doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun unlock(
        data: ByteArray,
        passphrase: CharArray,
        now: Long = System.currentTimeMillis(),
    ): RestoreSet {
        validate(data)
        val header = data.copyOfRange(0, HEADER_SIZE)
        val plain =
            cipher(Cipher.DECRYPT_MODE, passphrase, header)
                .doFinal(data, HEADER_SIZE, data.size - HEADER_SIZE)
        return try {
            decode(plain, now)
        } finally {
            plain.fill(0)
        }
    }

    internal fun decode(data: ByteArray, now: Long): RestoreSet {
        require(data.size <= LIMIT)
        val root = JSONObject(String(data, Charsets.UTF_8))
        val version = root.getInt("v")
        if (version > 1) throw UnsupportedBackupVersionException()
        require(version == 1)
        val alarms =
            root.items("alarms") { row ->
                val id = row.getString("id")
                val title = row.getString("title")
                val clock = row.getString("clock")
                val days = row.getInt("days")
                val date = row.getLong("date")
                val advance = if (row.has("leadSeconds")) row.getLong("leadSeconds") else 0L
                require(advance in 0L..MAX_ADVANCE_SECONDS.toLong())
                require(stable.matches(id) && validText(title, 120))
                require(clock.length == 5 && LocalTime.parse(clock).toString() == clock)
                require(
                    days in 0..127 &&
                        (date == 0L ||
                            (days == 0 && date in 1..LocalDate.of(9999, 12, 31).toEpochDay())),
                )
                val phrase = row.getString("phrase").also { require(validText(it, 100)) }
                val task =
                    row.getString("task").let { name ->
                        Task.entries.firstOrNull { it.name == name }
                            ?: throw UnsupportedBackupVersionException()
                    }
                require(task.allowedWithStrictLock || !row.optBoolean("strictAccountability"))
                val after = row.opt("after") as? String ?: ""
                val spotify =
                    (row.opt("sound") as? String)
                        ?.let { SpotifySound.links(it).takeIf(List<String>::isNotEmpty)?.joinToString(" ") }
                val parts = row.optString("r", "0.0.0.0").split(".").map { it.toLong(36) }
                require(parts.size == 4 && parts[0] in 0L..253402300799999L &&
                    parts[1] in 0..Int.MAX_VALUE.toLong() && parts[2] in -2147483647L..2932896L &&
                    parts[3] in 0..1 && (!row.has("r") || days > 0 && parts[0] > 0))
                Alarm(
                    id,
                    title,
                    datedOrNext(days, clock, date, now + advance * 1000L, ZoneId.systemDefault()),
                    task,
                    leadSeconds = advance.toInt(),
                    anchor = parts[0],
                    hours = parts[1].toInt(),
                    ticks = (-parts[2]).coerceAtLeast(0).toInt(),
                    endDay = parts[2].coerceAtLeast(0),
                    bypassQuiet = parts[3] == 1L,
                    daily = days > 0,
                    days = days,
                    clock = clock,
                    scheduledDay = date,
                    state = State.PAUSED,
                    sound = spotify ?: spotifyAfter(after).orEmpty(),
                    after = AfterActions.read(after).encode(),
                    phraseMode = ManualPhrase.valueOf(row.getString("mode")),
                    phrase = phrase,
                )
            }
        val reminders =
            root.items("reminders") { row ->
                val id = row.getString("id").also { require(stable.matches(it)) }
                BubbleEntry(id, BubbleCodec.decode(row))
            }
        require(alarms.map { it.id }.distinct().size == alarms.size)
        require(reminders.map { it.id }.distinct().size == reminders.size)
        return RestoreSet(alarms, reminders).also { require(it.size > 0) }
    }
}
