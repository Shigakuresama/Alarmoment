package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

enum class AlarmFace {
    HORIZON,
    MIDNIGHT,
    FOCUS,
    CLASSIC,
    AURORA,
    COAST,
    DAWN,
    PHOTO;

    val landscape
        get() = this == AURORA || this == COAST

    val fullImage
        get() = this == DAWN || this == PHOTO || landscape

    fun label() =
        when (this) {
            AURORA -> tr("Aurora", "Aurora")
            COAST -> tr("Coast", "Costa")
            DAWN -> tr("Dawn", "Alba")
            PHOTO -> tr("My photo", "Mi foto")
            HORIZON -> tr("Horizon", "Horizonte")
            MIDNIGHT -> tr("Midnight", "Medianoche")
            FOCUS -> tr("Focus", "Enfoque")
            CLASSIC -> tr("Classic", "Clásica")
        }

    fun description() =
        when (this) {
            AURORA -> tr("Northern lights over a quiet lake", "Luces del norte sobre el lago")
            COAST -> tr("Waves under a lighthouse", "Olas al pie de un faro")
            DAWN -> tr("Friends at sunrise", "Amigos al amanecer")
            PHOTO -> tr("On this phone’s lock screen", "En la pantalla bloqueada del teléfono")
            HORIZON -> tr("Sunrise over a lake", "Amanecer sobre un lago")
            MIDNIGHT -> tr("Warm lettering on deep black", "Letras cálidas sobre negro")
            FOCUS -> tr("Bold type and high contrast", "Letra gruesa y alto contraste")
            CLASSIC -> tr("Follows light or dark mode", "Sigue el modo claro u oscuro")
        }
}

@Composable
private fun scenePalette(face: AlarmFace): ColorScheme =
    when (face) {
        AlarmFace.CLASSIC -> colors
        AlarmFace.AURORA,
        AlarmFace.COAST,
        AlarmFace.DAWN,
        AlarmFace.PHOTO,
        AlarmFace.HORIZON ->
            darkColorScheme(
                primary = Lavender,
                onPrimary = Ink,
                background = Ink,
                onBackground = Color.White,
                surface = Color(0xff323059),
                onSurface = Color.White,
                onSurfaceVariant = Color(0xffE6E3FA),
                outline = Color(0xffB6B3D8),
                secondaryContainer = Lavender,
                onSecondaryContainer = Ink,
                error = Color(0xffffc4b3),
            )
        AlarmFace.MIDNIGHT ->
            darkColorScheme(
                primary = Color(0xffffc18b),
                onPrimary = Color(0xff351a06),
                background = Color.Black,
                onBackground = Color(0xffffd6ad),
                surface = Color(0xff151414),
                onSurface = Color(0xfffff0de),
                onSurfaceVariant = Color(0xffd3c6bc),
                outline = Color(0xffa69583),
                error = Color(0xffffb5ac),
            )
        AlarmFace.FOCUS ->
            lightColorScheme(
                background = Color(0xffffd658),
                onBackground = Color(0xff141810),
                primary = Color(0xff161c16),
                onPrimary = Color.White,
                surface = Color(0xfffffdf6),
                onSurface = Color.Black,
                onSurfaceVariant = Color(0xff262822),
                outline = Color(0xff3c4034),
                error = Color(0xff8b160e),
            )
    }

// No running animation. The sky and dial are static drawing commands.
@Composable
internal fun Constellation(modifier: Modifier) {
    Canvas(modifier) {
        val r = size.height * .28f
        val amber = Color(0xffffc18b)
        drawCircle(amber, r)
        drawCircle(Color.Black, r * .94f, center + Offset(r * .46f, -r * .32f))
        listOf(
                -.38f to -.12f,
                -.27f to .14f,
                -.16f to -.22f,
                .17f to -.20f,
                .28f to .13f,
                .4f to -.06f,
            )
            .forEachIndexed { i, (x, y) ->
                val pos = center + Offset(size.width * x, size.height * y)
                val d = if (i % 3 == 1) 4.dp.toPx() else 2.dp.toPx()
                drawLine(amber, pos - Offset(0f, d), pos + Offset(0f, d), 1.25.dp.toPx())
                drawLine(amber, pos - Offset(d, 0f), pos + Offset(d, 0f), 1.25.dp.toPx())
            }
    }
}

