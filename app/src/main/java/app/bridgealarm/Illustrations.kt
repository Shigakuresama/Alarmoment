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

/** Three even cells of 320 pixels. */
private val NINE = intArrayOf(0, 320, 640, 960)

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
    ),
    // Shown small, so half the pixels are enough.
    ACTIONS(R.drawable.action_atlas, NINE, NINE, sample = 2),
    PHRASES(R.drawable.phrase_atlas, NINE, NINE, sample = 2),
    SETTINGS(R.drawable.setting_atlas, NINE, NINE, sample = 2),
    EXTRAS(R.drawable.extra_atlas, NINE, NINE),
    ALARMS(R.drawable.alarm_atlas, NINE, NINE);

    fun origin(cell: Int) =
        IntOffset(x[cell % x.lastIndex] / sample, y[cell / x.lastIndex] / sample)

    fun size(cell: Int): IntSize {
        val col = cell % x.lastIndex
        val row = cell / x.lastIndex
        return IntSize((x[col + 1] - x[col]) / sample, (y[row + 1] - y[row]) / sample)
    }
}

internal enum class Artwork(val cell: Int, val sheet: ArtSheet = ArtSheet.TOOLS) {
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
    GIFT(15, ArtSheet.CATEGORIES),
    PRACTICE(0, ArtSheet.ACTIONS),
    EXCLUDE(1, ArtSheet.ACTIONS),
    SKIP(2, ArtSheet.ACTIONS),
    PAUSE(3, ArtSheet.ACTIONS),
    PLAY(4, ArtSheet.ACTIONS),
    PAUSE_UNTIL(5, ArtSheet.ACTIONS),
    COPY(6, ArtSheet.ACTIONS),
    TRASH(7, ArtSheet.ACTIONS),
    PENCIL(8, ArtSheet.ACTIONS),
    TICKET(0, ArtSheet.PHRASES),
    NAME_TAG(1, ArtSheet.PHRASES),
    SHAPES(2, ArtSheet.PHRASES),
    PADLOCK(3, ArtSheet.PHRASES),
    AI_PEN(4, ArtSheet.PHRASES),
    NOTEBOOK(5, ArtSheet.PHRASES),
    GENTLE(6, ArtSheet.PHRASES),
    FUNNY(7, ArtSheet.PHRASES),
    WHISTLE(8, ArtSheet.PHRASES),
    SPEAKER(0, ArtSheet.SETTINGS),
    ROUTINE(1, ArtSheet.SETTINGS),
    PHONE_THEME(2, ArtSheet.SETTINGS),
    SEARCH(3, ArtSheet.SETTINGS),
    DONE(4, ArtSheet.SETTINGS),
    EVERYTHING(5, ArtSheet.SETTINGS),
    TAG(6, ArtSheet.SETTINGS),
    END_REPEAT(7, ArtSheet.SETTINGS),
    UNDO(8, ArtSheet.SETTINGS),
    CROWN(0, ArtSheet.EXTRAS),
    QUESTION(1, ArtSheet.EXTRAS),
    TROPHY(2, ArtSheet.EXTRAS),
    ROBOT(3, ArtSheet.EXTRAS),
    HEADPHONES(4, ArtSheet.EXTRAS),
    APP(5, ArtSheet.EXTRAS),
    GLOBE(6, ArtSheet.EXTRAS),
    FLASHLIGHT(7, ArtSheet.EXTRAS),
    MEGAPHONE(8, ArtSheet.EXTRAS),
    DISMISS(0, ArtSheet.ALARMS),
    REPEAT(1, ArtSheet.ALARMS),
    EVENT(2, ArtSheet.ALARMS),
    HOURGLASS(3, ArtSheet.ALARMS),
    WHY(4, ArtSheet.ALARMS),
    CAKE(5, ArtSheet.ALARMS),
    HIGH_FIVE(6, ArtSheet.ALARMS),
    SNOOZED(7, ArtSheet.ALARMS),
    RECENT(8, ArtSheet.ALARMS);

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
            Destination.CHALLENGES -> Artwork.TROPHY
            Destination.BUBBLES -> Artwork.BUBBLES
            Destination.ASSISTANT -> Artwork.ROBOT
            Destination.BACKUP -> Artwork.CLOUD
            Destination.GUIDES -> Artwork.WRITE
            Destination.TIPS -> Artwork.SUN
            Destination.SETUP -> Artwork.NAP
            Destination.ABOUT -> Artwork.LOCK
        }
