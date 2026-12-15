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

internal const val LOCAL_BRIDGE = "http://127.0.0.1:8787"

internal fun endpoint(value: String, debug: Boolean = BuildConfig.DEBUG): String? {
    val clean = value.trim().removeSuffix("/")
    if (clean.length > 240 || clean.any { it.isWhitespace() || it == '\\' }) return null
    val uri = runCatching { URI(clean) }.getOrNull() ?: return null
    val host = uri.host ?: return null
    val secure = uri.scheme == "https"
    if (!secure && !(debug && uri.scheme == "http" && host == "127.0.0.1")) return null
    if (
        uri.rawUserInfo != null ||
            uri.rawQuery != null ||
            uri.rawFragment != null ||
            !uri.rawPath.isNullOrEmpty() ||
            uri.port !in -1..65535 ||
            uri.port == 0 ||
            clean.endsWith(':')
    )
        return null
    return clean
}

internal fun clockAgrees(server: Long, phone: Long) = server in (phone - 120000L)..(phone + 120000L)

internal class RemoteError(val kind: String) : IOException()

internal class GroupConnection(private val server: String) {
    init {
        require(endpoint(server) == server)
    }

    fun send(body: JSONObject, token: String? = null): JSONObject {
        val connection = URI("$server/v1").toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 4500
            connection.readTimeout = 8500
            connection.useCaches = false
            connection.doOutput = true
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/json")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            val bytes = body.toString().toByteArray()
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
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
            prefs.edit().putString("state", Base64.encodeToString(packet, Base64.NO_WRAP)).commit(),
        )
    }

    fun clear() {
        check(prefs.edit().clear().commit())
    }
}
