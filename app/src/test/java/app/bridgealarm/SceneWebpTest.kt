package app.bridgealarm

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class SceneWebpTest {
    private fun hex(text: String) =
        text.filterNot { it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    // 8 × 8 pixels, lossless and lossy. The see-through one is 9 × 7 and has its own alpha chunk.
    private val lossless = hex("2f07c001000750c372d5b7ff8188e87f00")
    private val lossy =
        hex(
            "90 01 00 9d 01 2a 08 00 08 00 03 80 5a 25 a0 02 74 ba 00 03 98 00 f1 8e dd 8b b7 90 " +
                "dd 4f bf 7f c0 00",
        )
    private val alpha = hex("010750c088084444ff03")
    private val seeThrough =
        hex(
            "90 01 00 9d 01 2a 09 00 07 00 03 80 5a 25 a0 02 74 ba 00 03 98 00 fe d7 95 fd 0a 7d " +
                "9c 34 db ff 82 0b 8a 7e 29 ea 00 00",
        )

    private fun number(value: Int, bytes: Int) =
        ByteArray(bytes) { (value shr (8 * it)).toByte() }

    private fun chunk(id: String, vararg parts: ByteArray): ByteArray {
        val body = parts.fold(ByteArray(0)) { all, part -> all + part }
        return id.toByteArray() + number(body.size, 4) + body + ByteArray(body.size % 2)
    }

    private fun frame(
        image: ByteArray = chunk("VP8L", lossless),
        x: Int = 0,
        y: Int = 0,
        width: Int = 8,
        height: Int = 8,
        delay: Int = 80,
        flags: Int = 2,
    ) =
        chunk(
            "ANMF",
            number(x / 2, 3) + number(y / 2, 3) + number(width - 1, 3) + number(height - 1, 3),
            number(delay, 3) + flags.toByte(),
            image,
        )

    private fun webp(
        vararg chunks: ByteArray,
        width: Int = 8,
        height: Int = 8,
        flags: Int = 0x02,
        anim: ByteArray? = chunk("ANIM", number(-1, 4), number(0, 2)),
        before: ByteArray = ByteArray(0),
    ): ByteArray {
        val body = ByteArrayOutputStream()
        body.write("WEBP".toByteArray())
        body.write(
            chunk(
                "VP8X",
                byteArrayOf(flags.toByte(), 0, 0, 0),
                number(width - 1, 3),
                number(height - 1, 3),
            ),
        )
        body.write(before)
        if (anim != null) body.write(anim)
        chunks.forEach(body::write)
        return "RIFF".toByteArray() + number(body.size(), 4) + body.toByteArray()
    }

    private fun clean(bytes: ByteArray) = cleanClip(bytes.inputStream())

    @Test
    fun keepsTheFramesAndDropsMetadataAndTrailingData() {
        val plain = webp(frame(), frame(chunk("VP8 ", lossy)))
        assertArrayEquals(plain, clean(plain))
        val noted =
            webp(
                frame(chunk("VP8L", lossless) + chunk("NOTE", "secret".toByteArray())),
                frame(chunk("VP8 ", lossy)),
                chunk("EXIF", "camera".toByteArray()),
                chunk("XMP ", "author".toByteArray()),
                flags = 0x2e,
                before = chunk("ICCP", "profile".toByteArray()),
            ) + "secret footer".toByteArray()
        assertArrayEquals(plain, clean(noted))
    }

    @Test
    fun loopsForeverAndKeepsFrameTimesReasonable() {
        val once = chunk("ANIM", number(-1, 4), number(1, 2))
        assertArrayEquals(webp(frame(), frame()), clean(webp(frame(), frame(), anim = once)))
        assertArrayEquals(
            webp(frame(delay = 50), frame(delay = 10_000)),
            clean(webp(frame(delay = 0), frame(delay = 0xffffff))),
        )
    }

    @Test
    fun seeThroughFramesKeepTheirAlphaAndPlacement() {
        val image = chunk("ALPH", alpha) + chunk("VP8 ", seeThrough)
        val clip =
            webp(
                frame(image, width = 9, height = 7, flags = 0),
                frame(image, x = 2, y = 4, width = 9, height = 7, flags = 1),
                width = 11,
                height = 11,
                flags = 0x12,
            )
        assertArrayEquals(clip, clean(clip))
    }

    @Test
    fun onlyMovingPicturesAreClips() {
        val stills =
            listOf(
                "RIFF".toByteArray() + number(30, 4) + "WEBP".toByteArray() + chunk("VP8L", lossless),
                webp(chunk("VP8L", lossless), flags = 0, anim = null),
                hex("ffd8ffe000104a46494600"),
                "RIFF".toByteArray() + number(4, 4) + "WAVE".toByteArray(),
                ByteArray(0),
            )
        for (still in stills) assertNull(clean(still))
    }

    @Test
    fun aGifIsRecognizedByItsContents() {
        val gif = hex("4749463839610100010080000055 62b2 5591 9c 21f904040f000000 2c0000000001000100000202440100 3b")
        assertArrayEquals(SceneGif(gif.inputStream()).clean(), clean(gif))
    }

    @Test
    fun invalidOrOverBudgetClipsAreRefused() {
        val two = arrayOf(frame(), frame())
        val still = chunk("ANIM", number(-1, 4), number(0, 2))
        val invalid =
            mapOf(
                "no frames" to webp(),
                "no animation header" to webp(*two, anim = null),
                "late animation header" to webp(frame(), still, frame(), anim = null),
                "two animation headers" to webp(*two, before = still),
                "too many frames" to webp(*Array(181) { frame() }),
                "too wide" to webp(*two, width = 1441),
                "too many pixels" to webp(*two, width = 1400, height = 1300),
                "too much work" to webp(*Array(109) { frame() }, width = 1000, height = 1000),
                "frame outside" to webp(frame(), frame(x = 2)),
                "lossless size differs" to webp(frame(), frame(width = 6)),
                "lossy size differs" to webp(frame(chunk("VP8 ", lossy), height = 6)),
                "not a key frame" to
                    webp(frame(chunk("VP8 ", lossy.clone().apply { this[0] = 0x91.toByte() }))),
                "no picture" to webp(frame(ByteArray(0))),
                "unknown picture" to webp(frame(chunk("NOTE", lossless))),
                "alpha before lossless" to
                    webp(frame(chunk("ALPH", alpha) + chunk("VP8L", lossless))),
                "cut short" to webp(*two).let { it.copyOf(it.size - 9) },
                "frame longer than the file" to
                    webp(*two).apply { this[lastIndex - 45] = 0x7f },
            )
        for ((reason, file) in invalid)
            assertTrue(reason, runCatching { clean(file) }.isFailure)
        val big = webp(*two)
        number(SceneGif.MAX_BYTES + 1, 4).copyInto(big, 4)
        assertTrue(runCatching { clean(big) }.isFailure)
    }
}
