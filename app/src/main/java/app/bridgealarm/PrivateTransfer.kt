package app.bridgealarm

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.DialogProperties
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** What one person shares with another through their own messaging apps. */
internal data class PrivateEnvelope(
    val kind: String,
    val senderHandle: String,
    val displayName: String,
    val message: String,
    val avatarArt: String = "",
    val createdAt: Long,
)

/**
 * Encrypts notes and profile cards on this phone. The result travels through the person's own
 * apps; Alarmoment's server never sees or stores it.
 */
internal object PrivateTransfer {
    const val PREFIX = "AMPRIV1:"
    const val SALT_BYTES = 16
    const val IV_BYTES = 12
    const val TAG_BITS = 128
    const val KEY_BITS = 256
    const val ITERATIONS = 100_000
    const val MIN_PASSPHRASE = 6
    const val MESSAGE_MAX = 500
    const val HANDLE_MAX = 32
    val KINDS = setOf("note", "profile")
    private const val ENCODED_MAX = 8192
    private val handlePattern = Regex("[A-Za-z][A-Za-z0-9_]{2,31}")
    private val random = SecureRandom()

    fun passphraseOk(passphrase: String) = passphrase.trim().length >= MIN_PASSPHRASE

    /** Keeps line breaks, removes other control characters, trims the ends. */
    fun normalizeMessage(raw: String): String =
        buildString(raw.length) {
                for (c in raw.replace("\r\n", "\n").replace('\r', '\n')) {
                    when {
                        c == '\n' -> append(c)
                        c == '\t' -> append(' ')
                        Character.isISOControl(c) -> {}
                        c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' -> {}
                        else -> append(c)
                    }
                }
            }
            .trim()

    private fun valid(e: PrivateEnvelope) =
        e.kind in KINDS &&
            e.senderHandle.length <= HANDLE_MAX &&
            handlePattern.matches(e.senderHandle) &&
            e.displayName.length <= DISPLAY_NAME_MAX &&
            e.displayName == sanitizeDisplayName(e.displayName) &&
            e.message.length <= MESSAGE_MAX &&
            e.message == normalizeMessage(e.message) &&
            (e.avatarArt.isEmpty() || avatarArt(e.avatarArt) != null) &&
            e.createdAt > 0L &&
            (e.kind == "profile" || e.message.isNotEmpty())

    private fun key(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.trim().toCharArray(), salt, ITERATIONS, KEY_BITS)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun json(e: PrivateEnvelope) =
        JSONObject()
            .put("v", 1)
            .put("kind", e.kind)
            .put("from", e.senderHandle)
            .put("name", e.displayName)
            .put("msg", e.message)
            .put("art", e.avatarArt)
            .put("at", e.createdAt)
            .toString()

    /** Encrypt raw bytes. Kept separate so tests can seal malformed content. */
    internal fun seal(plain: ByteArray, passphrase: String): String {
        require(passphrase.isNotBlank() && passphraseOk(passphrase)) {
            "Passphrase needs at least $MIN_PASSPHRASE characters"
        }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(passphrase, salt), GCMParameterSpec(TAG_BITS, iv))
        val sealed = cipher.doFinal(plain)
        val out = ByteArray(salt.size + iv.size + sealed.size)
        System.arraycopy(salt, 0, out, 0, salt.size)
        System.arraycopy(iv, 0, out, salt.size, iv.size)
        System.arraycopy(sealed, 0, out, salt.size + iv.size, sealed.size)
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out)
    }

    fun encrypt(payload: PrivateEnvelope, passphrase: String): String {
        val clean =
            payload.copy(
                senderHandle = payload.senderHandle.trim().removePrefix("@"),
                displayName = sanitizeDisplayName(payload.displayName),
                message = normalizeMessage(payload.message),
            )
        require(clean.message.length <= MESSAGE_MAX) { "Message is too long" }
        require(valid(clean)) { "Invalid private envelope" }
        return seal(json(clean).toByteArray(Charsets.UTF_8), passphrase)
    }

    fun decrypt(encoded: String, passphrase: String): PrivateEnvelope? =
        try {
            val text = encoded.trim()
            if (!text.startsWith(PREFIX) || text.length > ENCODED_MAX || !passphraseOk(passphrase))
                null
            else {
                val bytes = Base64.getUrlDecoder().decode(text.substring(PREFIX.length))
                if (bytes.size < SALT_BYTES + IV_BYTES + TAG_BITS / 8 + 2) null
                else {
                    val salt = bytes.copyOfRange(0, SALT_BYTES)
                    val iv = bytes.copyOfRange(SALT_BYTES, SALT_BYTES + IV_BYTES)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(
                        Cipher.DECRYPT_MODE,
                        key(passphrase, salt),
                        GCMParameterSpec(TAG_BITS, iv),
                    )
                    val plain = cipher.doFinal(bytes, SALT_BYTES + IV_BYTES, bytes.size - SALT_BYTES - IV_BYTES)
                    parse(String(plain, Charsets.UTF_8))
                }
            }
        } catch (_: Exception) {
            null
        }

    private fun parse(text: String): PrivateEnvelope? {
        val root = JSONObject(text)
        if (root.optInt("v") != 1) return null
        val e =
            PrivateEnvelope(
                root.getString("kind"),
                root.getString("from"),
                root.optString("name"),
                root.optString("msg"),
                root.optString("art"),
                root.getLong("at"),
            )
        return e.takeIf(::valid)
    }

    fun sharePrivateEnvelope(context: Context, encoded: String, title: String) {
        val send =
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, encoded)
        val chooser = Intent.createChooser(send, title)
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {}
    }
}

