package app.bridgealarm

import org.json.JSONObject

/** A dragged position as fractions of the free screen area, so rotation keeps it on screen. */
internal data class DotSpot(val x: Float, val y: Float) {
    init {
        require(x in 0f..1f && y in 0f..1f)
    }
}

/** Which persistent bubbles are on screen. Saved so they survive the service restarting. */
internal object BubblePins {
    fun write(pins: Map<String, DotSpot?>): String =
        JSONObject()
            .apply {
                for ((id, spot) in pins)
                    put(
                        id,
                        spot?.let { JSONObject().put("x", it.x.toDouble()).put("y", it.y.toDouble()) }
                            ?: JSONObject.NULL,
                    )
            }
            .toString()

    fun read(text: String?): Map<String, DotSpot?> {
        if (text.isNullOrBlank()) return emptyMap()
        return runCatching {
                val saved = JSONObject(text)
                saved.keys().asSequence().associateWith { id ->
                    saved.optJSONObject(id)?.let { o ->
                        runCatching {
                                DotSpot(o.getDouble("x").toFloat(), o.getDouble("y").toFloat())
                            }
                            .getOrNull()
                    }
                }
            }
            .getOrDefault(emptyMap())
    }
}

/** The free part of the screen: inside system bars and cutouts, in pixels. */
internal data class DotArea(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width
        get() = right - left

    val height
        get() = bottom - top
}

internal data class DotPoint(val x: Int, val y: Int)

internal object DotLayout {
    private fun clamp(value: Int, low: Int, high: Int) = value.coerceIn(low, maxOf(low, high))

    /**
     * Where a collapsed bubble rests. Several at one position line up away from the nearest edge:
     * upward at the bottom, downward at the top, and alternately below and above in the middle
     * row. A full line wraps toward the middle of the screen instead of piling up.
     */
    fun origin(dock: BubbleDock, index: Int, area: DotArea, size: Int, gap: Int): DotPoint {
        val step = size + gap
        // The middle row fills both ways from the center, so count whole steps on each side.
        val perLine =
            maxOf(
                1,
                if (dock.row == 1) 1 + 2 * (maxOf(0, area.height - size) / 2 / step)
                else area.height / 2 / step,
            )
        val line = index / perLine
        val slot = index % perLine
        val inward =
            when (dock.column) {
                0 -> line * step
                2 -> -line * step
                else -> if (line % 2 == 1) (line + 1) / 2 * step else -line / 2 * step
            }
        val x =
            inward +
                when (dock.column) {
                    0 -> area.left
                    1 -> area.left + (area.width - size) / 2
                    else -> area.right - size
                }
        val y =
            when (dock.row) {
                0 -> area.top + slot * step
                1 -> {
                    val offset = (slot + 1) / 2 * step
                    area.top + (area.height - size) / 2 + if (slot % 2 == 1) offset else -offset
                }
                else -> area.bottom - size - slot * step
            }
        return DotPoint(clamp(x, area.left, area.right - size), clamp(y, area.top, area.bottom - size))
    }

    fun origin(spot: DotSpot, area: DotArea, size: Int) =
        DotPoint(
            area.left + (spot.x * maxOf(0, area.width - size)).toInt(),
            area.top + (spot.y * maxOf(0, area.height - size)).toInt(),
        )

    fun spot(point: DotPoint, area: DotArea, size: Int) =
        DotSpot(
            ((point.x - area.left).toFloat() / maxOf(1, area.width - size)).coerceIn(0f, 1f),
            ((point.y - area.top).toFloat() / maxOf(1, area.height - size)).coerceIn(0f, 1f),
        )

    /**
     * The open card grows from the circle toward the middle of the screen and always stays inside
     * the free area.
     */
    fun card(dot: DotPoint, size: Int, width: Int, height: Int, area: DotArea): DotPoint {
        val center = dot.x + size / 2
        val x =
            when {
                center < area.left + area.width / 3 -> dot.x
                center > area.right - area.width / 3 -> dot.x + size - width
                else -> center - width / 2
            }
        val y = if (dot.y + size / 2 > area.top + area.height / 2) dot.y + size - height else dot.y
        return DotPoint(clamp(x, area.left, area.right - width), clamp(y, area.top, area.bottom - height))
    }

    fun clampDot(point: DotPoint, area: DotArea, size: Int) =
        DotPoint(
            clamp(point.x, area.left, area.right - size),
            clamp(point.y, area.top, area.bottom - size),
        )
}

/** The first letter or digit, read as a whole character so letters outside the basic range work. */
internal fun bubbleLetter(text: String): String =
    text.codePoints().filter { Character.isLetterOrDigit(it) }.findFirst().let { found ->
        if (found.isPresent) String(Character.toChars(found.asInt)).uppercase() else "•"
    }
