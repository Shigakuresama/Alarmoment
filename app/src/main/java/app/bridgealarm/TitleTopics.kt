package app.bridgealarm

import java.io.InputStream
import java.text.Normalizer
import java.util.Locale

// Never guess a topic from a person's name. Require whole words or phrases
// reviewed for that topic. The model still chooses the wording, not the subject.
internal object TitleWords {
    private const val MAX_TITLE = 160
    private val contacts = Regex("""(?i)\S*(?:@|://|www\.|\.[a-z]{2,}\b)\S*|\S*\d\S*""")

    // Not "building" or "security": their codes also have inspections and reviews.
    private const val LABELS =
        "access|alarm|confirmation|door|elevator|entrance|entry|garage|gate|invite|keypad|lobby|" +
            "lock|lockbox|locker|login|meet|meeting|parking|safe|verification|wi-?fi|zoom"

    private const val KEYS =
        "access|activation|api|backup|licen[cs]e|private|product|recovery|secret|security"

    // What names a code. It and the words after it never become the phrase to type.
    private val sensitiveSuffix =
        Regex(
            """(?i)\b(?:password|passcode|pin|meeting id|(?:$LABELS)[\s-]*codes?|""" +
                """c[oó]digo|clave|contrase[nñ]a)\b.*""",
        )

    // Anything that could be a code or password, except a dress code, a QR code, a code review
    // and code that someone writes. Reads folded text.
    private val secret =
        Regex(
            """(?<!\p{L})(?:pass(?:w(?:or)?d|code|phrase|key)s?|pwd?|pins?|nip|""" +
                """t?otps?|[2m]fa|token|cv[cv]|(?:seed|secret|recovery) phrase|""" +
                """frase (?:semilla|secreta|de recuperacion)|(?:$KEYS)[\s_-]*keys?|""" +
                """(?:meeting|room|zoom) id|(?:pass|key|wi-?fi)(?=\s*[:=])|""" +
                """(?:$LABELS)[\s_-]*codes?|comb(?:o|ination)s?|combinacion(?:es)?|""" +
                """codigos?|claves?|contrasenas?)(?!\p{L})|""" +
                """(?<!\b(?:dress|qr|write|learn to|how to|time to)[\s-]?)codes?(?!\p{L})""" +
                """(?!\s+reviews?(?![\w-]))""",
        )
    private val marks = Regex("\\p{M}+")
    private val invisible = Regex("""\p{Cf}""")
    private val word = Regex("[A-Za-zÀ-ÖØ-öø-ÿ]+")

    private val sensitiveText =
        Regex(
            """(?i)@|://|www\.|\b[\w-]+\.[a-z]{2,}\b|(?:\p{N}[ .()\-]*){6}""",
        )

    // Keep display text bounded in Room. An overlong title stays over the literal limit even
    // after a restart or a rule change while the provider is offline.
    fun displayTitle(value: String): String {
        if (value.length <= MAX_TITLE) return value
        val end = if (value[MAX_TITLE - 1].isHighSurrogate()) MAX_TITLE + 1 else MAX_TITLE
        return value.take(end) + "…"
    }

    /** Preserve the title shown on Home, including a prefix. Never clip an answer mid-word. */
    fun literal(value: String): String? {
        if (value.length > MAX_TITLE) return null
        val text = TypedPhrase.text(value)
        if (!validText(text, MAX_TITLE)) return null
        val folded = Normalizer.normalize(text, Normalizer.Form.NFKC)
        if (sensitiveSuffix.containsMatchIn(folded) || sensitiveText.containsMatchIn(folded))
            return null
        return text
    }

    /** Without the characters nobody sees. One could split a word in two and hide what it says. */
    fun visible(text: String) = text.replace(invisible, "")

    /** When unsure it says yes: a plainer phrase is better than sending a secret to the AI. */
    fun mayHoldCode(title: String) =
        secret.containsMatchIn(fold(Normalizer.normalize(visible(title), Normalizer.Form.NFKC)))

    fun clean(title: String): List<String> {
        val text =
            PrefixRule.content(
                    Normalizer.normalize(title.take(MAX_TITLE), Normalizer.Form.NFKC),
                    null,
                )
                .replace(contacts, " ")
                .replace(sensitiveSuffix, " ")
        return word.findAll(text).map { it.value }.filter { it.length <= 24 }.toList()
    }

    fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(marks, "")
}

