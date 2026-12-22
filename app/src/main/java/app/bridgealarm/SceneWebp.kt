package app.bridgealarm

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream

/**
 * The clip in [source] without its metadata, or null for a picture that doesn't move. Go by the
 * contents: many sites save an animated WebP as a "GIF", and a file can carry the wrong type.
 */
internal fun cleanClip(source: InputStream): ByteArray? {
    val input = source.buffered()
    input.mark(12)
    val start = ByteArray(12)
    var size = 0
    while (size < start.size) {
        val read = input.read(start, size, start.size - size)
        if (read < 0) break
        size += read
    }
    input.reset()
    val name = String(start, 0, size, Charsets.ISO_8859_1)
    return when {
        name.startsWith("GIF8") -> SceneGif(input).clean()
        name.startsWith("RIFF") && name.endsWith("WEBP") -> SceneWebp(input).clean()
        else -> null
    }
}

/**
 * Keep an animated WebP's frames, places and timing only. Check every frame before import, with the
 * limits of a GIF. Discard camera details, color profiles, unknown chunks and trailing bytes.
 */
internal class SceneWebp(source: InputStream) {
    private class Chunk(val id: String, val data: ByteArray, val from: Int, val size: Int) {
        fun byte(offset: Int): Int {
            require(offset in 0 until size)
            return data[from + offset].toInt() and 255
        }

        fun number(offset: Int, bytes: Int = 3) =
            (0 until bytes).sumOf { byte(offset + it) shl (8 * it) }
    }

    private val input = DataInputStream(source.buffered())
    private val output = ByteArrayOutputStream()
    private var remaining = HEADER

    private fun bytes(count: Int): ByteArray {
        require(count in 0..remaining)
        remaining -= count
        return ByteArray(count).also(input::readFully)
    }

    /** Reads one chunk and its padding. The caller has checked that a chunk header is left. */
    private fun chunk(): Chunk {
        val head = Chunk("", bytes(8), 0, 8)
        // The top bit would make the size negative. No accepted file is that long.
        val size = head.number(4, 4)
        val data = bytes(size)
        bytes(size and 1)
        return Chunk(String(head.data, 0, 4, Charsets.ISO_8859_1), data, 0, size)
    }

    private fun ByteArrayOutputStream.number(value: Int, bytes: Int) =
        repeat(bytes) { write(value shr (8 * it)) }

    private fun ByteArrayOutputStream.chunk(id: String, data: ByteArray, from: Int, size: Int) {
        write(id.toByteArray(Charsets.ISO_8859_1))
        number(size, 4)
        write(data, from, size)
        if (size and 1 == 1) write(0)
    }

    private fun ByteArrayOutputStream.chunk(id: String, body: ByteArrayOutputStream) =
        chunk(id, body.toByteArray(), 0, body.size())

    /** The picture inside a frame must be exactly as large as the frame says. */
    private fun Chunk.pictureIs(width: Int, height: Int): Boolean {
        if (id == "VP8L") {
            val sizes = number(1, 4)
            return byte(0) == 0x2f &&
                (sizes and 0x3fff) + 1 == width &&
                ((sizes shr 14) and 0x3fff) + 1 == height &&
                sizes ushr 29 == 0
        }
        return byte(0) and 1 == 0 &&
            number(3) == 0x2a019d &&
            number(6, 2) and 0x3fff == width &&
            number(8, 2) and 0x3fff == height
    }

    private fun frame(source: Chunk, canvasWidth: Int, canvasHeight: Int) {
        val width = source.number(6) + 1
        val height = source.number(9) + 1
        require(width <= canvasWidth - 2 * source.number(0))
        require(height <= canvasHeight - 2 * source.number(3))
        val clean = ByteArrayOutputStream()
        clean.write(source.data, 0, 12)
        clean.number(source.number(12).coerceIn(50, 10_000), 3)
        clean.write(source.byte(15) and 3)
        var next = 16
        var alpha = false
        while (true) {
            val size = source.number(next + 4, 4)
            require(size in 0..source.size - next - 8)
            val part =
                Chunk(
                    String(source.data, next, 4, Charsets.ISO_8859_1),
                    source.data,
                    next + 8,
                    size,
                )
            when (part.id) {
                "ALPH" -> require(!alpha)
                // A lossless picture carries its own transparency.
                "VP8L" -> require(!alpha && part.pictureIs(width, height))
                "VP8 " -> require(part.pictureIs(width, height))
                else -> throw IllegalArgumentException("Unexpected WebP frame")
            }
            clean.chunk(part.id, part.data, part.from, part.size)
            // Anything after the picture is a note some editors leave. It isn't copied.
            if (part.id != "ALPH") break
            alpha = true
            next += 8 + size + (size and 1)
        }
        output.chunk("ANMF", clean)
    }

    /** Null when the file holds a single picture. Android opens those itself, at any size. */
    fun clean(): ByteArray? {
        val head = Chunk("", bytes(12), 0, 12)
        val size = head.number(4, 4)
        remaining = 8
        val first = Chunk("", bytes(8), 0, 8)
        if (String(first.data, 0, 4, Charsets.ISO_8859_1) != "VP8X") return null
        remaining = 10
        val canvas = Chunk("VP8X", bytes(10), 0, 10)
        if (canvas.byte(0) and ANIMATED == 0) return null
        require(first.number(4, 4) == 10 && size in 0..SceneGif.MAX_BYTES - 8)
        remaining = size - 22
        val width = canvas.number(4) + 1
        val height = canvas.number(7) + 1
        require(width <= SceneGif.MAX_EDGE && height <= SceneGif.MAX_EDGE)
        require(width * height <= SceneGif.MAX_PIXELS)
        var frames = 0
        var started = false
        while (remaining >= 8) {
            val next = chunk()
            when (next.id) {
                "ANIM" -> {
                    require(!started && next.size == 6)
                    started = true
                    val loop = ByteArrayOutputStream()
                    loop.write(next.data, 0, 4)
                    loop.number(0, 2)
                    output.chunk("ANIM", loop)
                }
                "ANMF" -> {
                    frames++
                    require(started && frames <= SceneGif.MAX_FRAMES)
                    require(width.toLong() * height * frames <= SceneGif.MAX_WORK)
                    frame(next, width, height)
                }
            }
        }
        require(frames >= 1)
        val clean = ByteArrayOutputStream()
        clean.write("RIFF".toByteArray())
        clean.number(4 + 18 + output.size(), 4)
        clean.write("WEBPVP8X".toByteArray())
        clean.number(10, 4)
        clean.number(canvas.byte(0) and (ANIMATED or SEE_THROUGH), 4)
        clean.write(canvas.data, 4, 6)
        output.writeTo(clean)
        return clean.toByteArray()
    }

    private companion object {
        const val HEADER = 12
        const val ANIMATED = 0x02
        const val SEE_THROUGH = 0x10
    }
}
