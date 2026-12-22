package app.bridgealarm

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

enum class BubbleShape(val side: Float, val top: Float, val bottom: Float = top) {
    CARD(0f, 0f),
    PILL(.15f, .15f),
    SPEECH(.04f, .04f, .24f),
    CLOUD(.15f, .22f, .15f),
    LEAF(.20f, .16f),
    TICKET(.10f, .04f),
    HEXAGON(.14f, .04f),
    BURST(.14f, .14f);

    fun label() =
        when (this) {
            CARD -> tr("Card", "Tarjeta")
            PILL -> tr("Pill", "Cápsula")
            SPEECH -> tr("Speech", "Diálogo")
            CLOUD -> tr("Cloud", "Nube")
            LEAF -> tr("Leaf", "Hoja")
            TICKET -> tr("Ticket", "Entrada")
            HEXAGON -> tr("Hexagon", "Hexágono")
            BURST -> tr("Starburst", "Estallido")
        }
}

enum class BubbleLight(val surface: Boolean, val letters: Boolean) {
    OFF(false, false),
    BACKGROUND(true, false),
    TEXT(false, true),
    BOTH(true, true);

    fun label() =
        when (this) {
            OFF -> tr("Off", "No")
            BACKGROUND -> tr("Bubble", "Burbuja")
            TEXT -> tr("Text", "Texto")
            BOTH -> tr("Both", "Ambos")
        }
}

internal fun BubbleRule.lit(elapsedMs: Long, animate: Boolean): BubbleRule {
    if (light == BubbleLight.OFF) return this
    val time = elapsedMs % intervalMs
    val duration = minOf(intervalMs, 1200)
    val fraction =
        when {
            // Without animations the light stays on, so a faint reminder can still be read.
            !animate -> 1.0
            time >= duration -> return this
            else -> .5 - .5 * cos(2 * PI * time / duration)
        }
    fun rise(base: Int) = base + ((80 - base).coerceAtLeast(0) * fraction).roundToInt()
    return copy(
        opacity = if (light.surface) rise(opacity) else opacity,
        textOpacity = if (light.letters) rise(shownTextOpacity) else textOpacity,
    )
}
