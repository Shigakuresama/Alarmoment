package app.bridgealarm

import android.content.res.Resources
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.lang.ref.SoftReference
import kotlin.math.roundToInt

/** Draw just one cell of a shared illustration sheet. No decoded bitmaps per menu row. */
internal enum class Artwork(val cell: Int, val character: Boolean = false) {
    CLOCK(0),
    CALENDAR(1),
    PEOPLE(2),
    GEAR(3),
    BUBBLES(4),
    NOTES(5),
    SCENE(6),
    CLOUD(7),
    STARS(8),
    WRITE(0, true),
    LOCK(1, true),
    NUMBERS(2, true),
    DICE(3, true),
    PUZZLE(4, true),
    CAMERA(5, true),
    QR(6, true),
    PAIRS(7, true),
    NAP(8, true),
}

private object Sheets {
    private val cache = mutableMapOf<Boolean, SoftReference<ImageBitmap>>()

    @Synchronized
    fun get(res: Resources, animals: Boolean): ImageBitmap {
        cache[animals]?.get()?.let {
            return it
        }
        val source = if (animals) R.drawable.challenge_atlas else R.drawable.tool_atlas
        val image = BitmapFactory.decodeResource(res, source).asImageBitmap()
        cache[animals] = SoftReference(image)
        return image
    }
}

@Composable
internal fun Illustration(art: Artwork, modifier: Modifier) {
    val resources = LocalResources.current
    val sheet = remember(art.character) { Sheets.get(resources, art.character) }
    // The wider red panda in the middle column has an asymmetric gutter.
    val edges = if (art.character) intArrayOf(0, 404, 831, 1254) else intArrayOf(0, 418, 836, 1254)
    val col = art.cell % 3
    val origin = IntOffset(edges[col], art.cell / 3 * 418)
    val cell = IntSize(edges[col + 1] - edges[col], 418)
    Canvas(modifier) {
        val ratio = minOf(size.width / cell.width, size.height / cell.height)
        val w = (cell.width * ratio).roundToInt()
        val h = (cell.height * ratio).roundToInt()
        if (w > 0 && h > 0)
            drawImage(
                sheet,
                origin,
                cell,
                dstOffset = IntOffset((size.width.toInt() - w) / 2, (size.height.toInt() - h) / 2),
                dstSize = IntSize(w, h),
                filterQuality = FilterQuality.Medium,
            )
    }
}

internal val Destination.art: Artwork
    get() =
        when (this) {
            Destination.ALARMS -> Artwork.CLOCK
            Destination.CALENDARS -> Artwork.CALENDAR
            Destination.GROUPS -> Artwork.PEOPLE
            Destination.SETTINGS -> Artwork.GEAR
            Destination.SOUNDS -> Artwork.NOTES
            Destination.FACE -> Artwork.SCENE
            Destination.CHALLENGES -> Artwork.PAIRS
            Destination.BUBBLES -> Artwork.BUBBLES
            Destination.TOOLS -> Artwork.PUZZLE
            Destination.ASSISTANT -> Artwork.STARS
            Destination.BACKUP -> Artwork.CLOUD
            Destination.GUIDES -> Artwork.WRITE
            Destination.SETUP -> Artwork.NAP
            Destination.ABOUT -> Artwork.LOCK
        }
