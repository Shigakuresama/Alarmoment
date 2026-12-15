package app.bridgealarm

import java.net.URI
import java.security.SecureRandom
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * Android's Restore Credentials largeBlob format. The only transferable application data is a
 * single-use value for this service. No normal session, password or calendar data goes here.
 */
internal class RestoreAccount(val origin: String) {
    init {
        require(endpoint(origin) == origin)
    }

    private val host = URI(origin).host
    private val random = SecureRandom()
    private val ticket = Regex("[A-Za-z0-9_-]{43}")

    private fun encode(bytes: ByteArray) =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun challenge() = encode(ByteArray(32).also(random::nextBytes))

    fun create(uid: String): String {
        // Use the opaque account ID for the user handle. No display name is needed for silent
        // restore.
        val handle = uid.toByteArray()
        require(handle.size in 1..64)
        val user =
            payload("id" to encode(handle), "name" to "Alarmoment", "displayName" to "Alarmoment")
        return payload(
                "rp" to payload("id" to host, "name" to "Alarmoment"),
                "user" to user,
                "challenge" to challenge(),
                "pubKeyCredParams" to JSONArray().put(payload("type" to "public-key", "alg" to -7)),
                "authenticatorSelection" to payload("userVerification" to "discouraged"),
                "extensions" to payload("largeBlob" to payload("support" to "preferred")),
            )
            .toString()
    }

    private fun request(operation: JSONObject) =
        payload(
                "challenge" to challenge(),
                "rpId" to host,
                "userVerification" to "discouraged",
                "extensions" to payload("largeBlob" to operation),
            )
            .toString()

    fun read() = request(payload("read" to true))

    fun write(transfer: String): String {
        require(ticket.matches(transfer))
        val record = payload("v" to 1, "origin" to origin, "transfer" to transfer)
        return request(payload("write" to encode(record.toString().toByteArray())))
    }

    private fun extension(response: String) =
        JSONObject(response).optJSONObject("clientExtensionResults")?.optJSONObject("largeBlob")

    fun supported(response: String) = extension(response)?.optBoolean("supported") == true

    fun written(response: String) = extension(response)?.optBoolean("written") == true

    fun restored(response: String): String? {
        val blob = extension(response)?.optString("blob") ?: return null
        if (blob.length !in 1..1024) return null
        val value =
            runCatching {
                JSONObject(String(Base64.getUrlDecoder().decode(blob), Charsets.UTF_8))
            }
                .getOrNull() ?: return null
        if (value.optInt("v") != 1 || value.optString("origin") != origin) return null
        return value.optString("transfer").takeIf(ticket::matches)
    }
}
