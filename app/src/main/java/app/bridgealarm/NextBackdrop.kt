package app.bridgealarm

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Enough Ink over a photo to read every color of [backdropInk], even if the photo is white. */
internal const val READABLE_SHADE = .70f

private val FocusYellow = Color(0xffffd658)

/**
 * The part of a drawn landscape that shows, from the top of the drawing (0) to its end (1). A
 * negative start leaves plain sky above it.
 */
internal class SceneWindow(private val from: Float, private val to: Float) {
    fun height(card: Int) = (card / (to - from)).roundToInt()

    fun top(card: Int) = (-from * height(card)).roundToInt()
}

/** Sky behind the words, and the horizon in the clear part under them. */
internal val UNDER_WORDS = SceneWindow(-.49f, .51f)

/** A narrow card shows only the band around the horizon. */
internal val ACROSS = SceneWindow(.20f, .58f)

internal fun Modifier.show(window: SceneWindow) = layout { measurable, constraints ->
    val card = constraints.maxHeight
    val drawing =
        measurable.measure(Constraints.fixed(constraints.maxWidth, window.height(card)))
    layout(constraints.maxWidth, card) { drawing.place(0, window.top(card)) }
}

/** Colors for words over a ring screen's background. */
internal class BackdropInk(val text: Color, val label: Color, val soft: Color)

internal fun backdropInk(face: AlarmFace, theme: ColorScheme): BackdropInk =
    when (face) {
        AlarmFace.CLASSIC ->
            BackdropInk(theme.onSecondaryContainer, theme.primary, theme.onSecondaryContainer)
        AlarmFace.MIDNIGHT ->
            BackdropInk(Color(0xffffd6ad), Color(0xffffc18b), Color(0xffd3c6bc))
        AlarmFace.FOCUS -> BackdropInk(Color(0xff141810), Color(0xff141810), Color(0xff262822))
        AlarmFace.HORIZON -> BackdropInk(Color.White, Peach, Lavender)
        else -> BackdropInk(Color.White, Color(0xffFFE3D3), Color(0xffE6E3FA))
    }

/** The screen this alarm rings with. Without an alarm, the default one. */
internal fun OptionStore.scene(alarm: Alarm?, view: ViewData): RingScene =
    scene(alarm?.let(view::category)?.id.orEmpty())

/**
 * A card on the ring screen of the alarm it shows. [picture] keeps that much of the bottom clear
 * for the image; without it the image opens towards the end of the line.
 */
@Composable
internal fun SceneCard(
    scene: RingScene,
    shape: Shape,
    modifier: Modifier = Modifier,
    picture: Dp? = null,
    content: @Composable (BackdropInk) -> Unit,
) {
    val ink = backdropInk(scene.face, colors)
    Box(Modifier.fillMaxWidth().clip(shape).then(modifier)) {
        Backdrop(scene, picture, ink, Modifier.matchParentSize())
        content(ink)
    }
}

@Composable
private fun Backdrop(scene: RingScene, picture: Dp?, ink: BackdropInk, modifier: Modifier) {
    val base =
        when (scene.face) {
            AlarmFace.CLASSIC -> colors.secondaryContainer
            AlarmFace.FOCUS -> FocusYellow
            AlarmFace.MIDNIGHT -> Color.Black
            AlarmFace.AURORA -> AuroraSky
            AlarmFace.COAST -> CoastSky
            else -> Ink
        }
    Box(modifier.background(base)) {
        val fill = Modifier.matchParentSize()
        when (scene.face) {
            AlarmFace.CLASSIC -> Unit
            AlarmFace.FOCUS ->
                if (picture == null)
                    DialScale(
                        ink.text,
                        Modifier.align(Alignment.BottomEnd)
                            .padding(end = 20.dp)
                            .size(width = 118.dp, height = 13.dp),
                    )
            AlarmFace.MIDNIGHT ->
                if (picture == null)
                    Constellation(
                        Modifier.align(Alignment.BottomEnd).size(width = 150.dp, height = 58.dp),
                    )
            AlarmFace.HORIZON ->
                if (picture == null) {
                    Image(
                        painterResource(R.drawable.sunrise),
                        null,
                        fill,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.CenterEnd,
                    )
                    Spacer(
                        fill.background(
                            Brush.horizontalGradient(
                                listOf(Ink, Ink.copy(alpha = .85f), Ink.copy(alpha = .20f)),
                            ),
                        ),
                    )
                }
            else -> {
                SceneArtwork(scene, if (picture == null) ACROSS else UNDER_WORDS, fill)
                Spacer(fill.shade(picture))
            }
        }
    }
}

/** Dark where the words are, clear where the picture shows. */
private fun Modifier.shade(picture: Dp?) = drawWithCache {
    val words = Ink.copy(alpha = READABLE_SHADE)
    val brush =
        if (picture == null)
            Brush.horizontalGradient(
                0f to Ink.copy(alpha = .86f),
                .72f to words,
                1f to Ink.copy(alpha = .06f),
            )
        else {
            val edge = (1f - picture.toPx() / size.height).coerceIn(0f, 1f)
            Brush.verticalGradient(
                0f to words,
                edge to words,
                (edge + 1f) / 2f to Ink.copy(alpha = .22f),
                1f to Ink.copy(alpha = .04f),
            )
        }
    onDrawBehind { drawRect(brush) }
}
