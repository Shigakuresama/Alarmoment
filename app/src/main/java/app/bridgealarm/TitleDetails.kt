package app.bridgealarm

/**
 * The language model only receives reviewed cues. Names, destinations and subjects are copied from
 * the cleaned title after decoding. There is no access to the user's contacts, event notes,
 * attendees or address.
 */
internal enum class Detail {
    ACTION,
    ROLE,
    FIELD,
    VISIT,
    WITH,
    DIRECT,
    DESTINATION,
    SPECIFIC,
    LITERAL,
}

internal class TitleDetails(val original: List<String>) {
    val words = original.map(TitleWords::fold)

    fun label(limit: Int, action: Boolean = false): String? {
        val label = fit(original, limit) ?: return null
        return if (action) label.replaceFirstChar { it.lowercase() } else label
    }

    // A professional's name and the person being taken to the visit have
    // different roles. Keep the title intact when the latter is mentioned.
    fun hasBeneficiary(start: Int, end: Int): Boolean =
        words.indices.any { i ->
            i !in start until end &&
                (words[i] in relatives ||
                    words[i] in family ||
                    (i >= end &&
                        i < words.lastIndex &&
                        (words[i] in forWhom || (i == end && words[i] in possessives))))
        }

    // The caller bounds the final sentence, including the inserted detail.
    fun value(kind: Detail, start: Int, end: Int, spanish: Boolean): List<String> {
        return when (kind) {
            Detail.ROLE,
            Detail.FIELD,
            Detail.VISIT -> provider(start, end)
            Detail.DESTINATION -> {
                val direction = (end until words.size).lastOrNull { words[it] in destinations }
                if (direction == null) emptyList()
                else
                    original
                        .drop(direction + 1)
                        .takeWhile { TitleWords.fold(it) !in routeEnd }
                        .take(4)
            }
            Detail.WITH,
            Detail.DIRECT -> {
                val separator = (end until words.size).firstOrNull { words[it] in withWords }
                // Do not lose an identifiable subject preceding "with", such
                // as the project in "Meeting about Atlas with Maya".
                if (separator != null && (end until separator).any { words[it] !in filler })
                    return emptyList()
                val first =
                    when {
                        separator != null -> separator + 1
                        kind == Detail.DIRECT ->
                            if (words.getOrNull(end) in setOf("to", "a")) end + 1 else end
                        else -> return emptyList()
                    }
                val subject = original.drop(first).takeWhile { TitleWords.fold(it) !in timeWords }
                if (subject.isEmpty()) return emptyList()
                if (subject.size == 1) {
                    val relative = relatives[TitleWords.fold(subject.first())]
                    if (relative != null)
                        return listOf(if (spanish) relative.second else relative.first)
                }
                val localized =
                    subject.take(7).map { word ->
                        val lexeme = TitleWords.fold(word)
                        when {
                            spanish && lexeme == "about" -> "sobre"
                            spanish && lexeme == "project" -> "proyecto"
                            !spanish && lexeme == "sobre" -> "about"
                            !spanish && lexeme == "proyecto" -> "project"
                            else -> word
                        }
                    }
                if (
                    spanish &&
                        words[start] in setOf("pick", "pickup", "recoger") &&
                        (words.getOrNull(end) == "a" || localized.first().first().isUpperCase())
                )
                    listOf("a") + localized
                else localized
            }
            else -> emptyList()
        }
    }

    private fun provider(start: Int, end: Int): List<String> {
        // Support "Name Psychiatrist", "Psychiatrist Dr Name", and "Consulta
        // con ...". A specialty without a usable person remains specific.
        // A modifier may come before an explicit provider, as in
        // "Therapy follow up with Dr Vega".
        val with = (end until words.lastIndex).firstOrNull { words[it] in withWords }
        if (with != null) {
            val named = original.drop(with + 1).dropWhile { TitleWords.fold(it) in namePrefix }
            person(named)
                .takeIf { it.isNotEmpty() }
                ?.let {
                    return it
                }
        }
        val right =
            if (words.getOrNull(end) in setOf("para", "del", "de", "for", "en", "in")) emptyList()
            else original.drop(end).dropWhile { TitleWords.fold(it) in namePrefix }
        val after = person(right)
        if (after.isNotEmpty()) return after
        val before = original.take(start).dropLastWhile { TitleWords.fold(it) in namePrefix }
        val i = before.indexOfLast {
            TitleWords.fold(it) in namePrefix && TitleWords.fold(it) !in particles
        }
        return person(before.drop(i + 1))
    }

