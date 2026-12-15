package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

val Ink = Color(0xFF0B363B)
val Mint = Color(0xFFBDF4D6)
val Peach = Color(0xFFFFB77D)
val Shell = RoundedCornerShape(26.dp)
val colors
    @Composable get() = MaterialTheme.colorScheme
val type
    @Composable get() = MaterialTheme.typography

@Composable
fun BridgeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val palette =
        if (dark)
            darkColorScheme(
                primary = Mint,
                onPrimary = Ink,
                background = Color(0xff0e1b1b),
                onBackground = Color(0xfff3f7ef),
                surface = Color(0xff192a2a),
                surfaceContainer = Color(0xff142828),
                surfaceContainerHigh = Color(0xff1a3130),
                outlineVariant = Color(0xff587270),
                onSurface = Color(0xfff3f7ef),
                surfaceVariant = Color(0xff263e3c),
                onSurfaceVariant = Color(0xffbdd0cb),
                secondaryContainer = Color(0xff2e5350),
                onSecondaryContainer = Mint,
                tertiaryContainer = Color(0xff59371e),
                onTertiaryContainer = Peach,
                outline = Color(0xff91aaa5),
            )
        else
            lightColorScheme(
                primary = Color(0xff09645b),
                onPrimary = Color.White,
                background = Color(0xfff4f5ef),
                onBackground = Color(0xff122d2d),
                surface = Color.White,
                surfaceContainer = Color(0xffF3F8F4),
                surfaceContainerHigh = Color(0xffFCFEFC),
                outlineVariant = Color(0xffA6BCB5),
                onSurface = Color(0xff122d2d),
                surfaceVariant = Color(0xffe9efea),
                onSurfaceVariant = Color(0xff516661),
                secondaryContainer = Color(0xffd2f1df),
                onSecondaryContainer = Ink,
                tertiaryContainer = Color(0xffffe3ca),
                onTertiaryContainer = Color(0xff713800),
                outline = Color(0xff647b76),
            )
    MaterialTheme(colorScheme = palette, content = content)
}

@Composable
fun Landscape(modifier: Modifier = Modifier) {
    Image(
        painter = androidx.compose.ui.res.painterResource(R.drawable.horizon),
        contentDescription = null,
        modifier = modifier.aspectRatio(1200f / 430f),
        contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
    )
}

@Composable
fun Heading(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            title,
            fontSize = 31.sp,
            lineHeight = 37.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-1).sp,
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
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = Shell, color = colors.surface) {
        Column(
            Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
fun Info(
    icon: ImageVector,
    title: String,
    description: String,
    warm: Boolean = false,
    category: Category? = null,
    end: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (category != null) CategoryBadge(category) else Badge(icon, warm)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Hint(description)
        }
        end()
    }
}

@Composable
fun Action(title: String, icon: ImageVector? = null, action: () -> Unit) {
    Button(
        action,
        Modifier.fillMaxWidth().heightIn(min = 54.dp),
        shape = RoundedCornerShape(18.dp),
    ) {
        if (icon != null) {
            Icon(icon, null)
            Spacer(Modifier.width(8.dp))
        }
        Text(title, style = type.titleMedium)
    }
}

@Composable
fun <T> Choices(values: List<T>, current: T, label: (T) -> String, onPick: (T) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (v in values) OptionChip(v == current, label(v)) { onPick(v) }
    }
}

@Composable
fun OptionChip(
    selected: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    action: () -> Unit,
) {
    FilterChip(
        selected,
        action,
        label = {
            Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        },
        leadingIcon =
            if (selected) ({ Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) }) else null,
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        shape = CircleShape,
    )
}
