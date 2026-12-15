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

    fun label() =
        when (this) {
            SMART -> tr("Smart phrase", "Frase inteligente")
            FIXED -> tr("Fixed phrase", "Frase fija")
            PRIVATE -> tr("Private", "Privada")
        }

    fun resolve(
        title: String,
        fixed: String,
        previous: Alarm?,
        model: TitleGenerator,
        spanish: Boolean,
    ): String? {
        val neutral = if (spanish) "Estoy listo para hoy" else "I am ready for today"
        if (this == FIXED) {
            val text = fixed.trim()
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

/** Null means the original two-language rule. A blank custom prefix can never mean match-all. */
object PrefixRule {
    val defaults = listOf("Bridge Alarm", "Alarma Reto")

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

fun Source.prefixLabel() = prefix ?: tr("Bridge Alarm or Alarma Reto", "Bridge Alarm o Alarma Reto")

data class RuleImpact(
    val additions: List<Occurrence>,
    val removals: List<Occurrence>,
    val total: Int,
)

fun ruleImpact(
    candidate: Source,
    report: CalendarReport,
    alarms: List<Alarm>,
    now: Long,
): RuleImpact {
    val current = alarms.filter { it.source == candidate.id }.associateBy { it.eventKey() }
    val add = mutableListOf<Occurrence>()
    val remove = mutableListOf<Occurrence>()
    var count = 0
    for (event in report.upcoming) {
        if (
            event.excluded ||
                event.cancelled ||
                event.missing ||
                event.allDay ||
                event.declined ||
                event.start <= now
        )
            continue
        val old = current[event.eventKey()]
        val was = old?.active == true
        val keep =
            when {
                old?.state == State.RINGING ||
                    old?.state == State.DONE && old.start == event.start -> false
                old?.custom == true ||
                    (old != null && old.start == event.start && old.snoozes > 0 && was) -> was
                else -> candidate.acceptsTitle(event.title)
            }
        if (keep) count++
        if (keep && !was) add.add(event)
        if (!keep && was) remove.add(event)
    }
    return RuleImpact(add, remove, count)
}
