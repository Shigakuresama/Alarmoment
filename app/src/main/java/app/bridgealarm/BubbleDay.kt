package app.bridgealarm

import java.time.Instant
import java.time.ZoneId

/** How many times each bubble appeared on one local day. Only reminder IDs are stored. */
internal data class BubbleDay(val day: String = "", val counts: Map<String, Int> = emptyMap()) {
    fun on(now: Long, zone: ZoneId = ZoneId.systemDefault()): Map<String, Int> =
        if (day == key(now, zone)) counts else emptyMap()

    fun plus(id: String, now: Long, zone: ZoneId = ZoneId.systemDefault()): BubbleDay {
        val today = key(now, zone)
        val base = if (day == today) counts else emptyMap()
        return BubbleDay(today, base + (id to (base[id] ?: 0) + 1))
    }

    fun without(id: String) = if (id in counts) copy(counts = counts - id) else this

    fun write() = buildString {
        append(day)
        counts.forEach { (id, count) -> append('\n').append(id).append('\t').append(count) }
    }

    companion object {
        fun key(now: Long, zone: ZoneId = ZoneId.systemDefault()): String =
            Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toString()

        fun read(value: String?): BubbleDay {
            val lines = value?.lines().orEmpty()
            val day = lines.firstOrNull().orEmpty()
            val counts =
                lines
                    .drop(1)
                    .mapNotNull { line ->
                        val id = line.substringBefore('\t', "")
                        val count = line.substringAfter('\t', "").toIntOrNull()
                        if (id.isEmpty() || count == null || count < 1) null else id to count
                    }
                    .toMap()
            return BubbleDay(day, counts)
        }
    }
}
