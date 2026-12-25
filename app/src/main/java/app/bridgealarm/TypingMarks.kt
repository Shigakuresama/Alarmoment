package app.bridgealarm

import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextDecoration
import java.text.BreakIterator

/** Whether a letter of the text to copy has been typed yet, and how. */
internal enum class LetterMark {
    WAITING,
    RIGHT,
    WRONG,
}

/** One letter as the person sees it: an accent or an emoji sequence is never split. */
private fun letters(text: String): List<String> {
    val iterator = BreakIterator.getCharacterInstance().apply { setText(text) }
    val found = mutableListOf<String>()
    var start = iterator.first()
    var end = iterator.next()
    while (end != BreakIterator.DONE) {
        found += text.substring(start, end)
        start = end
        end = iterator.next()
    }
    return found
}

/**
 * Compares what is typed with [expected], letter by letter, by the same rules that accept the
 * answer. Leading spaces are ignored because the answer ignores them too. Typing past the end
 * marks the last letter, so a finished-looking phrase never hides why it isn't accepted.
 */
internal fun letterMarks(typed: String, expected: String): List<LetterMark> {
    val target = letters(expected)
    val input = letters(TypedPhrase.cluster(typed).trimStart())
    val marks =
        target.mapIndexed { index, letter ->
            when {
                index >= input.size -> LetterMark.WAITING
                TypedPhrase.cluster(letter) == input[index] -> LetterMark.RIGHT
                else -> LetterMark.WRONG
            }
        }
    val extra = input.drop(target.size).any { it.isNotBlank() }
    return if (extra && marks.isNotEmpty()) marks.dropLast(1) + LetterMark.WRONG else marks
}

/** Green and red that stay readable on this panel. A wrong letter sits on its own tile. */
internal data class LetterColors(val right: Color, val wrong: Color, val wrongTile: Color)

internal fun letterColors(panel: Color) =
    if (panel.luminance() > .5f)
        LetterColors(Color(0xff17683a), Color(0xffa81a12), Color(0xfffbd9d6))
    else LetterColors(Color(0xff8be8ae), Color(0xffff7b72), Color(0xff4b1015))

/** [expected] with each typed letter in green or red. */
internal fun markedText(typed: String, expected: String, tones: LetterColors): AnnotatedString {
    val marks = letterMarks(typed, expected)
    val right = SpanStyle(color = tones.right)
    // The tile and the line mark a wrong space, and tell red from green without the color.
    val wrong =
        SpanStyle(
            color = tones.wrong,
            background = tones.wrongTile,
            textDecoration = TextDecoration.Underline,
        )
    return buildAnnotatedString {
        letters(expected).forEachIndexed { index, letter ->
            when (marks[index]) {
                LetterMark.WAITING -> append(letter)
                LetterMark.RIGHT -> withStyle(right) { append(letter) }
                LetterMark.WRONG -> withStyle(wrong) { append(letter) }
            }
        }
    }
}