/** The tuning scale under the Focus clock. */
@Composable
internal fun DialScale(ink: Color, modifier: Modifier) {
    Canvas(modifier) {
        for (i in 0..40) {
            val x = i * size.width / 40f
            val h =
                when {
                    i == 20 -> 1f
                    i % 5 == 0 -> .68f
                    else -> .35f
                }
            drawLine(
                ink,
                Offset(x, size.height),
                Offset(x, size.height * (1 - h)),
                if (i % 5 == 0) 3.dp.toPx() else 1.dp.toPx(),
            )
        }
    }
}

@Composable
fun AlarmTime(
    time: String,
    max: Int,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Medium,
    align: TextAlign = TextAlign.Center,
    color: Color = colors.onBackground,
) {
    BasicText(
        time,
        modifier.fillMaxWidth(),
        maxLines = 1,
        softWrap = false,
        autoSize =
            TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = max.sp, stepSize = 1.sp),
        style =
            TextStyle(
                color = color,
                fontFamily = AlarmomentFont,
                fontWeight = weight,
                letterSpacing = (-.045).em,
                textAlign = align,
                fontFeatureSettings = "tnum",
            ),
    )
}

@Composable
private fun AlarmHero(
    face: AlarmFace,
    time: String,
    count: Int,
    name: String?,
    compact: Boolean,
    playback: @Composable () -> Unit,
) {
    val ink = colors.onBackground
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!compact && face == AlarmFace.MIDNIGHT)
            Constellation(Modifier.fillMaxWidth().height(75.dp))
        Row(
            Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Illustration(Artwork.CLOCK, Modifier.size(28.dp))
            Text(
                (if (count == 0) tr("Practice", "Práctica") else "Alarmoment") +
                    if (count > 1) "  × $count" else "",
                modifier = Modifier.weight(1f, fill = false),
                color = ink,
                style = type.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            playback()
        }
        Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
        AlarmTime(
            time,
            if (compact) 33 else if (face == AlarmFace.CLASSIC) 54 else 89,
            Modifier.padding(horizontal = 24.dp),
            when (face) {
                AlarmFace.MIDNIGHT -> FontWeight.Light
                AlarmFace.FOCUS -> FontWeight.Black
                else -> FontWeight.SemiBold
            },
        )
        if (name != null) AlarmName(name, compact, face.fullImage)
        if (!compact)
            when (face) {
                AlarmFace.HORIZON ->
                    Landscape(
                        Modifier.fillMaxWidth().drawWithContent {
                            drawContent()
                            drawRect(Brush.verticalGradient(.82f to Color.Transparent, 1f to Ink))
                        },
                    )
                AlarmFace.FOCUS ->
                    DialScale(
                        ink,
                        Modifier.padding(horizontal = 28.dp, vertical = 13.dp)
                            .fillMaxWidth()
                            .height(19.dp),
                    )
                AlarmFace.MIDNIGHT -> Spacer(Modifier.height(18.dp))
                AlarmFace.AURORA,
                AlarmFace.COAST,
                AlarmFace.DAWN,
                AlarmFace.PHOTO -> Spacer(Modifier.height(60.dp))
                AlarmFace.CLASSIC -> Spacer(Modifier.height(9.dp))
            }
    }
}

/** What the alarm is for, right under its time. A dark edge keeps it readable [overPicture]. */
@Composable
private fun AlarmName(name: String, compact: Boolean, overPicture: Boolean) {
    val style = if (compact) type.titleMedium else type.headlineSmall
    val edge = with(LocalDensity.current) { 3.dp.toPx() }
    // Thin letters cast a faint shadow, so it is drawn twice.
    val twice = Modifier.drawWithContent {
        drawContent()
        drawContent()
    }
    WholeWords(
        name,
        Modifier.fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(top = if (compact) 2.dp else 4.dp)
            .then(if (overPicture) twice else Modifier),
        style = if (overPicture) style.copy(shadow = Shadow(Ink, blurRadius = edge)) else style,
        color = colors.onBackground,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        maxLines = 2,
    )
}

