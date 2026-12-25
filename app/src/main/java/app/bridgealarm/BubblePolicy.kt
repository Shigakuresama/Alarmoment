package app.bridgealarm

import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random

enum class BubbleDirection(val x: Int = 0, val y: Int = 0) {
    MIX,
    DOWN(0, 1),
    UP(0, -1),
    RIGHT(1),
    LEFT(-1),
    STILL,
    UP_LEFT(-1, -1),
    UP_RIGHT(1, -1),
    DOWN_LEFT(-1, 1),
    DOWN_RIGHT(1, 1);

    val diagonal
        get() = x != 0 && y != 0

    val legacy
        get() = if (!diagonal) this else if (y < 0) UP else DOWN

    // Keep the trip inside its scheduled slot, at the speed of the longer straight path.
    fun travel(width: Float, height: Float): Pair<Float, Float> {
        val distance = kotlin.math.hypot(width, height)
        val scale = if (diagonal && distance > 0) maxOf(width, height) / distance else 1f
        return x * width * scale to y * height * scale
    }

    fun label() =
        when (this) {
            MIX -> tr("Any direction", "Cualquier dirección")
            DOWN -> tr("Down", "Abajo")
            UP -> tr("Up", "Arriba")
            RIGHT -> tr("Right", "Derecha")
            LEFT -> tr("Left", "Izquierda")
            UP_LEFT -> tr("Up and left", "Arriba a la izquierda")
            UP_RIGHT -> tr("Up and right", "Arriba a la derecha")
            DOWN_LEFT -> tr("Down and left", "Abajo a la izquierda")
            DOWN_RIGHT -> tr("Down and right", "Abajo a la derecha")
            STILL -> tr("Still", "Fijo")
        }

