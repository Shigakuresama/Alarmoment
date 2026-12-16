package app.bridgealarm

import java.time.Instant
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject

internal data class BubbleEntry(
    val id: String,
    val rule: BubbleRule,
    val history: BubbleHistory = BubbleHistory(),
) {
    val active
        get() = rule.valid && rule.enabled

    fun updated(next: BubbleRule, now: Long): BubbleEntry {
        val clean = next.copy(text = next.text.trim())
        val keep =
            active &&
                clean.enabled &&
                rule.from == clean.from &&
                rule.until == clean.until &&
                rule.frequency == clean.frequency &&
                rule.every == clean.every &&
                rule.minimum == clean.minimum &&
                rule.maximum == clean.maximum
        val plan = if (keep) history else history.copy(next = 0)
        return copy(rule = clean, history = BubblePolicy.evaluate(clean, plan, now, false).history)
    }
}

internal data class BubbleBatch(val entries: List<BubbleEntry>, val show: BubbleEntry?)

/**
 * One visible reminder at a time. A collision moves to the next free slot within active hours.
 * Stale and ineligible slots are discarded, never queued for unlock or after a call.
 */
internal fun scheduleBubbles(
    entries: List<BubbleEntry>,
    now: Long,
    eligible: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
): BubbleBatch {
    if (entries.isEmpty()) return BubbleBatch(entries, null)
    val ticks = entries.map { BubblePolicy.evaluate(it.rule, it.history, now, eligible, zone) }
    val due =
        entries.indices
            .filter { ticks[it].show }
            .sortedWith(
                compareBy({ entries[it].history.shown }, { entries[it].history.next }, { it }),
            )
    val gap = 12_000L
    val last = entries.maxOf { it.history.shown }.takeIf { it in 1..now } ?: 0
    var free = if (last > 0) maxOf(now, last + gap) else now
    val selected = due.firstOrNull()?.takeIf { free == now }
    val plans = ticks.map { it.history }.toMutableList()
    for (i in due) {
        if (i != selected) {
            val event = entries[i]
            val time = Instant.ofEpochMilli(free).atZone(zone)
            val retry = free < plans[i].next && event.rule.inWindow(time.hour * 60 + time.minute)
            plans[i] = event.history.copy(next = if (retry) free else plans[i].next)
            if (!retry) continue
        }
        free += gap
    }
    val next = entries.mapIndexed { i, item ->
        if (item.history == plans[i]) item else item.copy(history = plans[i])
    }
    return BubbleBatch(next, selected?.let(entries::get))
}

/** Named values keep saved reminders stable when new visual options are added. */
internal object BubbleCodec {
    fun encode(r: BubbleRule): JSONObject =
        JSONObject()
            .put("text", r.text)
            .put("from", r.from)
            .put("until", r.until)
            .put("font", r.font.name)
            .put("opacity", r.opacity)
            .put("direction", r.direction.name)
            .put("frequency", r.frequency.name)
            .put("every", r.every)
            .put("minimum", r.minimum)
            .put("maximum", r.maximum)
            .put("color", r.color.name)
            .put("size", r.size.name)
            .put("effect", r.effect.name)

    fun decode(o: JSONObject, enabled: Boolean = false): BubbleRule =
        BubbleRule(
                text = o.getString("text"),
                from = o.getInt("from"),
                until = o.getInt("until"),
                font = BubbleFont.valueOf(o.getString("font")),
                opacity = o.getInt("opacity"),
                direction = BubbleDirection.valueOf(o.getString("direction")),
                frequency = BubbleFrequency.valueOf(o.getString("frequency")),
                every = o.getInt("every"),
                minimum = o.getInt("minimum"),
                maximum = o.getInt("maximum"),
                color = BubbleColor.valueOf(o.getString("color")),
                size = BubbleSize.valueOf(o.getString("size")),
                effect = BubbleEffect.valueOf(o.getString("effect")),
                enabled = enabled,
            )
            .also { require(it.valid) }

    fun write(entries: List<BubbleEntry>): String =
        JSONArray()
            .apply {
                for ((id, rule, history) in entries) put(
                    encode(rule)
                        .put("id", id)
                        .put("enabled", rule.enabled)
                        .put("next", history.next)
                        .put("shown", history.shown),
                )
            }
            .toString()

    fun read(text: String): List<BubbleEntry> {
        val saved = JSONArray(text)
        return List(saved.length()) { i ->
            val item = saved.getJSONObject(i)
            BubbleEntry(
                item.getString("id"),
                decode(item, item.getBoolean("enabled")),
                BubbleHistory(item.getLong("next"), item.getLong("shown")),
            )
        }
    }
}
