package app.bridgealarm

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream

/**
 * Keep the GIF palette, frame rectangles, timing and image data only. Check every frame before
 * import. Discard comments, text blocks, application extensions and trailing bytes from a picker
 * result.
 */
internal class SceneGif(source: InputStream) {
    private val input = DataInputStream(source.buffered())
    private val output = ByteArrayOutputStream()
    private val buffer = ByteArray(768)
    private var remaining = MAX_BYTES

    private fun read(): Int {
        require(remaining-- > 0)
        return input.readUnsignedByte()
    }

    private fun transfer(length: Int, keep: Boolean = true) {
        require(length <= remaining)
        remaining -= length
        input.readFully(buffer, 0, length)
        if (keep) output.write(buffer, 0, length)
    }

    private fun blocks(frame: GifFrame? = null) {
        while (true) {
            val length = read()
            if (length == 0) break
            transfer(length, keep = false)
            // ffmpeg can leave padding after the end code. Keep only the bytes the image uses.
            val used = frame?.feed(buffer, length) ?: 0
            if (used > 0) {
                output.write(used)
                output.write(buffer, 0, used)
            }
        }
        if (frame != null) {
            output.write(0)
            frame.finish()
        }
    }

    private fun palette(flags: Int, fallback: Int = 0): Int {
        if (flags and 0x80 == 0) return fallback
        val colors = 1 shl ((flags and 7) + 1)
        transfer(3 * colors)
        return colors
    }

    private fun word(offset: Int) =
        (buffer[offset].toInt() and 255) or ((buffer[offset + 1].toInt() and 255) shl 8)

    private fun control(): ByteArray {
        require(read() == 4)
        val flags = read()
        require((flags shr 2) and 7 <= 3)
        val delay = (read() or (read() shl 8)).coerceIn(5, 1000)
        val transparent = read()
        require(read() == 0)
        return byteArrayOf(
            0x21,
            0xf9.toByte(),
            4,
            (flags and 0x0d).toByte(),
            delay.toByte(),
            (delay shr 8).toByte(),
            transparent.toByte(),
            0,
        )
    }

    fun clean(): ByteArray {
        transfer(6, false)
        require(String(buffer, 0, 6, Charsets.US_ASCII) in listOf("GIF89a", "GIF87a"))
        output.write("GIF89a".toByteArray(Charsets.US_ASCII))
        transfer(7)
        val width = word(0)
        val height = word(2)
        require(width in 1..MAX_EDGE && height in 1..MAX_EDGE && width * height <= MAX_PIXELS)
        val globalColors = palette(buffer[4].toInt())
        var frames = 0
        var pending: ByteArray? = null
        while (true) {
            when (read()) {
                0x21 ->
                    when (read()) {
                        0xf9 -> pending = control()
                        0x01 -> {
                            pending = null
                            blocks()
                        }
                        else -> blocks()
                    }
                0x2c -> {
                    frames++
                    require(frames <= MAX_FRAMES && width.toLong() * height * frames <= MAX_WORK)
                    output.write(pending ?: DEFAULT_CONTROL)
                    pending = null
                    output.write(0x2c)
                    transfer(9)
                    require(word(4) in 1..(width - word(0)))
                    require(word(6) in 1..(height - word(2)))
                    val pixels = word(4) * word(6)
                    val colors = palette(buffer[8].toInt(), globalColors)
                    val codeSize = read()
                    require(codeSize in 2..8)
                    output.write(codeSize)
                    blocks(GifFrame(codeSize, colors, pixels))
                }
                0x3b -> {
                    require(frames >= 1 && output.size() < MAX_BYTES)
                    output.write(0x3b)
                    return output.toByteArray()
                }
                else -> throw IllegalArgumentException("Unexpected GIF block")
            }
        }
    }

    companion object {
        const val MAX_BYTES = 8 * 1024 * 1024
        const val MAX_EDGE = 1440
        const val MAX_PIXELS = 1_500_000
        const val MAX_FRAMES = 180
        private const val MAX_WORK = 108_000_000L
        private val DEFAULT_CONTROL = byteArrayOf(0x21, 0xf9.toByte(), 4, 0, 10, 0, 0, 0)
    }
}