    private fun person(raw: List<String>): List<String> {
        if (raw.isEmpty() || TitleWords.fold(raw.first()) in relatives) return emptyList()
        val capitalized = raw.any { it.first().isUpperCase() }
        if (!capitalized && raw.size < 2) return emptyList()
        val result = mutableListOf<String>()
        for (word in raw) {
            val token = TitleWords.fold(word)
            if ((token in notNames && token !in particles) || token in timeWords) break
            if (word.length == 1) continue
            if (token in particles) {
                if (result.isEmpty()) continue
            } else if (!word.first().isUpperCase() && capitalized) break
            result.add(word)
            if (result.size >= 5) break
        }
        while (result.isNotEmpty() && TitleWords.fold(result.last()) in particles) {
            result.removeAt(result.lastIndex)
        }
        return result
    }

    fun extra(start: Int, end: Int): Boolean =
        words.indices.any {
            it !in start until end && words[it] !in filler && words[it] !in timeWords
        }

    companion object {
        private fun tokens(values: String) = values.trim().split(Regex("\\s+")).toSet()

        private val withWords = setOf("with", "con")
        private val destinations = setOf("to", "a", "hacia", "para")
        private val family =
            tokens(
                "mother father son daughter child children aunt uncle brother sister wife husband madre padre hermano hermana hijo hija hijos tia tio esposo esposa abuela abuelo grandma grandpa",
            )
        private val forWhom = tokens("para for")
        private val possessives = tokens("de del")
        private val particles = tokens("de del la las los el van der von da dos di du le")
        private val relatives =
            mapOf(
                "mom" to ("my mom" to "mamá"),
                "mum" to ("my mom" to "mamá"),
                "mama" to ("my mom" to "mamá"),
                "papa" to ("my dad" to "papá"),
                "dad" to ("my dad" to "papá"),
            )
        private val timeWords =
            tokens(
                """
                monday tuesday wednesday thursday friday saturday sunday lunes martes miercoles
                jueves viernes sabado domingo tomorrow today tonight hoy manana pm am afternoon
                evening tarde noche weekly monthly morning daily semanal mensual
            """,
            )
        private val routeEnd =
            timeWords +
                tokens("from via with at departing return round regreso con desde escala por")
        private val namePrefix =
            tokens(
                """
                with con doctor doctora dr dra prof md sr sra mr mrs ms mi my el la al del new next
                cita appointment appointments appt consulta visit a an the at para
            """,
            )
        private val notNames =
            namePrefix +
                tokens(
                    """
                follow up check checkup exam care consult consultation office center clinic hospital
                clinica centro chequeo revision seguimiento sesion presencial session especialista
                specialist medical medico medica med health mental salud family familiar therapy
                terapia psiquiatra psychiatry psychiatrist psychologist psicologia doctor psychology
                psicologo psicologa terapeuta therapist psicoterapia evaluation evaluacion virtual
                video telemedicina telehealth telemedicine remote intake phone online zoom llamada
                telefono meeting team reunion call web on in en address calle suite of for and or y
                o about sobre urgent initial first segunda primero primer cita previa inicial
                scheduled rescheduled cancel canceled cancelled annual yearly recordatorio reminder
                recurring medication renewal review notes insurance copay note link location refill
                outpatient new test control general proximo proxima llamar revisar enviar verificar
                pagar compra recoger reservar conocer renovar barrio servicio estudiar estudio
                project proyecto equipo nuevo nueva receta mom dad mama papa madres madre padres
                padre hijo hija son daughter sr sra mr miss mrs ms profesor profesora zona examen
                familia ojos central downtown ciudad informe historia emergencia tratamiento
                medicina via appointment next standard find look travel pickup flight airport vuelo
                go take drive see book ir ver pedir programar reservar agendar acompanar llevar asistir acudir
                aeropuerto lab laboratory blood dental dentist
            """,
                )
        private val filler =
            namePrefix +
                tokens(
                    """
                on in en por a for of un una and y al de la los las el to my mi appointment appt
                reminder recordatorio please at
            """,
                )

        fun fit(input: List<String>, limit: Int): String? {
            val kept = mutableListOf<String>()
            var budget = limit
            for (word in input) {
                if (word.length > budget) break
                kept.add(word)
                budget -= word.length + 1
            }
            while (
                kept.size < input.size && kept.size > 1 && TitleWords.fold(kept.last()) in dangling
            ) kept.removeAt(
                kept.lastIndex,
            )
            return kept.joinToString(" ").ifBlank { null }
        }

        private val dangling =
            particles + tokens("to at in about for with con para sobre and y a en al por")
    }
}
