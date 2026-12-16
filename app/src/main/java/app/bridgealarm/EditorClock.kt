package app.bridgealarm

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import kotlin.math.*

@Composable
internal fun EditorClock(
    a: MainActivity,
    clock: String,
    next: String,
    warning: Boolean,
    select: (String) -> Unit,
) {
    val time = LocalTime.parse(clock)
    val focus = LocalFocusManager.current
    val edit = tr("Change time", "Cambiar hora")
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .clip(Shell)
            .background(Brush.linearGradient(listOf(Ink, Color(0xff37316f))))
            .clickable(role = Role.Button, onClickLabel = edit) {
                focus.clearFocus()
                TimePickerDialog(
                        a,
                        { _, hour, minute -> select(LocalTime.of(hour, minute).toString()) },
                        time.hour,
                        time.minute,
                        DateFormat.is24HourFormat(a),
                    )
                    .show()
            }
            .padding(horizontal = 20.dp, vertical = 17.dp),
    ) {
        val showDial = maxWidth >= 268.dp && LocalDensity.current.fontScale < 1.55f
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp), tint = Peach)
                        Text(edit, color = Peach, style = type.labelLarge)
                    }
                    AnimatedContent(
                        time,
                        transitionSpec = { fadeIn(tween(170)) togetherWith fadeOut(tween(100)) },
                        label = "Selected alarm time",
                    ) {
                        AlarmTime(
                            a.time(nextDayTime(it.toString(), System.currentTimeMillis())),
                            45,
                            weight = FontWeight.SemiBold,
                            align = TextAlign.Start,
                            color = Color.White,
                        )
                    }
                }
                if (showDial) AlarmDial(time, Modifier.size(72.dp))
            }
            Text(
                next,
                color = if (warning) Peach else Lavender,
                style = type.titleSmall,
            )
        }
    }
}

/** Interpolate through the nearest hour boundary. Only the hands redraw during a time change. */
@Composable
private fun AlarmDial(time: LocalTime, modifier: Modifier) {
    val minutes = time.hour % 12 * 60 + time.minute
    val hand = remember { Animatable(minutes.toFloat()) }
    LaunchedEffect(minutes) {
        val offset = ((minutes - hand.value) % 720f + 1080f) % 720f - 360f
        hand.animateTo(hand.value + offset, tween(410, easing = FastOutSlowInEasing))
        hand.snapTo(minutes.toFloat())
    }
    Canvas(modifier) {
        val r = size.minDimension / 2f
        fun point(tick: Float, length: Float): Offset {
            val angle = 2.0 * PI * tick / 60.0
            return center + Offset(sin(angle).toFloat(), -cos(angle).toFloat()) * (length * r)
        }
        drawCircle(Lavender.copy(alpha = .12f))
        drawCircle(Lavender, r * .96f, style = Stroke(r * .048f))
        repeat(12) { index ->
            val large = index % 3 == 0
            drawCircle(
                if (large) Peach else Lavender,
                r * if (large) .063f else .034f,
                point(index * 5f, .77f),
            )
        }
        drawLine(Color.White, center, point(hand.value / 12f, .4f), r * .11f, StrokeCap.Round)
        drawLine(Peach, center, point(hand.value, .62f), r * .075f, StrokeCap.Round)
        drawCircle(Peach, r * .095f)
        drawCircle(Ink, r * .04f)
    }
}
