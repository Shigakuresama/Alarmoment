package app.bridgealarm

import android.app.Activity
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

val Ink = Color(0xFF201F4C)
val Lavender = Color(0xFFD4CBFF)
val Peach = Color(0xFFFFB587)
val Shell = RoundedCornerShape(26.dp)
val colors
    @Composable get() = MaterialTheme.colorScheme
val type
    @Composable get() = MaterialTheme.typography

/** Full-screen dialogs own a separate window. Restore its icon colors when leaving. */
@Composable
internal fun MatchSystemBars() {
    val view = LocalView.current
    val darkIcons = colors.background.luminance() > .5f
    DisposableEffect(view, darkIcons) {
        val window =
            (view.parent as? DialogWindowProvider)?.window ?: (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val oldStatus = controller?.isAppearanceLightStatusBars
        val oldBar = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = darkIcons
        controller?.isAppearanceLightNavigationBars = darkIcons
        onDispose {
            if (oldStatus != null) controller.isAppearanceLightStatusBars = oldStatus
            if (oldBar != null) controller.isAppearanceLightNavigationBars = oldBar
        }
    }
}

internal fun bridgePalette(dark: Boolean): ColorScheme =
    if (dark)
        darkColorScheme(
            primary = Lavender,
            onPrimary = Ink,
            background = Color(0xff111123),
            onBackground = Color(0xffF7F5FF),
            surface = Color(0xff1E1D34),
            surfaceContainer = Color(0xff212038),
            surfaceContainerHigh = Color(0xff2A2944),
            outlineVariant = Color(0xff565470),
            onSurface = Color(0xffF7F5FF),
            surfaceVariant = Color(0xff34334F),
            onSurfaceVariant = Color(0xffC3C1D8),
            secondaryContainer = Color(0xff403B72),
            onSecondaryContainer = Lavender,
            tertiaryContainer = Color(0xff55353A),
            onTertiaryContainer = Peach,
            outline = Color(0xffAAA7C2),
        )
    else
        lightColorScheme(
            primary = Color(0xff5446B7),
            onPrimary = Color.White,
            background = Color(0xffF6F5FB),
            onBackground = Color(0xff1F1E39),
            surface = Color.White,
            surfaceContainer = Color(0xffF2F0FA),
            surfaceContainerHigh = Color(0xffFDFCFF),
            outlineVariant = Color(0xffD7D4E5),
            onSurface = Color(0xff1F1E39),
            surfaceVariant = Color(0xffECEAF6),
            onSurfaceVariant = Color(0xff5C5975),
            secondaryContainer = Color(0xffE4DFFF),
            onSecondaryContainer = Ink,
            tertiaryContainer = Color(0xffFFE4D0),
            onTertiaryContainer = Color(0xff763613),
            outline = Color(0xff77738E),
        )

@Composable
fun BridgeTheme(content: @Composable () -> Unit) {
    val palette = bridgePalette(isSystemInDarkTheme())
    MaterialTheme(colorScheme = palette, typography = AlarmomentTypography) {
        // RingStartup has a dark backdrop. AlarmScene sets the bars for each chosen face.
        if (LocalView.current.context !is RingActivity) MatchSystemBars()
        content()
    }
}

@Composable
fun Landscape(modifier: Modifier = Modifier) {
    Image(
        painter = androidx.compose.ui.res.painterResource(R.drawable.sunrise),
        contentDescription = null,
        modifier = modifier.aspectRatio(1440f / 448f),
        contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
    )
}

@Composable
fun Heading(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        WholeWords(
            title,
            Modifier.semantics { heading() },
            style = type.headlineLarge,
        )
        if (subtitle != null) Hint(subtitle)
    }
}

@Composable
fun Hint(text: String) {
    Text(text, style = type.bodyMedium, color = colors.onSurfaceVariant)
}

@Composable
fun Section(title: String) {
    Text(
        title,
        style = type.titleLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    compactHeight: Dp? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = Shell, color = colors.surface) {
        Column(
            if (compactHeight != null)
                Modifier.heightIn(min = compactHeight).padding(horizontal = 14.dp, vertical = 6.dp)
            else Modifier.padding(18.dp),
            verticalArrangement =
                if (compactHeight != null) Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
                else Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun Badge(icon: ImageVector, warm: Boolean = false) {
    Box(
        Modifier.size(46.dp)
            .background(
                if (warm) colors.tertiaryContainer else colors.secondaryContainer,
                CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            null,
            tint = if (warm) colors.onTertiaryContainer else colors.onSecondaryContainer,
        )
    }
}

@Composable
internal fun Info(
    icon: ImageVector,
    title: String,
    description: String,
    warm: Boolean = false,
    category: Category? = null,
    art: Artwork? = null,
    end: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            art != null -> Illustration(art, Modifier.size(54.dp))
            category != null -> CategoryBadge(category)
            else -> Badge(icon, warm)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Hint(description)
        }
        end()
    }
}

@Composable
fun Action(title: String, icon: ImageVector? = null, action: () -> Unit) =
    WideAction(title, action, icon?.let { { Icon(it, null) } })

/** The main action of a page, with its own drawing. */
@Composable
internal fun Action(title: String, art: Artwork, action: () -> Unit) =
    WideAction(title, action) { Illustration(art, Modifier.size(28.dp)) }

@Composable
private fun WideAction(title: String, action: () -> Unit, picture: (@Composable () -> Unit)?) {
    MainButton(action, Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
        if (picture != null) {
            picture()
            Spacer(Modifier.width(8.dp))
        }
        WholeWords(title, Modifier.weight(1f, fill = false), style = type.titleMedium)
    }
}