// Calendar names are classified independently from event titles. Private and
// calendar-only challenges never read any title words.
internal object Appointments {
    private val specialties =
        """
        psychiatrist psychiatrists psychiatric psychiatry psych psychiatra psychologist
        psychologists psychology psychological psychotherapist psychotherapy therapist therapy
        therapists counselor counseling counsellor counselling psiquiatra psiquiatras
        psiquiatria psiquiatrica psiquiatrico siquiatra siquiatria psicologo psicologa
        psicologos psicologia psicologica psicologico sicologo sicologa psicoterapeuta
        psicoterapia terapeuta terapia terapista dra healthcare telehealth telemedicine
        telemedicina cardiology oncologist oncology neurologist neurology dermatology
        gastroenterologist gastroenterology podiatrist nephrologist hematologist
        endocrinologist endocrinology gynecologist obgyn gynaecologist physiotherapist
        physiotherapy audiologist rheumatologist urologist urology pulmonologist allergist
        orthopedist orthopedics chiropractor pediatrics obstetrician mammogram mri radiologist
        oncologo oncologa oncologia neurologo neurologa neurologia dermatologa dermatologia
        cardiologa gastroenterologo gastroenterologia endocrinologo endocrinologia ginecologo
        ginecologa ginecologia urologo urologia traumatologo traumatologia fisioterapeuta
        quiropractico nutriologo nutricionista mamografia cirujano cirugia psiquiatricas
        psiquiatricos psychotherapists psicologas sicologia psiquiatrista
    """
            .trim()
            .split(Regex("\\s+"))
            .toSet()

    fun isMedical(words: List<String>): Boolean =
        words.any { it in specialties } ||
            words.zipWithNext().any { (a, b) ->
                (a in listOf("mental", "behavioral", "behavioural") && b == "health") ||
                    a == "salud" && b == "mental"
            }

    fun text(spanish: Boolean) =
        if (spanish) "Es hora de ir a mi cita" else "I am ready for my appointment"
}

internal class TitleTopics(stream: InputStream) {
    private class Topic(
        val english: List<String>,
        val spanish: List<String>,
        val kind: Detail,
    ) {
        fun phrases(es: Boolean) = if (es) spanish else english
    }

    private data class Match(val topic: Topic, val cue: String, val start: Int, val end: Int) {
        val size
            get() = end - start
    }

    private val ambiguous =
        setOf(
            "bill",
            "lax",
            "sfo",
            "rose",
            "race",
            "match",
            "bank",
            "park",
            "walk",
            "tea",
            "rest",
            "play",
            "salon",
            "car",
            "cat",
        )
    private val cues = mutableMapOf<String, Topic>()
    private var maxLength = 1

    init {
        stream.bufferedReader().forEachLine { line ->
            if (line.isNotBlank() && !line.startsWith("#")) {
                val parts = line.split('\t')
                val (names, en, es) = parts
                val kind =
                    parts.getOrNull(3)?.let { Detail.valueOf(it.uppercase(Locale.ROOT)) }
                        ?: Detail.LITERAL
                val topic = Topic(en.split('|'), es.split('|'), kind)
                names.split('|').forEach { cue ->
                    require(cue.isNotBlank() && cues.put(cue, topic) == null)
                    maxLength = maxOf(maxLength, cue.count { it == ' ' } + 1)
                }
            }
        }
        require("@" in cues && "appointment" in cues && maxLength <= 8)
    }

    // Match whole terms, longest first. Retain the span so that a name or a
    // destination comes only from the matching title and cannot be guessed.
    private fun matches(words: List<String>): List<Match> = buildList {
        for (size in minOf(maxLength, words.size) downTo 1) {
            for (i in 0..words.size - size) {
                val cue = words.subList(i, i + size).joinToString(" ")
                val topic = cues[cue] ?: continue
                if (topic.kind == Detail.ACTION && i != 0) continue
                add(Match(topic, cue, i, i + size))
            }
        }
    }

