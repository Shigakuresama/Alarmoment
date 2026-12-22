package app.bridgealarm

import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class SceneGifTest {
    private fun gif(
        frames: Int = 2,
        left: Int = 0,
        delay: Int = 15,
        width: Int = 1,
        height: Int = 1,
        notes: Boolean = true,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun bytes(vararg values: Int) = values.forEach(out::write)
        fun word(n: Int) = bytes(n and 255, n shr 8)
        out.write("GIF89a".toByteArray())
        word(width)
        word(height)
        bytes(128, 0, 0, 85, 98, 178, 85, 145, 156)
        if (notes) {
            bytes(0x21, 0xfe, 6)
            out.write("author".toByteArray())
            bytes(0, 0x21, 0xff, 11)
            out.write("example.org".toByteArray())
            bytes(4, 1, 2, 3, 4, 0)
        }
        repeat(frames) { frame ->
            bytes(0x21, 0xf9, 4, 4)
            word(delay)
            bytes(0, 0, 0x2c)
            word(left)
            word(0)
            word(1)
            word(1)
            bytes(0, 2, 2, if (frame % 2 == 0) 0x44 else 0x4c, 1, 0)
        }
        bytes(0x3b)
        if (notes) out.write("secret footer".toByteArray())
        return out.toByteArray()
    }

    private fun clean(bytes: ByteArray) = SceneGif(bytes.inputStream()).clean()

    @Test
    fun keepsImageBlocksAndDropsCommentsApplicationsAndTrailingData() {
        assertArrayEquals(gif(notes = false), clean(gif()))
        assertArrayEquals(gif(notes = false, frames = 1), clean(gif(frames = 1)))
        assertArrayEquals(gif(notes = false, delay = 5), clean(gif(delay = 1)))
        assertArrayEquals(gif(notes = false, delay = 1000), clean(gif(delay = 65535)))
        assertArrayEquals(gif(notes = false, frames = 180), clean(gif(frames = 180)))
    }

    @Test
    fun invalidOrOverBudgetClipsCannotReplaceAStoredBackground() {
        for (invalid in
            listOf(
                gif(frames = 0),
                gif(frames = 181),
                gif(width = 1441),
                gif(width = 1400, height = 1300),
                gif(width = 1000, height = 1000, frames = 109),
                gif(left = 1),
                gif(width = 0),
                gif(height = 0),
                gif().copyOf(38),
                gif().apply { this[0] = 0 },
            )) assertTrue(runCatching { clean(invalid) }.isFailure)
    }

    @Test
    fun rejectIncompleteImageDataEvenAfterAValidFirstFrame() {
        val clip = gif(notes = false)
        val noEnd = clip.clone().apply { this[lastIndex - 2] = 0 }
        val missingColor = clip.clone().apply { this[lastIndex - 3] = 0x54 }
        val wrongWidth = gif(notes = false, width = 2).apply { this[lastIndex - 10] = 2 }
        for (invalid in listOf(noEnd, missingColor, wrongWidth)) {
            assertThrows(IllegalArgumentException::class.java) { clean(invalid) }
        }
    }

    @Test
    fun paddingAfterTheEndMarkerIsDroppedRatherThanRefused() {
        // ffmpeg can leave a byte after the end code. Android plays such a file normally.
        val clip = gif(notes = false, frames = 1)
        val sameBlock = clip.copyOf(clip.size - 5) + byteArrayOf(3, 0x44, 1, 0, 0, 0x3b)
        val laterBlock = clip.copyOf(clip.size - 2) + byteArrayOf(2, 7, 7, 0, 0x3b)
        assertArrayEquals(clip, clean(sameBlock))
        assertArrayEquals(clip, clean(laterBlock))
    }

    @Test
    fun codesCanCrossDataSubBlocks() {
        val clip = gif(notes = false)
        val split = clip.copyOf(clip.size - 5) + byteArrayOf(1, 0x4c, 1, 1, 0, 0x3b)
        assertArrayEquals(split, clean(split))
    }

    @Test
    fun changesCodeWidthAndHandlesAnEarlyDictionaryReset() {
        // Widths change from 3 to 4 and back. Codes 6 and 8 expand to two and three pixels.
        val clip = gif(notes = false, frames = 1, width = 8)
        clip[clip.lastIndex - 10] = 8
        val full =
            clip.copyOf(clip.size - 5) +
                byteArrayOf(4, 68, 0x8c.toByte(), 0x84.toByte(), 2, 0, 0x3b)
        assertArrayEquals(full, clean(full))
    }

    @Test
    fun anEndlessCommentCannotExceedTheImportBudget() {
        val prefix = gif().copyOf(21)
        val stream =
            object : InputStream() {
                var read = 0

                override fun read(): Int =
                    if (read < prefix.size) prefix[read++].toInt() and 255
                    else {
                        read++
                        255
                    }
            }
        assertTrue(runCatching { SceneGif(stream).clean() }.isFailure)
        assertTrue(stream.read <= SceneGif.MAX_BYTES + 8192)
    }
}