internal fun privateTransferNote() =
    tr(
        "Encrypted on this phone and shared directly via your own apps. Never sent to or stored in Alarmoment’s database.",
        "Se cifra en este teléfono y se comparte por tus propias apps. Nunca se envía ni se guarda en la base de datos de Alarmoment.",
    )

@Composable
private fun SecretField(value: String, change: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value,
        { change(it.take(128)) },
        Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(tr("Shared secret", "Clave compartida")) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation =
            if (show) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton({ show = !show }) {
                Icon(
                    if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    if (show) tr("Hide secret", "Ocultar clave")
                    else tr("Show secret", "Mostrar clave"),
                )
            }
        },
        isError = value.isNotEmpty() && !PrivateTransfer.passphraseOk(value),
        supportingText = {
            Text(
                tr(
                    "At least 6 characters. Agree on it in person, not in the same chat.",
                    "Al menos 6 caracteres. Acuérdenla en persona, no en el mismo chat.",
                ),
            )
        },
    )
}

private fun copyText(context: Context, text: String) {
    context
        .getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText("Alarmoment", text))
}

@Composable
internal fun PrivateTransferDialog(
    a: MainActivity,
    myHandle: String,
    myProfile: AccountProfile,
    peerHandle: String = "",
    onImportPeerProfile: (handle: String, profile: AccountProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var sending by rememberSaveable { mutableStateOf(true) }
    var includeProfile by rememberSaveable { mutableStateOf(true) }
    var note by rememberSaveable { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var pasted by rememberSaveable { mutableStateOf("") }
    var encoded by remember { mutableStateOf("") }
    var opened by remember { mutableStateOf<PrivateEnvelope?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var inputRev by remember { mutableIntStateOf(0) }
    val hasProfile = myProfile.displayName.isNotBlank() || myProfile.avatarArt != null
    val includes = includeProfile && hasProfile
    val shareTitle = tr("Share privately", "Compartir en privado")
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.safeDrawingPadding().imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(tr("Private message / profile", "Mensaje o perfil privado")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Choices(listOf(true, false), sending, {
                    if (it) tr("Send", "Enviar") else tr("Receive", "Recibir")
                }) {
                    sending = it
                    inputRev++
                    failed = false
                    busy = false
                }
                if (sending) {
                    if (hasProfile) {
                        ToggleLine(
                            tr("Include my name and avatar", "Incluir mi nombre y avatar"),
                            includeProfile,
                            detail =
                                tr(
                                    "Your photo is never included.",
                                    "Tu foto nunca se incluye.",
                                ),
                        ) {
                            includeProfile = it
                            inputRev++
                            encoded = ""
                        }
                        if (includes) ProfileLine(myProfile.copy(photoPath = ""), myHandle)
                    } else
                        Hint(
                            tr(
                                "Add a display name or avatar in Account to send a profile card.",
                                "Añade un nombre o avatar en Cuenta para enviar una tarjeta de perfil.",
                            ),
                        )
                    OutlinedTextField(
                        note,
                        {
                            note = it.take(PrivateTransfer.MESSAGE_MAX)
                            inputRev++
                            encoded = ""
                        },
                        Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 5,
                        label = { Text(tr("Private note", "Nota privada")) },
                        supportingText = {
                            Text(
                                tr("Optional", "Opcional") +
                                    " · ${note.length}/${PrivateTransfer.MESSAGE_MAX}",
                            )
                        },
                    )
                    SecretField(secret) {
                        secret = it
                        inputRev++
                        encoded = ""
                    }
                    val ready =
                        !busy &&
                            PrivateTransfer.passphraseOk(secret) &&
                            (includes || PrivateTransfer.normalizeMessage(note).isNotEmpty())
                    MainButton(
                        {
                            busy = true
                            failed = false
                            val envelope =
                                PrivateEnvelope(
                                    if (includes) "profile" else "note",
                                    myHandle,
                                    if (includes) myProfile.displayName else "",
                                    note,
                                    if (includes) myProfile.avatarArt?.name.orEmpty() else "",
                                    System.currentTimeMillis(),
                                )
                            val passphrase = secret
                            val rev = inputRev
                            scope.launch {
                                val result =
                                    withContext(Dispatchers.Default) {
                                        runCatching {
                                                PrivateTransfer.encrypt(envelope, passphrase)
                                            }
                                            .getOrNull()
                                    }
                                if (rev != inputRev) return@launch
                                busy = false
                                if (result == null) failed = true
                                else {
                                    encoded = result
                                    copied = false
                                    PrivateTransfer.sharePrivateEnvelope(a, result, shareTitle)
                                }
                            }
                        },
                        Modifier.fillMaxWidth(),
                        enabled = ready,
                    ) {
                        Illustration(Artwork.PADLOCK, Modifier.size(24.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Encrypt & share", "Cifrar y compartir"))
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed)
                        Text(
                            tr("Couldn’t encrypt. Check the note.", "No se pudo cifrar. Revisa la nota."),
                            color = colors.error,
                        )
                    if (encoded.isNotEmpty()) {
                        Text(
                            encoded,
                            style = type.bodySmall,
                            maxLines = 3,
                            color = colors.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftButton({
                                copyText(a, encoded)
                                copied = true
                            }) {
                                Illustration(Artwork.COPY, Modifier.size(24.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (copied) tr("Copied", "Copiado")
                                    else tr("Copy", "Copiar"),
                                )
                            }
                            PlainButton({
                                PrivateTransfer.sharePrivateEnvelope(a, encoded, shareTitle)
                            }) {
                                Text(tr("Share again", "Compartir otra vez"))
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        pasted,
                        {
                            pasted = it.take(8192)
                            inputRev++
                            opened = null
                            failed = false
                        },
                        Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4,
                        label = { Text(tr("Paste the AMPRIV1 text", "Pega el texto AMPRIV1")) },
                    )
                    SecretField(secret) {
                        secret = it
                        inputRev++
                        opened = null
                        failed = false
                    }
                    MainButton(
                        {
                            busy = true
                            failed = false
                            saved = false
                            val text = pasted
                            val passphrase = secret
                            val rev = inputRev
                            scope.launch {
                                val result =
                                    withContext(Dispatchers.Default) {
                                        PrivateTransfer.decrypt(text, passphrase)
                                    }
                                if (rev != inputRev) return@launch
                                busy = false
                                opened = result
                                failed = result == null
                            }
                        },
                        Modifier.fillMaxWidth(),
                        enabled =
                            !busy &&
                                pasted.trim().startsWith(PrivateTransfer.PREFIX) &&
                                PrivateTransfer.passphraseOk(secret),
                    ) {
                        Illustration(Artwork.PADLOCK, Modifier.size(24.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Decrypt on this phone", "Descifrar en este teléfono"))
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed)
                        Text(
                            tr(
                                "Couldn’t open it. Check the shared secret and that the whole text was pasted.",
                                "No se pudo abrir. Revisa la clave compartida y que hayas pegado todo el texto.",
                            ),
                            color = colors.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    opened?.let { e ->
                        val card = AccountProfile(e.displayName, avatarArt(e.avatarArt))
                        Surface(color = colors.surfaceVariant, shape = Shell) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    ProfileAvatar(card, e.senderHandle, 48.dp)
                                    Column {
                                        WholeWords(
                                            e.displayName.ifBlank { "@" + e.senderHandle },
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        if (e.displayName.isNotBlank()) Hint("@" + e.senderHandle)
                                    }
                                }
                                if (e.message.isNotEmpty()) Text(e.message)
                                Hint(a.stamp(e.createdAt.wholeMinute()))
                            }
                        }
                        val matches =
                            peerHandle.isBlank() || peerHandle.equals(e.senderHandle, true)
                        if (!matches)
                            Hint(
                                tr(
                                    "This card says it’s from @${e.senderHandle}, not @$peerHandle.",
                                    "Esta tarjeta dice que es de @${e.senderHandle}, no de @$peerHandle.",
                                ),
                            )
                        if (
                            matches &&
                                e.kind == "profile" &&
                                !card.isEmpty &&
                                !e.senderHandle.equals(myHandle, true)
                        ) {
                            if (saved)
                                Text(
                                    tr("Saved on this phone", "Guardado en este teléfono"),
                                    color = colors.primary,
                                )
                            else
                                SoftButton(
                                    {
                                        onImportPeerProfile(e.senderHandle, card)
                                        saved = true
                                    },
                                    Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        tr(
                                            "Save your friend’s name and picture on this phone",
                                            "Guardar el nombre y la imagen de tu amigo en este teléfono",
                                        ),
                                    )
                                }
                        }
                    }
                }
                Hint(privateTransferNote())
            }
        },
        confirmButton = { PlainButton(onDismiss) { Text(tr("Close", "Cerrar")) } },
    )
}
