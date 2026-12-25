package app.bridgealarm

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.isSpecified

/** True when a line ends inside a word instead of at a space, hyphen or dash. */
internal fun TextLayoutResult.splitsAWord(text: String): Boolean =
    (0 until lineCount - 1).any { line ->
        val end = getLineEnd(line)
        end in 1 until text.length &&
            !text[end - 1].isWhitespace() &&
            text[end - 1] !in "-–—" &&
            !text[end].isWhitespace()
    }

/**
 * A heading or button label that wraps only between words. With very large text on a narrow
 * phone a single long word ("recordatorio") can be wider than the space; Compose would then break
 * it in the middle. This shrinks the text in small steps, down to [minScale], until every word
 * fits whole, and draws nothing until it has settled so the broken version never flashes. A word
 * that can't fit even then, such as an address, keeps the size the person asked for. With
 * [maxLines], text that is too long ends in three dots.
 */
@Composable
internal fun WholeWords(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    minScale: Float = .6f,
    maxLines: Int = Int.MAX_VALUE,
) {
    var scale by remember(text, style) { mutableFloatStateOf(1f) }
    var settled by remember(text, style) { mutableStateOf(false) }
    val sized =
        if (scale == 1f || !style.fontSize.isSpecified) style
        else
            style.copy(
                fontSize = style.fontSize * scale,
                lineHeight =
                    if (style.lineHeight.isSpecified) style.lineHeight * scale
                    else style.lineHeight,
            )
    Text(
        text,
        modifier.drawWithContent { if (settled) drawContent() },
        color = color,
        fontWeight = fontWeight,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow =
            if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
        style = sized,
        onTextLayout = { result ->
            val longest = result.multiParagraph.intrinsics.minIntrinsicWidth / scale
            val room = result.layoutInput.constraints.maxWidth
            if (
                style.fontSize.isSpecified &&
                    scale > minScale &&
                    longest * minScale <= room &&
                    result.splitsAWord(text)
            )
                scale = (scale - .05f).coerceAtLeast(minScale)
            else settled = true
        },
    )
}