    fun pick(reduce: Boolean, random: Random = Random.Default) =
        when {
            reduce -> STILL
            this == MIX -> entries.filter { it != MIX && it != STILL }.random(random)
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

enum class BubbleColor {
    NIGHT,
    OCEAN,
    BERRY,
    FOREST,
    SUNSET,
    AURORA;

    fun label() =
        when (this) {
            NIGHT -> tr("Night", "Noche")
            OCEAN -> tr("Ocean", "Océano")
            BERRY -> tr("Berry", "Mora")
            FOREST -> tr("Forest", "Bosque")
            SUNSET -> tr("Sunset", "Ocaso")
            AURORA -> tr("Color cycle", "Cambiar de color")
        }
}

enum class BubbleSize(val sp: Int) {
    SMALL(15),
    MEDIUM(18),
    LARGE(23),
    XL(28);

    fun label() =
        when (this) {
            SMALL -> tr("Small", "Pequeño")
            MEDIUM -> tr("Medium", "Mediano")
            LARGE -> tr("Large", "Grande")
            XL -> "XL"
        }
}

enum class BubbleEffect {
    PLAIN,
    GLOW,
    PULSE,
    SHIMMER;

    fun label() =
        when (this) {
            PLAIN -> tr("Plain", "Normal")
            GLOW -> tr("Glow", "Brillo")
            PULSE -> tr("Pulse", "Pulso")
            SHIMMER -> tr("Shimmer", "Destello")
        }
}

/** Where a persistent bubble rests, in reading order of a 3 × 3 grid. */
enum class BubbleDock(val row: Int, val column: Int) {
    TOP_LEFT(0, 0),
    TOP_CENTER(0, 1),
    TOP_RIGHT(0, 2),
    CENTER_LEFT(1, 0),
    CENTER(1, 1),
    CENTER_RIGHT(1, 2),
    BOTTOM_LEFT(2, 0),
    BOTTOM_CENTER(2, 1),
    BOTTOM_RIGHT(2, 2);

    fun label() =
        when (this) {
            TOP_LEFT -> tr("Top left", "Arriba a la izquierda")
            TOP_CENTER -> tr("Top center", "Arriba al centro")
            TOP_RIGHT -> tr("Top right", "Arriba a la derecha")
            CENTER_LEFT -> tr("Center left", "Centro a la izquierda")
            CENTER -> tr("Center", "Centro")
            CENTER_RIGHT -> tr("Center right", "Centro a la derecha")
            BOTTOM_LEFT -> tr("Bottom left", "Abajo a la izquierda")
            BOTTOM_CENTER -> tr("Bottom center", "Abajo al centro")
            BOTTOM_RIGHT -> tr("Bottom right", "Abajo a la derecha")
        }
}

enum class BubbleFrequency {
    FIXED,
    RANDOM;

    fun label() = if (this == FIXED) tr("Fixed", "Fija") else tr("Random", "Aleatoria")
}

data class BubbleRule(
    val text: String = "",
    val from: Int = 9 * 60,
    val until: Int = 18 * 60,
    val font: BubbleFont = BubbleFont.SYSTEM,
    val opacity: Int = 85,
    val direction: BubbleDirection = BubbleDirection.MIX,
    val frequency: BubbleFrequency = BubbleFrequency.RANDOM,
    val every: Int = 30,
    val minimum: Int = 30,
    val maximum: Int = 60,
    val enabled: Boolean = false,
    val color: BubbleColor = BubbleColor.NIGHT,
    val size: BubbleSize = BubbleSize.MEDIUM,
    val effect: BubbleEffect = BubbleEffect.PLAIN,
    val textOpacity: Int = 100,
    val speedPercent: Int = 100,
    /** Leave a small movable circle on screen after the bubble floats by. */
    val persistent: Boolean = false,
    val shape: BubbleShape = BubbleShape.CARD,
    val light: BubbleLight = BubbleLight.OFF,
    val intervalMs: Int = 2000,
    val dock: BubbleDock = BubbleDock.BOTTOM_RIGHT,
) {
    companion object {
        /** Every value a saved reminder may hold. Older versions allowed text down to 20 %. */
        val textOpacityRange = 20..100
        /** Reading floor unless the letters are part of a light pulse. */
        const val TEXT_OPACITY_FLOOR = 70
        val editableTextOpacity = TEXT_OPACITY_FLOOR..100
        // More than three flashes per second can trigger photosensitive epilepsy.
        val intervalRange = 400..10_000
        val speedRange = 50..200
    }

    // Scale the old nine-second trip and the color/text animation together.
    val travelMillis
        get() = 9_000 * 100 / speedPercent.coerceIn(speedRange)

    val cycleMillis
        get() = 7_200 * 100 / speedPercent.coerceIn(speedRange)

    /**
     * The text opacity actually drawn. A reminder saved below the floor keeps its stored value
     * (nothing is rewritten on update) but is shown at the floor so it stays readable.
     */
    val shownTextOpacity
        get() =
            if (light.letters) textOpacity.coerceIn(25, 80)
            else textOpacity.coerceIn(editableTextOpacity)

    val textAlpha
        get() = shownTextOpacity / 100f

    /** The circle that stays on screen never lights up, so its letter keeps the reading floor. */
    val circleTextAlpha
        get() = textOpacity.coerceIn(editableTextOpacity) / 100f

    val validTiming
        get() =
            when (frequency) {
                BubbleFrequency.FIXED -> every in 1..1440
                BubbleFrequency.RANDOM -> minimum in 1..1439 && maximum in (minimum + 1)..1440
            }

    val valid
        get() =
            validText(text.trim(), 80) &&
                from in 0..1439 &&
                until in 0..1439 &&
                opacity in 25..100 &&
                textOpacity in textOpacityRange &&
                intervalMs in intervalRange &&
                speedPercent in speedRange &&
                validTiming

    fun cadence() =
        when (frequency) {
            BubbleFrequency.FIXED -> everyLabel(every)
            BubbleFrequency.RANDOM ->
                tr("Random · $minimum–$maximum min", "Al azar · $minimum–$maximum min")
        }

    fun inWindow(minute: Int) = LocalMinuteWindow.contains(from, until, minute)
}

/** Whole hours read like the hourly alarms: "Every hour", "Every 2 h". */
internal fun everyLabel(minutes: Int) =
    when {
        minutes == 60 -> tr("Every hour", "Cada hora")
        minutes % 60 == 0 -> tr("Every ${minutes / 60} h", "Cada ${minutes / 60} h")
        else -> tr("Every $minutes min", "Cada $minutes min")
    }

data class BubbleHistory(
    val next: Long = 0,
    val shown: Long = 0,
    // A collision can give an upcoming reminder a later slot before it falls due.
    val reservedFrom: Long = 0,
) {
    internal val checkAt
        get() = reservedFrom.takeIf { it > 0 && it < next } ?: next

    /** A return from the background must count a missed occurrence at its original time. */
    internal fun checked(now: Long, eligible: Boolean): BubbleHistory {
        if (checkAt == next || now < checkAt) return this
        return BubbleHistory(if (eligible) next else checkAt, shown)
    }
}

data class BubbleTick(val history: BubbleHistory, val show: Boolean = false)

/** Test previews never enter this clock. No missed appearance is replayed on unlock. */
object BubblePolicy {
    const val MINUTE = 60000L
    const val GRACE = 5000L

    fun evaluate(
        rule: BubbleRule,
        old: BubbleHistory,
        now: Long,
        eligible: Boolean,
        zone: ZoneId = ZoneId.systemDefault(),
        random: Random = Random.Default,
    ): BubbleTick {
        if (!rule.enabled || !rule.valid) return BubbleTick(BubbleHistory(shown = old.shown))
        fun inside(at: Long): Boolean {
            val local = Instant.ofEpochMilli(at).atZone(zone)
            return rule.inWindow(local.hour * 60 + local.minute)
        }
        fun plan(base: Long): Long {
            val gap =
                when (rule.frequency) {
                    BubbleFrequency.FIXED -> rule.every * MINUTE
                    BubbleFrequency.RANDOM ->
                        random.nextInt(rule.minimum * 60, rule.maximum * 60 + 1) * 1000L
                }
            val target = base + gap
            if (inside(target)) return target
            // If a gap runs into quiet hours, use the next opening. Never shorten a gap
            // to force a bubble into the last few seconds of a window.
            // Legacy bubbles also support short display windows and all-day reminders.
            if ((rule.until - rule.from + 1440) % 1440 >= 60)
                return LocalMinuteWindow(rule.until, rule.from).nextOpening(target, zone)
            val local = Instant.ofEpochMilli(target).atZone(zone)
            var date = local.toLocalDate()
            repeat(3) {
                val opening =
                    date
                        .atTime(rule.from / 60, rule.from % 60)
                        .atZone(zone)
                        .toInstant()
                        .toEpochMilli()
                if (opening >= target && inside(opening)) return opening
                date = date.plusDays(1)
            }
            return target
        }
        val due = old.next
        if (due <= 0 || due > now + 72 * 60 * MINUTE || old.shown > now || !inside(due))
            return BubbleTick(BubbleHistory(plan(now), old.shown.coerceAtMost(now)))
        if (now < due) return BubbleTick(old)
        val fresh = now - due <= GRACE
        val show = fresh && eligible && inside(now)
        // Preserve a fixed cadence through normal timer jitter, but skip stale opportunities.
        val base = if (fresh && rule.frequency == BubbleFrequency.FIXED) due else now
        return BubbleTick(BubbleHistory(plan(base), if (show) now else old.shown), show)
    }
}

/**
 * Screen state only. No app identifier is read or saved. Hidden system bars mean a game, video or
 * other full-screen view, which pauses bubbles unless the person allows them there.
 */
internal data class BubbleScreen(
    val interactive: Boolean,
    val unlocked: Boolean,
    val inCall: Boolean,
    val ringing: Boolean,
    val barsVisible: Boolean,
    val typing: Boolean,
    val pauseFullScreen: Boolean = true,
) {
    val safe
        get() =
            interactive &&
                unlocked &&
                !inCall &&
                !ringing &&
                (barsVisible || !pauseFullScreen) &&
                !typing
}
