package app.bridgealarm

import org.junit.Assert.assertTrue

/** Learn each card from what the UI reveals. The final match immediately closes the board. */
internal fun matchVisiblePairs(
    turn: (Int) -> String,
    finish: (Int) -> Unit,
    waitForTurn: (first: Int, matched: Boolean, count: Int) -> Unit,
) {
    val faces = mutableMapOf<Int, String>()
    val remaining = (1..6).toMutableList()
    var moves = 0
    while (remaining.isNotEmpty()) {
        assertTrue("No progress matching cards", ++moves <= 8)
        val first = remaining.find { it !in faces } ?: remaining.first()
        faces[first] = turn(first)
        val second =
            remaining.firstOrNull { it != first && faces[it] == faces[first] }
                ?: remaining.firstOrNull { it !in faces }
                ?: remaining.first { it != first }
        if (remaining.size == 2) {
            finish(second)
            break
        }
        faces[second] = turn(second)
        val matched = faces[first] == faces[second]
        if (matched) {
            remaining.remove(first)
            remaining.remove(second)
        }
        waitForTurn(first, matched, (6 - remaining.size) / 2)
    }
    assertTrue(faces.values.any { it.contains("capybara", ignoreCase = true) })
    assertTrue(faces.values.any { it.contains("Red panda") })
}
