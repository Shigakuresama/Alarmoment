package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch

internal enum class Destination(val en: String, val es: String, val icon: ImageVector) {
    ALARMS("Alarms", "Alarmas", Icons.Outlined.Alarm),
    // Declaration order sets the order of the navigation tabs and the tutorial catalog.
    BUBBLES("Bubble reminder", "Recordatorio flotante", Icons.Outlined.Forum),
    CALENDARS("Calendars", "Calendarios", Icons.Outlined.DateRange),
    GROUPS("Groups", "Grupos", Icons.Outlined.Group),
    SETTINGS("Settings", "Ajustes", Icons.Outlined.Settings),
    SETUP("Alarm setup", "Configurar alarmas", Icons.Outlined.VerifiedUser),
    SOUNDS("Sound & snooze", "Sonido y posponer", Icons.Outlined.MusicNote),
    FACE("Alarm screen", "Pantalla de alarma", Icons.Outlined.Wallpaper),
    CHALLENGES("Challenge library", "Biblioteca de retos", Icons.Outlined.Extension),
    ASSISTANT("Alarm assistant", "Asistente de alarmas", Icons.Outlined.AutoAwesome),
    BACKUP("Cloud backup", "Copia en la nube", Icons.Outlined.CloudUpload),
    GUIDES("Tutorials", "Tutoriales", Icons.Outlined.School),
    TIPS("Tips", "Consejos", Icons.Outlined.Lightbulb),
    ABOUT("About & privacy", "Información y privacidad", Icons.Outlined.PrivacyTip);

    val label
        get() = tr(en, es)

    /** The short name on the navigation bar. Page headings keep the full [label]. */
    val tabLabel
        get() = if (this == BUBBLES) tr("Bubbles", "Burbujas") else label

    val tab
        get() =
            when (this) {
                ALARMS,
                BUBBLES,
                CALENDARS,
                GROUPS,
                SETTINGS -> this
                else -> SETTINGS
            }

    companion object {
        val tabs = entries.filter { it == it.tab }
    }
}

