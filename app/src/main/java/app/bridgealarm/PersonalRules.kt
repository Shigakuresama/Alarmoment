package app.bridgealarm

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.text.Normalizer

/** Only presentation metadata belongs here. Changing a category never reconnects a calendar. */
@Entity
data class Category(@PrimaryKey val id: String, val name: String, val tone: Int, val glyph: String)

@Entity data class CategoryLink(@PrimaryKey val source: String, val category: String)

enum class ManualPhrase {
    SMART,
    FIXED,
    PRIVATE;

    fun resolve(
        title: String,
        fixed: String,
        previous: Alarm?,
        model: TitleGenerator,
        spanish: Boolean,
    ): String? {
        val neutral = if (spanish) "Estoy listo para hoy" else "I am ready for today"
        if (this == FIXED) {
            val text = TypedPhrase.text(fixed)
            return text.takeIf { validText(it, 60) || (it == previous?.phrase && it.isNotBlank()) }
        }
        // Changing a time, sound, system language or model must not silently change the answer.
        if (
            previous?.phraseMode == this &&
                (this == PRIVATE || title.trim() == previous.title) &&
                previous.phrase.isNotBlank()
        )
            return previous.phrase
        if (this == PRIVATE || title.isBlank()) return neutral
        return runCatching { model.generate(title.trim(), spanish) }
            .getOrNull()
            ?.trim()
            ?.takeIf { validText(it, 60) } ?: neutral
    }
}

private val visible = Regex("""[\p{L}\p{N}\p{S}\p{P}]""")
private val unsafeLine = Regex("""[\p{Cc}\p{Zl}\p{Zp}\u202A-\u202E\u2066-\u2069]""")

fun validText(value: String, limit: Int) =
    value.length in 1..limit &&
        visible.containsMatchIn(value) &&
        !unsafeLine.containsMatchIn(value) &&
        value.firstOrNull()?.isLowSurrogate() != true &&
        value.lastOrNull()?.isHighSurrogate() != true

/**
 * Null accepts the new name and both Beta 10 prefixes. A blank custom prefix can never mean
 * match-all.
 */
object PrefixRule {
    val defaults = listOf("Alarmoment", "Alarma Reto", "Bridge Alarm")

    fun normalize(value: String): String = Normalizer.normalize(value.trim(), Normalizer.Form.NFC)

    fun valid(value: String?) = value == null || validText(normalize(value), 40)

    private val wordEnd = Regex("""[\p{L}\p{N}\p{M}]$""")

    private fun delimiter(c: Char) = c.isWhitespace() || c in ":.,-–—"

    private fun match(text: String, custom: String?): String? {
        val keys = if (custom == null) defaults else listOf(normalize(custom))
        return keys.firstOrNull { key ->
            validText(key, 40) &&
                text.startsWith(key, ignoreCase = true) &&
                (text.length == key.length ||
                    !wordEnd.containsMatchIn(key) ||
                    delimiter(text[key.length]))
        }
    }

    fun matches(title: String, custom: String?) = match(normalize(title), custom) != null

    fun content(title: String, custom: String?): String {
        val text = normalize(title)
        val key = match(text, custom) ?: return title
        return text.drop(key.length).dropWhile(::delimiter)
    }
}

fun Source.acceptsTitle(title: String) = Rules.accepts(mode, title, prefix)

fun Source.promptTitle(title: String) =
    if (mode == Mode.PREFIX) PrefixRule.content(title, prefix) else title

fun Source.prefixLabel() = prefixLabel(prefix)

private fun prefixLabel(prefix: String?) =
    prefix ?: tr("Alarmoment or Alarma Reto", "Alarmoment o Alarma Reto")

/** Which events ring, in words: "Prefix" says little outside the editor where it is chosen. */
internal fun ruleLabel(mode: Mode, prefix: String?) =
    when (mode) {
        Mode.TIMED -> tr("All timed events", "Todos los eventos con hora")
        Mode.PREFIX ->
            tr("Only titles starting with ", "Solo títulos que empiezan por ") + prefixLabel(prefix)
        Mode.SELECT -> tr("Only the events you pick", "Solo los eventos que elijas")
    }

internal fun Source.ruleLabel() = ruleLabel(mode, prefix)
