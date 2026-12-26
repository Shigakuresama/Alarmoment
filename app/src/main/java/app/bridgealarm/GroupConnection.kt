package app.bridgealarm

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

internal const val GROUP_TERMS = "2026-12-15-adults"

// The origin comes from the build. A device cannot switch an existing session to a new host.
internal fun endpoint(value: String): String? {
    val clean = value.trim().removeSuffix("/")
    if (clean.length > 240) return null
    val uri = runCatching { URI(clean) }.getOrNull() ?: return null
    val host = uri.host ?: return null
    if (clean != "https://$host" || !host.matches(Regex("([a-z0-9-]+[.])+[a-z]{2,63}"))) return null
    if (host.endsWith(".local") || host.endsWith(".localhost")) return null
    return clean
}

internal fun pinned(server: String) =
    server == BuildConfig.SHARING_ORIGIN && endpoint(server) == server

internal data class ServiceHealth(val google: Boolean) {
    companion object {
        fun read(value: JSONObject): ServiceHealth {
            if (
                !value.optBoolean("ok") ||
                    value.optInt("protocol") != 1 ||
                    value.optString("terms") != GROUP_TERMS
            )
                throw RemoteError("upgrade")
            return ServiceHealth(value.getBoolean("google"))
        }
    }
}

internal fun clockAgrees(server: Long, phone: Long) = server in (phone - 120000L)..(phone + 120000L)

internal class RemoteError(val kind: String) : IOException()

/** A server error is retried later. The AI features also say why they can't answer. */
internal fun serviceFailure(body: String): IOException {
    val kind = runCatching { JSONObject(body).optString("error") }.getOrDefault("")
    return if (kind.startsWith("ai_")) RemoteError(kind) else IOException()
}

internal open class GroupConnection(
    private val server: String,
    private val access: SharingAccess,
    private val wait: Int = 15000,
) {
    /** Whether this is the service of this build. An account of an earlier one is never moved. */
    open val pinned
        get() = pinned(server)

    fun check() = ServiceHealth.read(exchange("/health", null, null))

    open fun send(body: JSONObject, token: String? = null) = exchange("/v1", body, token)

    private fun exchange(path: String, body: JSONObject?, token: String?): JSONObject {
        if (!access.allowed) throw RemoteError("personal")
        if (!pinned(server)) throw RemoteError("previous_server")
        val connection = URI(server + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 4500
            connection.readTimeout = wait
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.requestMethod = "POST"
                connection.setRequestProperty("Content-Type", "application/json")
                if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
                val bytes = body.toString().toByteArray()
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            if (status >= 500)
                throw serviceFailure(
                    runCatching { connection.errorStream.bufferedReader().readText() }
                        .getOrDefault(""),
                )
            if (status in 300..399) throw RemoteError("redirect")
            val stream =
                (if (status == 200) connection.inputStream else connection.errorStream)
                    ?: throw IOException()
            val text =
                stream.bufferedReader().use { reader ->
                    val chars = CharArray(8192)
                    val buf = StringBuilder()
                    while (true) {
                        val size = reader.read(chars)
                        if (size < 0) break
                        if (buf.length + size > 4 * 1024 * 1024) throw IOException()
                        buf.append(chars, 0, size)
                    }
                    buf.toString()
                }
            val result = JSONObject(text)
            if (status != 200) throw RemoteError(result.optString("error", "server"))
            return result
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * Only accessed by GroupService's serial worker while credential storage is unlocked. Session
 * secrets, cached membership and local calendar filters never enter the alarm database.
 */
// The boolean result of commit is required for recovery. The KTX edit helper returns Unit.
@android.annotation.SuppressLint("UseKtx")
internal class SessionVault(context: Context) {
    private val prefs = context.getSharedPreferences("bridge_membership", Context.MODE_PRIVATE)
    private val alias = "bridge.membership.v1"
    private val key: SecretKey by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)
            ?: KeyGenerator.getInstance("AES", "AndroidKeyStore")
                .apply {
                    init(
                        KeyGenParameterSpec.Builder(
                                alias,
                                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                            )
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setKeySize(256)
                            .build(),
                    )
                }
                .generateKey()
    }

    fun exists() = prefs.contains("state")

    fun load(): JSONObject? {
        val encoded = prefs.getString("state", null) ?: return null
        val packet = Base64.decode(encoded, Base64.NO_WRAP)
        require(packet.size > 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, packet, 0, 12))
        return JSONObject(String(cipher.doFinal(packet, 12, packet.size - 12), Charsets.UTF_8))
    }

    fun store(data: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val packet = cipher.iv + cipher.doFinal(data.toString().toByteArray())
        check(
            prefs
                .edit()
                .putString("state", Base64.encodeToString(packet, Base64.NO_WRAP))
                .remove("ended")
                .commit(),
        )
    }

    /** The service ended the last sign-in, and nobody has put the message about it away. */
    val ended
        get() = prefs.getBoolean("ended", false)

    fun clear(ended: Boolean = false) {
        val empty = prefs.edit().clear()
        check((if (ended) empty.putBoolean("ended", true) else empty).commit())
    }
}
