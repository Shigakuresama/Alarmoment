package app.bridgealarm

/**
 * Ready-made looks for a bubble reminder. A preset only writes the visual fields below. It never
 * touches the text, schedule, persistent circle or its position, and no preset id is saved: the
 * editor derives the selected preset (or "Custom") from the reminder's own fields, so the two can
 * never disagree.
 */
enum class BubblePreset(
    val color: BubbleColor,
    val size: BubbleSize,
    val font: BubbleFont,
    val effect: BubbleEffect,
    val opacity: Int,
    val textOpacity: Int,
    val direction: BubbleDirection,
    val speedPercent: Int,
) {
    HIGH_CONTRAST(
        BubbleColor.NIGHT,
        BubbleSize.LARGE,
        BubbleFont.SYSTEM,
        BubbleEffect.PLAIN,
        opacity = 100,
        textOpacity = 100,
        BubbleDirection.STILL,
        speedPercent = BubblePresetSpeed.NORMAL,
    ),
    SOFT_PILL(
        BubbleColor.OCEAN,
        BubbleSize.MEDIUM,
        BubbleFont.SYSTEM,
        BubbleEffect.PLAIN,
        opacity = 75,
        textOpacity = 95,
        BubbleDirection.UP,
        speedPercent = BubblePresetSpeed.SLOW,
    ),
    MINIMAL_CORNER(
        // There is no Sand color. Sunset is the closest warm, understated tone.
        BubbleColor.SUNSET,
        BubbleSize.SMALL,
        BubbleFont.MONO,
        BubbleEffect.PLAIN,
        opacity = 70,
        textOpacity = 90,
        BubbleDirection.STILL,
        speedPercent = BubblePresetSpeed.SLOW,
    ),
    PLAYFUL(
        BubbleColor.BERRY,
        BubbleSize.MEDIUM,
        BubbleFont.BOOK,
        BubbleEffect.PULSE,
        opacity = 80,
        textOpacity = 100,
        BubbleDirection.MIX,
        speedPercent = BubblePresetSpeed.NORMAL,
    );

    fun label() =
        when (this) {
            HIGH_CONTRAST -> tr("High contrast", "Alto contraste")
            SOFT_PILL -> tr("Soft pill", "Píldora suave")
            MINIMAL_CORNER -> tr("Minimal corner", "Esquina mínima")
            PLAYFUL -> tr("Playful", "Divertido")
        }

    fun summary() =
        when (this) {
            HIGH_CONTRAST -> tr("Bold & crisp", "Nítido y legible")
            SOFT_PILL -> tr("Calm & gentle", "Suave y discreto")
            MINIMAL_CORNER -> tr("Compact & still", "Pequeño y fijo")
            PLAYFUL -> tr("Bright & lively", "Vivo y animado")
        }

    /** Applies only the look. Text, timing, enabled, persistent and position stay as they are. */
    fun applyTo(rule: BubbleRule) =
        rule.copy(
            shape = BubbleShape.CARD,
            light = BubbleLight.OFF,
            color = color,
            size = size,
            font = font,
            effect = effect,
            opacity = opacity,
            textOpacity = textOpacity,
            direction = direction,
            speedPercent = speedPercent,
        )

    fun matches(rule: BubbleRule) =
        rule.shape == BubbleShape.CARD &&
            rule.light == BubbleLight.OFF &&
            rule.color == color &&
            rule.size == size &&
            rule.font == font &&
            rule.effect == effect &&
            rule.opacity == opacity &&
            rule.textOpacity == textOpacity &&
            rule.direction == direction &&
            rule.speedPercent == speedPercent

    companion object {
        /** Brand-new reminders start here. Saved reminders keep every field they already have. */
        val DEFAULT = SOFT_PILL

        /** The preset this look equals exactly, or null when the person customized it. */
        fun of(rule: BubbleRule) = entries.firstOrNull { it.matches(rule) }
    }
}

/** Speeds on the existing Animation speed slider (50–200 %, steps of 25). */
internal object BubblePresetSpeed {
    const val SLOW = 75
    const val NORMAL = 100
}

/** The starting point for a reminder that has never been saved. */
internal fun newBubbleRule() = BubblePreset.DEFAULT.applyTo(BubbleRule())
