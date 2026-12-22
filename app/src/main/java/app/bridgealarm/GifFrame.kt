package app.bridgealarm

/**
 * Check one LZW stream without allocating an image. Each dictionary entry is a sequence of earlier
 * colors plus one more color. Lengths suffice to check that it fills the frame exactly. Android
 * still handles interlace, compositing and rendering.
 */
internal class GifFrame(private val minimum: Int, private val colors: Int, pixels: Int) {
    private val clear = 1 shl minimum
    private val end = clear + 1
    private val lengths = IntArray(4096)
    private var available = end + 1
    private var width = minimum + 1
    private var previousLength = 0
    private var remaining = pixels
    private var finished = false
    private var bits = 0
    private var pending = 0

    /** Returns how many leading bytes of this block belong to the image, up to its end code. */
    fun feed(block: ByteArray, size: Int): Int {
        for (index in 0 until size) {
            if (finished) return index
            pending = pending or ((block[index].toInt() and 255) shl bits)
            bits += 8
            while (bits >= width && !finished) {
                val code = pending and ((1 shl width) - 1)
                pending = pending ushr width
                bits -= width
                when (code) {
                    clear -> {
                        available = end + 1
                        width = minimum + 1
                        previousLength = 0
                    }
                    end -> finished = true
                    else -> count(code)
                }
            }
        }
        return size
    }

    private fun count(code: Int) {
        val length =
            when {
                code < clear -> {
                    require(code < colors)
                    1
                }
                code < available -> lengths[code]
                // The decoder can encounter the next entry one step before adding it.
                code == available && previousLength > 0 -> previousLength + 1
                else -> throw IllegalArgumentException("Undefined GIF code")
            }
        remaining -= length
        require(remaining >= 0)
        if (previousLength > 0 && available < lengths.size) {
            lengths[available++] = previousLength + 1
            if (width < 12 && available == (1 shl width)) width++
        }
        previousLength = length
    }

    fun finish() = require(finished && remaining == 0)
}
