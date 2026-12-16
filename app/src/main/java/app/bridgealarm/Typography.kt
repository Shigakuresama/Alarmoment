package app.bridgealarm

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Every weight ships with the app, including on a fresh, offline boot. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal val AlarmomentFont =
    FontFamily(
        listOf(
                FontWeight.Normal,
                FontWeight.Medium,
                FontWeight.SemiBold,
                FontWeight.Bold,
                FontWeight.ExtraBold,
            )
            .map { weight ->
                Font(
                    R.font.manrope,
                    weight,
                    variationSettings =
                        FontVariation.Settings(
                            FontVariation.weight(weight.weight),
                        ),
                )
            },
    )

private fun face(size: Int, line: Int, weight: FontWeight, tracking: Float = 0f) =
    TextStyle(
        fontFamily = AlarmomentFont,
        fontSize = size.sp,
        lineHeight = line.sp,
        fontWeight = weight,
        letterSpacing = tracking.em,
    )

internal val AlarmomentTypography =
    Typography(
        displayLarge = face(57, 64, FontWeight.Bold, -.04f),
        displayMedium = face(45, 52, FontWeight.Bold, -.038f),
        displaySmall = face(36, 44, FontWeight.Bold, -.032f),
        headlineLarge = face(32, 39, FontWeight.ExtraBold, -.035f),
        headlineMedium = face(28, 35, FontWeight.Bold, -.028f),
        headlineSmall = face(24, 31, FontWeight.Bold, -.024f),
        titleLarge = face(21, 28, FontWeight.Bold, -.02f),
        titleMedium = face(16, 23, FontWeight.Bold, -.012f),
        titleSmall = face(14, 20, FontWeight.Bold),
        bodyLarge = face(16, 24, FontWeight.Medium),
        bodyMedium = face(14, 21, FontWeight.Medium),
        bodySmall = face(13, 19, FontWeight.Medium),
        labelLarge = face(14, 20, FontWeight.Bold),
        labelMedium = face(12, 17, FontWeight.SemiBold),
        labelSmall = face(11, 16, FontWeight.Bold),
    )
