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

// Each edge sits in a transparent gutter. The artwork isn't evenly spaced on every sheet.
internal enum class ArtSheet(
    val resource: Int,
    private val x: IntArray = intArrayOf(0, 418, 836, 1254),
    private val y: IntArray = intArrayOf(0, 418, 836, 1254),
    val sample: Int = 1,
) {
    TOOLS(R.drawable.tool_atlas),
    CHARACTERS(R.drawable.challenge_atlas, x = intArrayOf(0, 404, 831, 1254)),
    CATEGORIES(
        R.drawable.category_atlas,
        x = intArrayOf(0, 316, 632, 928, 1254),
        y = intArrayOf(24, 350, 624, 930, 1236),
        sample = 2,
    );

    fun origin(cell: Int) =
        IntOffset(x[cell % x.lastIndex] / sample, y[cell / x.lastIndex] / sample)

    fun size(cell: Int): IntSize {
        val col = cell % x.lastIndex
        val row = cell / x.lastIndex
        return IntSize((x[col + 1] - x[col]) / sample, (y[row + 1] - y[row]) / sample)
    }
}

internal enum class Artwork(val cell: Int, val sheet: ArtSheet = ArtSheet.TOOLS) {
    DISMISS(0),
    CLOCK(0),
    CALENDAR(1),
    PEOPLE(2),
    GEAR(3),
    BUBBLES(4),
    NOTES(5),
    SCENE(6),
    CLOUD(7),
    STARS(8),
    WRITE(0, ArtSheet.CHARACTERS),
    LOCK(1, ArtSheet.CHARACTERS),
    NUMBERS(2, ArtSheet.CHARACTERS),
    DICE(3, ArtSheet.CHARACTERS),
    PUZZLE(4, ArtSheet.CHARACTERS),
    CAMERA(5, ArtSheet.CHARACTERS),
    QR(6, ArtSheet.CHARACTERS),
    PAIRS(7, ArtSheet.CHARACTERS),
    NAP(8, ArtSheet.CHARACTERS),
    WORK(0, ArtSheet.CATEGORIES),
    SUN(1, ArtSheet.CATEGORIES),
    HOME(2, ArtSheet.CATEGORIES),
    HEALTH(3, ArtSheet.CATEGORIES),
    TRAVEL(4, ArtSheet.CATEGORIES),
    STUDY(5, ArtSheet.CATEGORIES),
    LEAF(6, ArtSheet.CATEGORIES),
    SPORT(7, ArtSheet.CATEGORIES),
    MOON(8, ArtSheet.CATEGORIES),
    COFFEE(9, ArtSheet.CATEGORIES),
    PAW(10, ArtSheet.CATEGORIES),
    PAINT(11, ArtSheet.CATEGORIES),
    CAR(12, ArtSheet.CATEGORIES),
    GAME(13, ArtSheet.CATEGORIES),
    WATER(14, ArtSheet.CATEGORIES),
    GIFT(15, ArtSheet.CATEGORIES);

    val origin = sheet.origin(cell)
    val size = sheet.size(cell)
}

private object Sheets {
    private val cache = mutableMapOf<ArtSheet, SoftReference<ImageBitmap>>()

    @Synchronized
    fun get(res: Resources, sheet: ArtSheet): ImageBitmap {
        cache[sheet]?.get()?.let {
            return it
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sheet.sample }
        val image = BitmapFactory.decodeResource(res, sheet.resource, options).asImageBitmap()
        cache[sheet] = SoftReference(image)
        return image
    }
}

/** Draw just one cell of a shared illustration sheet. No decoded bitmaps per menu row. */
@Composable
internal fun Illustration(art: Artwork, modifier: Modifier) {
    if (art == Artwork.DISMISS) {
        val color = androidx.compose.material3.MaterialTheme.colorScheme.primary
        Canvas(modifier) {
            val radius = size.minDimension * .39f
            drawCircle(color.copy(alpha = .14f), radius)
            drawCircle(color, radius, style = androidx.compose.ui.graphics.drawscope.Stroke(radius * .09f))
            val side = radius * .85f
            drawRoundRect(color, center - androidx.compose.ui.geometry.Offset(side / 2, side / 2),
                androidx.compose.ui.geometry.Size(side, side), androidx.compose.ui.geometry.CornerRadius(side / 5))
        }
        return
    }
    val resources = LocalResources.current
    val sheet = remember(art.sheet, resources) { Sheets.get(resources, art.sheet) }
    val cell = art.size
    Canvas(modifier) {
        val ratio = minOf(size.width / cell.width, size.height / cell.height)
        val w = (cell.width * ratio).roundToInt()
        val h = (cell.height * ratio).roundToInt()
        if (w > 0 && h > 0)
            drawImage(
                sheet,
                art.origin,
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
            Destination.ASSISTANT -> Artwork.STARS
            Destination.BACKUP -> Artwork.CLOUD
            Destination.GUIDES -> Artwork.WRITE
            Destination.TIPS -> Artwork.SUN
            Destination.SETUP -> Artwork.NAP
            Destination.ABOUT -> Artwork.LOCK
        }