/** Both layouts use the same selectable labels, active state and invitation count. */
@Composable
internal fun Destinations(
    current: Destination,
    invitations: Int,
    rail: Boolean = false,
    columns: Int = Destination.tabs.size,
    select: (Destination) -> Unit,
) {
    Surface(color = colors.surface, shadowElevation = 3.dp) {
        if (rail) {
            Column(
                Modifier.selectableGroup()
                    .width(124.dp)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (item in Destination.tabs) TabButton(
                    item,
                    item == current.tab,
                    invitations,
                    select,
                    Modifier.fillMaxWidth(),
                )
            }
        } else {
            Column(Modifier.selectableGroup().navigationBarsPadding().padding(6.dp)) {
                for (line in Destination.tabs.chunked(columns)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (item in line) TabButton(
                            item,
                            item == current.tab,
                            invitations,
                            select,
                            Modifier.weight(1f),
                            // Only the two-per-row layout has room for icon and label side by side.
                            columns == 2,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabButton(
    item: Destination,
    selected: Boolean,
    invitations: Int,
    select: (Destination) -> Unit,
    modifier: Modifier,
    horizontal: Boolean = false,
) {
    val background by
        animateColorAsState(
            if (selected) colors.secondaryContainer else colors.surface,
            tween(190),
            label = "Tab color",
        )
    val scale by animateFloatAsState(if (selected) 1.05f else .94f, tween(180), label = "Tab icon")
    val ink = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant

    @Composable
    fun symbol() {
        BadgedBox(
            badge = {
                if (item == Destination.GROUPS && invitations > 0)
                    Badge { Text(invitations.toString(), fontSize = 11.sp) }
            },
        ) {
            Illustration(
                item.art,
                Modifier.size(if (horizontal) 27.dp else 30.dp).graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            )
        }
    }
    @Composable
    fun label() {
        BasicText(
            item.tabLabel,
            maxLines = 1,
            softWrap = false,
            autoSize =
                TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 13.sp, stepSize = .5.sp),
            style =
                type.labelMedium.copy(
                    color = ink,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    letterSpacing = 0.sp,
                ),
        )
    }
    Surface(modifier, color = Color.Transparent, shape = RoundedCornerShape(19.dp)) {
        val hit =
            Modifier.drawBehind { drawRect(background) }
                .selectable(selected, role = Role.Tab) { select(item) }
                .heightIn(min = if (horizontal) 51.dp else 62.dp)
                .padding(horizontal = 4.dp, vertical = 6.dp)
        if (horizontal)
            Row(
                hit,
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                symbol()
                label()
            }
        else
            Column(
                hit,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                symbol()
                label()
            }
    }
}

@Composable
internal fun AlarmScaffold(
    page: Destination,
    backwards: Boolean,
    snackbar: SnackbarHostState,
    count: Int,
    navigate: (Destination) -> Unit,
    groups: @Composable () -> Unit,
    // Extra empty space above and below the alarms, while a category is held.
    alarmRoom: Dp = 0.dp,
    body: LazyListScope.(Destination, Boolean, LazyListState) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val large = maxWidth >= 720.dp
        // Five tabs share one row only while the longest label still fits at its smallest size.
        val scale = LocalDensity.current.fontScale
        val stacked = maxWidth < 340.dp || scale > 1.45f || (maxWidth - 64.dp) / scale < 250.dp
        // When stacked, prefer two rows (3 + 2). Fall back to three rows of two only when the
        // longest label, at a readable 11 sp scaled by the font setting, would not fit a third.
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val widest =
            with(density) {
                Destination.tabs.maxOf { item ->
                    measurer
                        .measure(
                            item.tabLabel,
                            type.labelMedium.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.sp,
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                        .size
                        .width
                }.toDp()
            }
        val third = (maxWidth - 18.dp) / 3 - 8.dp
        val columns =
            when {
                !stacked -> Destination.tabs.size
                widest <= third -> 3
                else -> 2
            }
        // A short landscape phone would give stacked tabs most of its height. Use the side rail.
        val rail = large || (stacked && maxHeight < 480.dp && maxWidth >= 560.dp)
        val alarms = rememberLazyListState()
        val calendars = rememberLazyListState()
        val scope = rememberCoroutineScope()
        // A remembered reference to a local function can retain the first page.
        val select: (Destination) -> Unit = { item ->
            if (item != page) {
                navigate(item)
            } else {
                val list =
                    when (item) {
                        Destination.ALARMS -> alarms
                        Destination.CALENDARS -> calendars
                        else -> null
                    }
                if (list != null) scope.launch { list.animateScrollToItem(0) }
            }
        }
        Scaffold(
            containerColor = colors.background,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!rail) Destinations(page, count, columns = columns, select = select)
            },
        ) { insets ->
            Row(Modifier.padding(insets).fillMaxSize()) {
                if (rail) Destinations(page, count, rail = true, select = select)
                AnimatedContent(
                    page,
                    Modifier.weight(1f),
                    label = "Destination",
                    transitionSpec = {
                        // Follow the back stack rather than the declaration order of tools.
                        val direction = if (backwards) -1 else 1
                        (fadeIn(tween(185, 40)) +
                            slideInHorizontally(tween(315, easing = LinearOutSlowInEasing)) {
                                direction * it / 9
                            }) togetherWith
                            (fadeOut(tween(105)) +
                                slideOutHorizontally(tween(145, easing = FastOutLinearInEasing)) {
                                    -direction * it / 24
                                })
                    },
                ) { p ->
                    if (p == Destination.GROUPS) groups()
                    else {
                        val list =
                            when (p) {
                                Destination.ALARMS -> alarms
                                Destination.CALENDARS -> calendars
                                else -> rememberLazyListState()
                            }
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            LazyColumn(
                                Modifier.widthIn(
                                        max =
                                            if (large && p == Destination.ALARMS) 1020.dp
                                            else 620.dp,
                                    )
                                    .fillMaxSize(),
                                state = list,
                                contentPadding =
                                    PaddingValues(
                                        horizontal = 20.dp,
                                        vertical =
                                            18.dp + if (p == Destination.ALARMS) alarmRoom else 0.dp,
                                    ),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                body(p, large, list)
                            }
                        }
                    }
                }
            }
        }
    }
}
