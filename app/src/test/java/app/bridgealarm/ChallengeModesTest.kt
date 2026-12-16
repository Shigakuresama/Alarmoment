package app.bridgealarm

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class ChallengeModesTest {
    @Test
    fun newModesAreAvailableWithoutPurchaseAndRandomNeverStartsACamera() {
        for (task in Task.entries) {
            assertTrue(
                Policy.canConfigure(Access.FREE, Source("work", Mode.TIMED, 900, task), null),
            )
        }
        assertEquals(Task.entries.size, Task.entries.map { it.art }.distinct().size)
        repeat(32) { assertTrue(Task.RANDOM.stages().single() in Task.basics) }
    }

    @Test
    fun mathHasExactUnsignedIntegerAnswers() {
        val operators = mutableSetOf<String>()
        repeat(256) {
            val puzzle = Challenges.create(Task.MATH, "test")
            val (x, op, y) = puzzle.question.split(" ")
            operators.add(op)
            val a = x.toInt()
            val b = y.toInt()
            val solution =
                when (op) {
                    "+" -> a + b
                    "−" -> a - b
                    "×" -> a * b
                    "÷" -> {
                        assertEquals(0, a % b)
                        a / b
                    }
                    else -> error(op)
                }
            assertTrue(solution > 0)
            assertTrue(puzzle.matches(solution.toString()))
            assertFalse(puzzle.matches((solution + 1).toString()))
        }
        assertEquals(4, operators.size)
    }

    @Test
    fun qrAnalysisAcceptsARealSymbolWithPaddedRowsAndRejectsEmptyFrames() {
        val w = 248
        val h = 252
        val stride = 256
        val start = 5
        val matrix = QRCodeWriter().encode("Alarmoment practice", BarcodeFormat.QR_CODE, w, h)
        val buffer = ByteBuffer.allocate(start + stride * h)
        buffer.position(start)
        assertFalse(detectsQr(buffer, w, h, stride))
        for (y in 0 until h) for (x in 0 until w) buffer.put(
            start + y * stride + x,
            (if (matrix[x, y]) 0 else 255).toByte(),
        )
        assertTrue(detectsQr(buffer, w, h, stride))
        assertEquals(start, buffer.position())
        assertFalse(detectsQr(buffer, w, h, 10))
        assertFalse(detectsQr(buffer, w, h + 1, stride))
    }
}