@Composable
internal fun rememberScenePause(scene: RingScene) =
    rememberSaveable(scene.face, scene.owner) { mutableStateOf(false) }

internal fun sceneCaption(time: String, count: Int): String {
    val label =
        when {
            count == 0 -> tr("Practice", "Práctica")
            count > 1 -> "Alarmoment × $count"
            else -> "Alarmoment"
        }
    return "$time  ·  $label"
}

@Composable
internal fun AlarmScene(
    scene: RingScene,
    time: String,
    count: Int,
    pause: MutableState<Boolean> = rememberScenePause(scene),
    name: String? = null,
    typingPrompt: (@Composable (Dp) -> Unit)? = null,
    content: @Composable ColumnScope.(typingHeight: Dp?) -> Unit,
) {
    val face = scene.face
    MaterialTheme(colorScheme = scenePalette(face)) {
        MatchSystemBars()
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val gif = scene.playGif && LocalContext.current.unlocked()
            val canMove =
                scene.motion && (face.landscape || gif) && !keyboardOpen && sceneCanMove(gif)
            var paused by pause
            val playback: @Composable () -> Unit = {
                if (canMove) {
                    IconButton({ paused = !paused }) {
                        Icon(
                            if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            if (paused) tr("Resume background", "Reanudar fondo")
                            else tr("Pause background", "Pausar fondo"),
                            tint = colors.onBackground,
                        )
                    }
                }
            }
            if (face.fullImage)
                SceneImage(scene, Modifier.fillMaxSize(), moving = canMove && !paused)
            BoxWithConstraints(
                Modifier.safeDrawingPadding().imePadding(),
                contentAlignment = Alignment.Center,
            ) {
                val height = maxHeight
                // Keep the answer in the same column when the keyboard opens or closes.
                // A moving scene still needs the clock's pause control.
                val wide = maxWidth >= (if (typingPrompt != null) 600.dp else 690.dp)
                val beside = typingPrompt?.takeIf { wide && height < 300.dp && !canMove }
                // Align the two short panels above the keyboard. Longer text and any secondary
                // actions can still scroll independently without taking the answer out of focus.
                val panelHeight = (height - 12.dp).coerceIn(0.dp, 180.dp)
                val compact =
                    keyboardOpen || maxHeight < 515.dp || LocalDensity.current.fontScale > 1.4f
                val form: @Composable () -> Unit = {
                    Column(
                        Modifier.fillMaxWidth()
                            .padding(
                                horizontal = if (beside != null) 12.dp else 18.dp,
                                vertical = if (beside != null) 6.dp else 12.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 13.dp),
                    ) {
                        content(panelHeight.takeIf { beside != null })
                    }
                }
                if (wide) {
                    Row(
                        Modifier.widthIn(max = 1120.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement =
                            Arrangement.spacedBy(if (beside != null) 0.dp else 36.dp),
                    ) {
                        Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            if (beside != null)
                                Box(Modifier.padding(start = 12.dp)) { beside(panelHeight) }
                            else AlarmHero(face, time, count, name, height < 280.dp, playback)
                        }
                        Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { form() }
                    }
                } else {
                    val fullImage = !compact && face.fullImage
                    Column(
                        Modifier.widthIn(max = 510.dp)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .heightIn(min = if (fullImage) height else 0.dp)
                            .padding(top = if (fullImage) 22.dp else 10.dp, bottom = 10.dp),
                        verticalArrangement =
                            if (fullImage) Arrangement.SpaceBetween else Arrangement.Top,
                    ) {
                        // Leave room for the question, error and submit button above the IME.
                        // A single line still identifies a second simultaneous alarm.
                        if (!keyboardOpen && height >= 515.dp)
                            AlarmHero(face, time, count, name, compact, playback)
                        else if (height >= 340.dp || canMove) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.End,
                            ) {
                                if (height >= 340.dp) {
                                    Text(
                                        sceneCaption(time, count),
                                        Modifier.weight(1f),
                                        textAlign = TextAlign.Center,
                                        style = type.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onBackground,
                                    )
                                }
                                playback()
                            }
                            if (name != null && !keyboardOpen && height >= 340.dp)
                                AlarmName(name, compact = true, face.fullImage)
                        }
                        form()
                    }
                }
            }
        }
    }
}
