package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/** "#1A2B3C" or "1a2b3c" as an opaque ARGB value. */
internal fun parseHexColor(text: String): Int? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6 || hex.any { Character.digit(it, 16) < 0 }) return null
    return (0xFF000000L or hex.toLong(16)).toInt()
}

internal fun hexColor(argb: Int) = "#" + (argb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

/** Hue in degrees, then saturation and brightness from 0 to 1. */
internal fun hsvOf(argb: Int): FloatArray {
    val r = (argb shr 16 and 0xFF) / 255f
    val g = (argb shr 8 and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val span = max - minOf(r, g, b)
    val hue =
        when {
            span == 0f -> 0f
            max == r -> 60f * ((g - b) / span)
            max == g -> 60f * ((b - r) / span + 2f)
            else -> 60f * ((r - g) / span + 4f)
        }
    return floatArrayOf((hue + 360f) % 360f, if (max == 0f) 0f else span / max, max)
}

/** A shade square, a hue bar and the hex code. Nothing changes until "Use color". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColorPickerDialog(start: Int, pick: (Int) -> Unit, close: () -> Unit) {
    val first = remember { hsvOf(start) }
    var hue by rememberSaveable { mutableFloatStateOf(first[0]) }
    var shade by rememberSaveable { mutableFloatStateOf(first[1]) }
    var light by rememberSaveable { mutableFloatStateOf(first[2]) }
    var code by rememberSaveable { mutableStateOf(hexColor(start)) }
    val chosen = Color.hsv(hue, shade, light)

    fun fromSliders(h: Float = hue, s: Float = shade, v: Float = light) {
        hue = h
        shade = s
        light = v
        code = hexColor(Color.hsv(h, s, v).toArgb())
    }

    AlertDialog(
        onDismissRequest = close,
        modifier = Modifier.safeDrawingPadding().imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(tr("Pick a color", "Elige un color")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val spectrum = tr("Shade and brightness", "Tono claro y brillo")
                // The corners are rounded in the fill, so the ring stays whole at the edges.
                val corners = RoundedCornerShape(14.dp)
                Box(
                    Modifier.fillMaxWidth()
                        // Room above for the ring: the scrolling column cuts anything over its top.
                        .padding(top = 13.dp)
                        .height(180.dp)
                        .background(
                            Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f))),
                            corners,
                        )
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black)),
                            corners,
                        )
                        .drawWithContent {
                            drawContent()
                            val at = Offset(shade * size.width, (1f - light) * size.height)
                            drawCircle(Color.Black, 11.dp.toPx(), at, style = Stroke(4.dp.toPx()))
                            drawCircle(Color.White, 11.dp.toPx(), at, style = Stroke(2.dp.toPx()))
                        }
                        // Take the whole gesture, so the dialog does not scroll while picking.
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                fun move(at: Offset) =
                                    fromSliders(
                                        s = (at.x / size.width).coerceIn(0f, 1f),
                                        v = 1f - (at.y / size.height).coerceIn(0f, 1f),
                                    )
                                val down = awaitFirstDown()
                                down.consume()
                                move(down.position)
                                drag(down.id) {
                                    it.consume()
                                    move(it.position)
                                }
                            }
                        }
                        .semantics { contentDescription = spectrum },
                )
                val hueName = tr("Color bar", "Barra de color")
                Slider(
                    hue,
                    { fromSliders(h = it) },
                    Modifier.fillMaxWidth().semantics { contentDescription = hueName },
                    valueRange = 0f..360f,
                    track = {
                        Box(
                            Modifier.fillMaxWidth()
                                .height(14.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        (0..6).map { Color.hsv(it * 60f, 1f, 1f) },
                                    ),
                                ),
                        )
                    },
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(52.dp)
                            .background(chosen, CircleShape)
                            .border(1.dp, colors.outline, CircleShape),
                    )
                    OutlinedTextField(
                        code,
                        { typed ->
                            if (typed.length <= 7) {
                                code = typed
                                parseHexColor(typed)?.let {
                                    val hsv = hsvOf(it)
                                    hue = hsv[0]
                                    shade = hsv[1]
                                    light = hsv[2]
                                }
                            }
                        },
                        Modifier.weight(1f),
                        singleLine = true,
                        isError = parseHexColor(code) == null,
                        label = { Text(tr("Color code", "Código")) },
                    )
                }
            }
        },
        confirmButton = {
            PlainButton(
                { pick(parseHexColor(code) ?: chosen.toArgb()) },
                enabled = parseHexColor(code) != null,
            ) {
                Text(tr("Use color", "Usar color"))
            }
        },
        dismissButton = { PlainButton(close) { Text(tr("Cancel", "Cancelar")) } },
    )
}
