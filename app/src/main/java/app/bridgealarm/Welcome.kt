package app.bridgealarm

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

/**
 * The first screen explains the product without asking for data or starting a permission prompt.
 */
@Composable
internal fun WelcomeStory(modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val height = maxHeight
        val compact =
            !constraints.hasBoundedHeight ||
                height < 515.dp ||
                LocalDensity.current.fontScale > 1.3f
        val scroll =
            if (constraints.hasBoundedHeight)
                Modifier.verticalScroll(rememberScrollState()).heightIn(min = height)
            else Modifier
        Column(
            Modifier.fillMaxWidth().then(scroll),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!compact) Spacer(Modifier.weight(.4f))
            Spacer(Modifier.height(8.dp))
            WelcomeMark(
                Modifier.size(if (compact) 70.dp else (height * .175f).coerceIn(86.dp, 135.dp)),
            )
            BasicText(
                "Alarmoment",
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).semantics { heading() },
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(18.sp, if (compact) 32.sp else 42.sp, .5.sp),
                style =
                    type.displayMedium.copy(
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-.047).em,
                        textAlign = TextAlign.Center,
                    ),
            )
            Text(
                tr("Alarms that follow your plans", "Alarmas que siguen tus planes"),
                Modifier.padding(start = 20.dp, end = 20.dp, top = 3.dp),
                style = type.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = Peach,
            )
            if (!compact) Spacer(Modifier.weight(.6f))
            Column(
                Modifier.widthIn(max = 478.dp)
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (compact) 18.dp else 26.dp,
                        vertical = if (compact) 14.dp else 24.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(if (compact) 15.dp else 21.dp),
            ) {
                WelcomeFeature(
                    Artwork.CALENDAR,
                    0,
                    compact,
                    tr("Stay ahead of your calendar", "Alarmas de calendario"),
                    tr(
                        "Set an alarm 15 minutes before class. If class moves, your alarm follows.",
                        "Programa la alarma 15 minutos antes de clase. Si cambia la hora, la alarma se ajusta.",
                    ),
                )
                WelcomeFeature(
                    Artwork.PAIRS,
                    1,
                    compact,
                    tr("Wake up with a challenge", "Despierta con un reto"),
                    tr(
                        "Match capybaras and red pandas or scan a QR code to turn off your alarm.",
                        "Apaga la alarma formando parejas de capibaras y pandas rojos o escaneando un código QR.",
                    ),
                )
                WelcomeFeature(
                    Artwork.BUBBLES,
                    2,
                    compact,
                    tr("Try a quieter reminder", "Prueba un aviso silencioso"),
                    tr(
                        "Let a bubble drift across Alarmoment at your own pace, without a sound.",
                        "Elige a qué velocidad pasa tu recordatorio por la pantalla de Alarmoment.",
                    ),
                )
            }
            if (!compact) {
                Spacer(Modifier.weight(.5f))
                SunriseReveal(
                    Modifier.fillMaxWidth().height((height * .19f).coerceIn(96.dp, 182.dp)),
                )
            }
        }
    }
}

@Composable
private fun WelcomeFeature(
    art: Artwork,
    order: Int,
    compact: Boolean,
    title: String,
    detail: String,
) {
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        reveal.animateTo(
            1f,
            tween(420, delayMillis = 80 + 95 * order, easing = LinearOutSlowInEasing),
        )
    }
    Row(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                alpha = .35f + .65f * reveal.value
                translationY = 14.dp.toPx() * (1f - reveal.value)
            }
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Illustration(art, Modifier.size(if (compact) 42.dp else 58.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = type.titleMedium, color = Color.White, fontWeight = FontWeight.Bold)
            Text(detail, style = type.bodyMedium, color = Lavender)
        }
    }
}
