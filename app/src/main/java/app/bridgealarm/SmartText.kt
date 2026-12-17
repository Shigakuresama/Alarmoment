package app.bridgealarm

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.sqrt
import kotlin.math.tanh

fun interface TitleGenerator {
    fun generate(title: String, spanish: Boolean, appointmentCalendar: Boolean): String?

    fun generate(title: String, spanish: Boolean): String? = generate(title, spanish, false)
}

// Reads the model lazily, only on the first opt-in, outside playback. All inference is
// local. Cache only a reviewed cue and its wording, never names or titles.
class SmartText(private val open: (String) -> InputStream) : TitleGenerator {
    private val model by lazy {
        runCatching { open("phrase-v1.bin").use(::TitleModel) }.getOrNull()
    }
    private val topics by lazy {
        runCatching { open("phrase-topics.tsv").use(::TitleTopics) }.getOrNull()
    }
    private val cache =
        object : LinkedHashMap<String, String>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) =
                size > 128
        }

    @Synchronized
    override fun generate(title: String, spanish: Boolean, appointmentCalendar: Boolean): String? {
        val chosen = runCatching {
            val original = TitleWords.clean(title)
            topics?.phrase(original, appointmentCalendar, spanish) { cue, options ->
                val key = "$spanish:$cue"
                cache[key] ?: model?.predict(cue, spanish, options)?.also { cache[key] = it }
            }
        }
            .getOrNull()
        return chosen?.takeIf { it.length in 5..56 }
    }

    @Synchronized fun clear() = cache.clear()
}

/**
 * Small conditional recurrent decoder. Uses learned title word/subword embeddings, a language
 * embedding, previous word and hidden state to predict one word at a time. A language-specific
 * transition mask keeps the output in the training vocabulary. No TensorFlow or JNI dependency. See
 * scripts/train_phrases.py.
 */
private class TitleModel(input: InputStream) {
    private val data = DataInputStream(input.buffered())

    private fun count(max: Int) = data.readInt().also { require(it in 0..max) }

    private fun words() = List(count(8192)) { data.readUTF() }

    private fun weights(count: Int) = FloatArray(count) { data.readFloat() }

    init {
        require(data.readInt() == 0x42415431)
    }

    private val width = count(128).also { require(it > 0) }
    private val ignored = words().toSet()
    private val vocab = words().withIndex().associate { it.value to it.index }
    private val labels = words().also { require(it.size in 4..1024) }
    private val encoder = weights(width * vocab.size)
    private val language = weights(2 * width)
    private val recurrent = weights(width * width)
    private val bias = weights(width)
    private val tokens = weights(labels.size * width)
    private val readout = weights(labels.size * width)
    private val offset = weights(labels.size)
    private val edges =
        Array(2) {
            Array(labels.size) { IntArray(count(labels.size)) { count(labels.lastIndex) } }
        }

    init {
        require(data.read() == -1)
    }

    fun predict(cue: String, spanish: Boolean, options: List<String>): String? {
        val input = cue.split(' ').distinct().filter { it !in ignored }
        if (input.isEmpty()) return null
        val lang = if (spanish) 1 else 0
        val context = FloatArray(width)
        fun add(feature: Int, weight: Float) {
            for (i in 0 until width) context[i] += weight * encoder[feature * width + i]
        }
        for (word in input) {
            // Subwords enrich a known word only. Unseen names get no vote.
            val token = vocab["=" + word] ?: return null
            val parts =
                if (word.length < 4) emptyList()
                else ("^" + word + "$").windowed(3).mapNotNull(vocab::get)
            add(token, if (parts.isEmpty()) 1f else .75f)
            if (parts.isNotEmpty()) {
                val scale = 1f / sqrt(parts.size.toFloat())
                parts.forEach { add(it, scale) }
            }
        }
        val scale = sqrt(input.size.toFloat())
        for (i in 0 until width) context[i] = context[i] / scale + language[lang * width + i]
        return decode(context, lang, options)
    }

    private fun decode(context: FloatArray, lang: Int, options: List<String>): String? {
        var state = FloatArray(width)
        var next = FloatArray(width)
        // Intersect the learned transitions with phrases for the selected
        // meaning and detail type. Never sample an unrelated destination.
        var viable = options.map { it.split(' ') }
        val result = mutableListOf<String>()
        var token = lang + 1
        repeat(12) {
            for (i in 0 until width) {
                var sum = bias[i]
                for (j in 0 until width) sum += recurrent[i * width + j] * state[j]
                next[i] = tanh(sum + context[i] + tokens[token * width + i])
            }
            val previous = state
            state = next
            next = previous
            token =
                edges[lang][token]
                    .filter { id ->
                        viable.any { seq ->
                            val word = seq.getOrNull(result.size)
                            if (word == null) id == 0 else labels[id] == word
                        }
                    }
                    .maxByOrNull { id ->
                        var score = offset[id]
                        for (j in 0 until width) score += readout[id * width + j] * state[j]
                        score
                    } ?: return null
            if (token == 0) return result.joinToString(" ")
            viable = viable.filter { it.getOrNull(result.size) == labels[token] }
            result.add(labels[token])
        }
        return null
    }
}

// Only unresolved, automatic phrases may be revised. This uses the saved
// title when the calendar has not arrived yet after a package update.
internal object StoredPrompt {
    fun repair(
        alarm: Alarm,
        source: Source?,
        now: Long,
        spanish: Boolean,
        generator: TitleGenerator,
    ): Alarm {
        if (!eligible(alarm, source, now) || source?.phraseStyle != PhraseStyle.SMART) return alarm
        val updated =
            runCatching { generator.generate(source.promptTitle(alarm.title), spanish, false) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() && it.length <= 56 } ?: return alarm
        return if (updated == alarm.phrase) alarm else alarm.copy(phrase = updated)
    }

    // A saved rule can change while the calendar provider is unavailable. Update the
    // pending answers in the same transaction, including snoozes. Never edit a live puzzle.
    fun applyRule(
        alarm: Alarm,
        source: Source,
        name: String,
        spanish: Boolean,
        model: TitleGenerator? = null,
    ): Alarm {
        if (alarm.manual || alarm.shared || alarm.source != source.id) return alarm
        // Excluded and paused rows can be re-enabled without another provider read.
        if (!alarm.active && alarm.state != State.SKIP && alarm.state != State.PAUSED) return alarm
        val next =
            if (source.phraseStyle == PhraseStyle.SMART && alarm.task.canAskForText)
                CalendarPhrases.suggest(
                    source.promptTitle(alarm.title),
                    spanish,
                    CalendarPhrases.forAppointments(name),
                    model,
                ) ?: CalendarPhrases.neutral(spanish)
            else CalendarPhrases.text(source, name, spanish, alarm.title)
        return if (alarm.phrase == next) alarm else alarm.copy(phrase = next)
    }

    private fun eligible(alarm: Alarm, source: Source?, now: Long) =
        !alarm.manual &&
            alarm.active &&
            alarm.snoozes == 0 &&
            alarm.fire > now &&
            (alarm.task == Task.PHRASE || alarm.task == Task.RANDOM) &&
            alarm.source == source?.id
}