    private fun match(title: TitleDetails): Match? {
        val all = matches(title.words)
        val best = all.firstOrNull() ?: return null
        if (best.size == title.words.size) return best
        // Preserve the task itself. "Book a visit" and "Take Dad" must
        // not be rewritten as the owner's own visit or a provider's name.
        all.firstOrNull { it.topic.kind == Detail.ACTION }
            ?.let {
                return it
            }
        // A known role before or after a person's name beats a secondary
        // meaning of that name, e.g. Bill, Park or Lax.
        val action = all.firstOrNull {
            it.start == 0 && (it.topic.kind == Detail.DIRECT || it.topic.kind == Detail.WITH)
        }
        val roles = all.filter { it.topic.kind == Detail.ROLE || it.topic.kind == Detail.FIELD }
        if (roles.isNotEmpty()) {
            // A phone call to a specialist isn't necessarily a visit.
            if (action != null && action.end <= roles.first().start) return null
            val role = roles.first()
            if (roles.any { it.topic != role.topic && it.start >= role.end }) return null
            return role
        }
        val relation = all.firstOrNull {
            it.topic.kind in setOf(Detail.WITH, Detail.DESTINATION, Detail.DIRECT) &&
                title.value(it.topic.kind, it.start, it.end, false).isNotEmpty()
        }
        if (relation != null && (relation.start == 0 || relation.size >= best.size)) return relation
        // In "Dr Rivera follow up" prefer the explicit visit over the surname.
        if (best.size == 1)
            all.firstOrNull { it.cue == "dr" || it.cue == "dra" }
                ?.let {
                    return it
                }
        if (all.any { it.size == best.size && it.topic != best.topic }) return null
        return best
    }

    private fun wordsAfterPurpose(words: List<String>, end: Int) =
        words.getOrNull(end) in setOf("para", "for", "del", "de") && words.size > end + 1

    fun phrase(
        original: List<String>,
        appointmentCalendar: Boolean,
        spanish: Boolean,
        predict: (String, List<String>) -> String?,
    ): String? {
        val title = TitleDetails(original)
        if (
            title.words.isEmpty() ||
                title.words.joinToString(" ") in setOf("untitled event", "evento sin titulo")
        )
            return if (appointmentCalendar) Appointments.text(spanish) else null

        fun decode(cue: String, options: List<String>): String =
            predict(cue, options)?.takeIf { it in options } ?: options.first()

        fun literal(keyword: String = "@", action: Boolean = false): String? {
            val options = cues.getValue(keyword).phrases(spanish)
            val template = decode(keyword, options)
            val budget = 57 - template.length
            val full = title.original.joinToString(" ")
            // A stock introduction must never push a distinguishing word out
            // of an otherwise short, typeable title.
            if (full.length in (budget + 1)..56) return full
            val label = title.label(budget, action) ?: return null
            return template.replace("@", label)
        }

        if (
            title.words.firstOrNull() in
                setOf(
                    "cancel",
                    "cancelled",
                    "canceled",
                    "cancelar",
                    "cancelada",
                    "cancelado",
                    "reprogramar",
                    "no",
                )
        )
            return literal()
        val choice = match(title) ?: return literal()
        val (topic, cue, start, end) = choice
        if (topic.kind == Detail.ACTION) {
            if (
                cue == "book" &&
                    title.words.getOrNull(end) in
                        setOf("club", "fair", "launch", "review", "signing")
            )
                return literal()
            return literal(cue, action = true)
        }
        if (topic.kind == Detail.LITERAL) return literal(cue)
        if (cue == "llamar" && title.words.getOrNull(end) == "al") return literal()
        if (
            topic.kind in setOf(Detail.ROLE, Detail.FIELD, Detail.VISIT, Detail.SPECIFIC) &&
                title.hasBeneficiary(start, end)
        )
            return literal()
        if (appointmentCalendar && cue in ambiguous) return literal()
        val detail = title.value(topic.kind, start, end, spanish)
        val alternatives = topic.phrases(spanish)
        if (detail.isNotEmpty()) {
            val options = alternatives.filter { '@' in it }
            if (options.isNotEmpty()) {
                val template = decode("$cue +", options)
                TitleDetails.fit(detail, 57 - template.length)?.let {
                    return template.replace("@", it)
                }
            }
        }
        // Do not erase the subject of a project, destination or unusual event
        // just because it has one familiar word in common with a larger topic.
        if (
            topic.kind in setOf(Detail.WITH, Detail.DIRECT, Detail.DESTINATION) &&
                title.extra(start, end)
        )
            return literal()
        if (
            topic.kind == Detail.VISIT &&
                (cue == "cita" || cue == "appointment" || cue == "consulta") &&
                title.extra(start, end)
        )
            return literal()
        if (
            topic.kind == Detail.VISIT &&
                title.extra(start, end) &&
                wordsAfterPurpose(title.words, end)
        )
            return literal()
        return decode(cue, alternatives.filterNot { '@' in it })
    }
}
