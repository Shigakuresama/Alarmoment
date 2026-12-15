package app.bridgealarm

import java.security.*
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

object Receipt {
    const val product = "bridge_alarm_pro"

    fun authentic(key: String, body: String, signature: String): Boolean = runCatching {
        val decode = Base64.getDecoder()
        val public =
            KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(decode.decode(key)))
        Signature.getInstance("SHA1withRSA").run {
            initVerify(public)
            update(body.toByteArray(Charsets.UTF_8))
            verify(decode.decode(signature))
        }
    }
        .getOrDefault(false)

    fun resolve(previous: Access, success: Boolean, purchased: Boolean, pending: Boolean) =
        when {
            !success -> previous
            purchased -> Access.VERIFIED
            pending -> Access.PENDING
            else -> Access.FREE
        }
}
