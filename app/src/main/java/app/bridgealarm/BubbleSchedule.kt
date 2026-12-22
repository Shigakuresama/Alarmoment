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
        val plan = if (keep) history else BubbleHistory(shown = history.shown)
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
    val ticks = entries.map {
        BubblePolicy.evaluate(it.rule, it.history.checked(now, eligible), now, eligible, zone)
    }
    val due =
        entries.indices
            .filter { ticks[it].show }
            .sortedWith(
                compareBy({ entries[it].history.shown }, { entries[it].history.next }, { it }),
            )
    // Preserve the original spacing at 1×. A slower bubble needs space to finish.
    fun BubbleEntry.slot() = maxOf(12_000L, rule.travelMillis + 3_000L)
    var free =
        entries.fold(now) { available, entry ->
            val last = entry.history.shown
            if (last in 1..now) maxOf(available, last + entry.slot()) else available
        }
    val selected = due.firstOrNull()?.takeIf { free == now }
    val plans = ticks.map { it.history }.toMutableList()
    fun defer(i: Int, following: BubbleHistory) {
        val item = entries[i]
        val local = Instant.ofEpochMilli(free).atZone(zone)
        val retry = free < following.next && item.rule.inWindow(local.hour * 60 + local.minute)
        plans[i] =
            BubbleHistory(
                next = if (retry) free else following.next,
                shown = item.history.shown,
                reservedFrom =
                    if (retry && item.history.checkAt > now) item.history.checkAt else 0L,
            )
        if (retry) free += item.slot()
    }
    for (i in due) {
        if (i == selected) free += entries[i].slot() else defer(i, plans[i])
    }
    if (selected != null) {
        // Both renderers wait for the visible message to finish before polling again.
        // Reserve a slot for a different reminder due during this trip, before it goes stale.
        val end = now + entries[selected].slot()
        val upcoming =
            entries.indices
                .filter { entries[it].active && entries[it].history.next in (now + 1) until end }
                .sortedBy { entries[it].history.next }
        for (i in upcoming) {
            val item = entries[i]
            val planned =
                BubblePolicy.evaluate(item.rule, item.history, item.history.next, false, zone)
                    .history
            defer(i, planned)
        }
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
            .put("textOpacity", r.textOpacity)
            .put("speedPercent", r.speedPercent)
            .put("direction", r.direction.legacy.name)
            .put("diagonal", r.direction.takeIf { it.diagonal }?.name)
            .put("shape", r.shape.name)
            .put("light", r.light.name)
            .put("intervalMs", r.intervalMs)
            .put("peak", r.peak)
            .put("frequency", r.frequency.name)
            .put("every", r.every)
            .put("minimum", r.minimum)
            .put("maximum", r.maximum)
            .put("color", r.color.name)
            .put("size", r.size.name)
            .put("effect", r.effect.name)
            .put("persistent", r.persistent)
            .put("dock", r.dock.name)

    fun decode(o: JSONObject, enabled: Boolean = false): BubbleRule =
        BubbleRule(
                text = o.getString("text"),
                from = o.getInt("from"),
                until = o.getInt("until"),
                font = BubbleFont.valueOf(o.getString("font")),
                opacity = o.getInt("opacity"),
                textOpacity =
                    o.optInt("textOpacity", 100).takeIf { it in BubbleRule.textOpacityRange }
                        ?: 100,
                speedPercent =
                    o.optInt("speedPercent", 100).takeIf { it in BubbleRule.speedRange } ?: 100,
                shape =
                    BubbleShape.entries.find { it.name == o.optString("shape") }
                        ?: BubbleShape.CARD,
                light =
                    BubbleLight.entries.find { it.name == o.optString("light") } ?: BubbleLight.OFF,
                intervalMs =
                    o.optInt("intervalMs").takeIf { it in BubbleRule.intervalRange } ?: 2000,
                peak = o.optInt("peak").takeIf { it in BubbleRule.peakRange } ?: 80,
                direction =
                    BubbleDirection.entries.find {
                        it.diagonal && it.name == o.optString("diagonal")
                    } ?: BubbleDirection.valueOf(o.getString("direction")),
                frequency = BubbleFrequency.valueOf(o.getString("frequency")),
                every = o.getInt("every"),
                minimum = o.getInt("minimum"),
                maximum = o.getInt("maximum"),
                color = BubbleColor.valueOf(o.getString("color")),
                size = BubbleSize.valueOf(o.getString("size")),
                effect = BubbleEffect.valueOf(o.getString("effect")),
                // Reminders saved before 0.5.8 have neither field and keep the old behavior.
                persistent = o.optBoolean("persistent", false),
                dock =
                    BubbleDock.entries.find { it.name == o.optString("dock") }
                        ?: BubbleDock.BOTTOM_RIGHT,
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
                        .put("reservedFrom", history.reservedFrom)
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
                BubbleHistory(
                    item.getLong("next"),
                    item.getLong("shown"),
                    item.optLong("reservedFrom", 0),
                ),
            )
        }
    }
}
