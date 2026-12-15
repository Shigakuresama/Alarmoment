package app.bridgealarm

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CreateRestoreCredentialRequest
import androidx.credentials.CreateRestoreCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetRestoreCredentialOption
import androidx.credentials.RestoreCredential
import androidx.credentials.exceptions.restorecredential.E2eeUnavailableException
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/**
 * One ordered queue per application. Provider calls never hold up alarm scheduling or group sync.
 */
internal class AndroidRestore(private val app: Context, private val access: SharingAccess) {
    private val manager by lazy { CredentialManager.create(app) }
    private val marker by lazy { File(app.noBackupFilesDir, "alarmoment-restore-v1") }
    private val work = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        CoroutineScope(Dispatchers.IO).launch {
            for (command in work) {
                try {
                    withTimeoutOrNull(35000) { command() }
                } catch (e: Exception) {
                    // A missing provider or an offline phone must leave ordinary sign-in available.
                    currentCoroutineContext().ensureActive()
                }
            }
        }
    }

    private suspend fun create(json: String): String {
        suspend fun attempt(cloud: Boolean) =
            manager.createCredential(app, CreateRestoreCredentialRequest(json, cloud))
                as CreateRestoreCredentialResponse
        val response =
            try {
                attempt(true)
            } catch (_: E2eeUnavailableException) {
                // Encrypted cloud backup unavailable. Preserve direct phone-to-phone transfer.
                attempt(false)
            }
        return response.responseJson
    }

    private suspend fun get(json: String): String {
        val request = GetCredentialRequest(listOf(GetRestoreCredentialOption(json)))
        val credential = manager.getCredential(app, request).credential as RestoreCredential
        return credential.authenticationResponseJson
    }

    fun protect(origin: String, uid: String, fresh: Boolean, issue: () -> String) {
        work.trySend {
            if (!access.allowed) return@trySend
            val account = digest("restore/$origin/$uid")
            if (!fresh && marker.exists() && marker.readText() == account) return@trySend
            // Until a new backup is confirmed, do not recover an older account on this device.
            marker.writeText("active")
            val protocol = RestoreAccount(origin)
            if (!protocol.supported(create(protocol.create(uid)))) return@trySend
            if (access.allowed && protocol.written(get(protocol.write(issue()))) && access.allowed)
                marker.writeText(account)
        }
    }

    fun recover(origin: String, consume: (String) -> Unit) {
        work.trySend {
            // A local logout or an existing session must never trigger a silent login.
            if (!access.allowed || marker.exists()) return@trySend
            val protocol = RestoreAccount(origin)
            protocol.restored(get(protocol.read()))?.let(consume)
        }
    }

    fun clear() {
        work.trySend {
            marker.writeText("signed-out")
            val requests =
                listOf(
                    ClearCredentialStateRequest(),
                    ClearCredentialStateRequest(
                        ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL,
                    ),
                )
            for (request in requests) {
                try {
                    withTimeoutOrNull(5000) { manager.clearCredentialState(request) }
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                }
            }
        }
    }
}
