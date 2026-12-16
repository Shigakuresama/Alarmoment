package app.bridgealarm

import java.text.Normalizer

/** Make copied text reproducible on the keyboard without changing visible letters or spacing. */
internal object TypedPhrase {
    // Remove common paste markers. Keep ZWJ/ZWNJ, emoji modifiers and combining accents.
    private val markers = Regex("""[\u00AD\u061C\u200B\u200E\u200F\u2060\uFEFF]""")
    private val spaces = Regex("""[\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]""")

    // First-difference highlighting operates on individual clusters, including internal spaces.
    fun cluster(raw: String): String {
        val text = spaces.replace(markers.replace(raw, ""), " ")
        return Normalizer.normalize(text, Normalizer.Form.NFC)
    }

    fun text(raw: String) = cluster(raw).trim()

    fun custom(raw: String) = text(raw).takeIf { validText(it, 60) }

    // A database from an older beta can contain an all-invisible or multiline answer.
    // Do not edit the alarm or impose the new editor's length limit on older valid answers.
    fun prompt(raw: String): String =
        text(raw).takeIf { validText(it, Int.MAX_VALUE) } ?: tr("I am awake", "Estoy despierto")
}
