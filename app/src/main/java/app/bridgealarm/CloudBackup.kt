package app.bridgealarm

import java.util.Base64
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject

internal data class CloudCopy(val revision: String, val saved: Long) {
    val exists
        get() = revision.isNotEmpty()
}

internal class CloudBackup(private val service: GroupService, private val owner: String) {
    private suspend fun send(request: JSONObject): JSONObject =
        suspendCancellableCoroutine { pending ->
            service.backupRequest(owner, request) { reply ->
                if (pending.isActive) {
                    if (reply != null) pending.resume(reply)
                    else pending.resumeWithException(RemoteError(service.state.value.issue))
                }
            }
        }

    private fun JSONObject.info() = CloudCopy(getString("revision"), getLong("saved"))

    suspend fun status() = send(payload("action" to "backupInfo")).info()

    suspend fun write(previous: CloudCopy, data: ByteArray): CloudCopy =
        send(
                payload(
                    "action" to "saveBackup",
                    "revision" to previous.revision,
                    "data" to Base64.getEncoder().encodeToString(data),
                    "confirm" to true,
                ),
            )
            .info()

    suspend fun read(previous: CloudCopy): ByteArray {
        val reply = send(payload("action" to "readBackup", "revision" to previous.revision))
        require(reply.info() == previous)
        val encoded = reply.getString("data")
        require(encoded.length <= 163840)
        return BackupArchive.read(Base64.getDecoder().decode(encoded).inputStream())
    }

    suspend fun delete(previous: CloudCopy): CloudCopy =
        send(
                payload(
                    "action" to "deleteBackup",
                    "revision" to previous.revision,
                    "confirm" to true,
                ),
            )
            .info()
}
