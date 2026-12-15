package app.bridgealarm

import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random

enum class BubbleDirection {
    MIX,
    DOWN,
    UP,
    RIGHT,
    LEFT,
    STILL;

    fun label() =
        when (this) {
            MIX -> tr("Random", "Aleatorio")
            DOWN -> tr("Down", "Abajo")
            UP -> tr("Up", "Arriba")
            RIGHT -> tr("Right", "Derecha")
            LEFT -> tr("Left", "Izquierda")
            STILL -> tr("Still", "Fijo")
        }

    fun pick(reduce: Boolean, random: Random = Random.Default) =
        when {
            reduce -> STILL
            this == MIX -> listOf(DOWN, UP, RIGHT, LEFT).random(random)
            else -> this
        }
}

enum class BubbleFont {
    SYSTEM,
    BOOK,
    MONO;

    fun label() =
        when (this) {
            SYSTEM -> tr("System", "Sistema")
            BOOK -> tr("Serif", "Serif")
            MONO -> tr("Mono", "Mono")
        }
}

data class BubbleRule(
    val text: String = "",
    val from: Int = 9 * 60,
    val until: Int = 18 * 60,
    val font: BubbleFont = BubbleFont.SYSTEM,
    val opacity: Int = 85,
    val direction: BubbleDirection = BubbleDirection.MIX,
    val limit: Int = 3,
    val enabled: Boolean = false,
) {
    val valid
        get() =
            validText(text.trim(), 80) &&
                from in 0..1439 &&
                until in 0..1439 &&
                opacity in 25..100 &&
                limit in 1..3

    fun inWindow(minute: Int) =
        when {
            from == until -> true
            from < until -> minute in from until until
            else -> minute >= from || minute < until
        }
}

data class BubbleHistory(
    val day: Long = 0,
    val count: Int = 0,
    val next: Long = 0,
    val shown: Long = 0,
)

data class BubbleTick(val history: BubbleHistory, val show: Boolean = false)

/** No timer can wake a device. Elapsed opportunities are discarded on the next foreground check. */
object BubblePolicy {
    const val MINUTE = 60000L

    fun evaluate(
        rule: BubbleRule,
        old: BubbleHistory,
        now: Long,
        eligible: Boolean,
        zone: ZoneId = ZoneId.systemDefault(),
        random: Random = Random.Default,
    ): BubbleTick {
        val local = Instant.ofEpochMilli(now).atZone(zone)
        val day = local.toLocalDate().toEpochDay()
        val h = if (old.day == day) old else old.copy(day = day, count = 0, next = 0)
        val minute = local.hour * 60 + local.minute
        if (!rule.enabled || !rule.valid || !rule.inWindow(minute) || h.count >= rule.limit)
            return BubbleTick(h.copy(next = 0))
        val floor = if (h.shown <= now) h.shown + 30 * MINUTE else now
        fun next(first: Boolean): Long {
            // Also support a short, deliberately chosen window such as 08:00–08:05.
            val room =
                if (rule.from == rule.until) 60
                else ((rule.until - minute + 1440) % 1440).coerceAtLeast(1)
            val seconds =
                if (first && room <= 60) random.nextInt(1, maxOf(2, room * 60 - local.second))
                else random.nextInt(30 * 60, 60 * 60 + 1)
            return maxOf(now + seconds * 1000L, floor)
        }
        if (h.next == 0L || h.next - now > 60 * MINUTE || now - h.next > 5000L)
            return BubbleTick(h.copy(next = next(h.count == 0)))
        if (now < h.next) return BubbleTick(h)
        if (!eligible || now < floor) return BubbleTick(h.copy(next = next(false)))
        val count = h.count + 1
        return BubbleTick(
            BubbleHistory(day, count, if (count < rule.limit) next(false) else 0L, now),
            true,
        )
    }
}
