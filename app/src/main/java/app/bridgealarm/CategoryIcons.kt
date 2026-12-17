package app.bridgealarm

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

private data class CalendarTone(val name: String, val ink: Color, val surface: Color)

private fun tones() =
    listOf(
        CalendarTone(tr("Mint", "Menta"), Color(0xff07584b), Color(0xffc9f1e0)),
        CalendarTone(tr("Sky", "Cielo"), Color(0xff1d4b82), Color(0xffdceaff)),
        CalendarTone(tr("Coral", "Coral"), Color(0xff84342f), Color(0xffffded4)),
        CalendarTone(tr("Lilac", "Lila"), Color(0xff5c348c), Color(0xffecdeff)),
        CalendarTone(tr("Amber", "Ámbar"), Color(0xff724207), Color(0xffffe6b9)),
        CalendarTone(tr("Rose", "Rosa"), Color(0xff812859), Color(0xffffd7ea)),
    )

// The ID is stored on the category. It stays stable if the artwork or language changes.
internal enum class CategoryIcon(
    val id: String,
    val art: Artwork,
    private val en: String,
    private val es: String,
) {
    WORK("work", Artwork.WORK, "Work", "Trabajo"),
    ROUTINE("sun", Artwork.SUN, "Routine", "Rutina"),
    HOME("home", Artwork.HOME, "Home", "Casa"),
    HEALTH("heart", Artwork.HEALTH, "Health", "Salud"),
    TRAVEL("plane", Artwork.TRAVEL, "Travel", "Viajes"),
    STUDY("book", Artwork.STUDY, "Study", "Estudio"),
    LEAF("leaf", Artwork.LEAF, "Leaf", "Hoja"),
    ACTIVITY("sport", Artwork.SPORT, "Activity", "Ejercicio"),
    SLEEP("moon", Artwork.MOON, "Sleep", "Sueño"),
    BREAK("coffee", Artwork.COFFEE, "Break", "Descanso"),
    PETS("paw", Artwork.PAW, "Pets", "Mascotas"),
    ART("paint", Artwork.PAINT, "Art", "Arte"),
    COMMUTE("car", Artwork.CAR, "Commute", "Trayecto"),
    GAMES("game", Artwork.GAME, "Games", "Juegos"),
    WATER("water", Artwork.WATER, "Hydration", "Hidratación"),
    CELEBRATE("gift", Artwork.GIFT, "Celebrations", "Celebraciones"),
    ALARM("clock", Artwork.CLOCK, "Alarm", "Alarma"),
    CALENDAR("calendar", Artwork.CALENDAR, "Calendar", "Calendario"),
    FAMILY("friends", Artwork.PEOPLE, "Family", "Familia"),
    MUSIC("music", Artwork.NOTES, "Music", "Música"),
    CAPYBARA("capybara", Artwork.WRITE, "Capybara", "Capibara"),
    PANDA("panda", Artwork.CAMERA, "Red panda", "Panda rojo"),
    PAIRS("pairs", Artwork.PAIRS, "Friends", "Amigos"),
    STARS("stars", Artwork.STARS, "Goals", "Metas");

    fun label() = tr(en, es)

    companion object {
        private val byId = entries.associateBy { it.id }

        fun from(id: String) = byId[id] ?: CALENDAR
    }
}

internal val Category.icon
    get() = CategoryIcon.from(glyph)

@Composable
private fun CalendarTone.background() = if (colors.surface.luminance() < .5f) ink else surface

@Composable
fun CategoryBadge(entry: Category) {
    val palette = tones()
    val tone = palette.getOrElse(entry.tone) { palette.first() }
    val background by animateColorAsState(tone.background(), tween(175), label = "Category color")
    Box(
        Modifier.size(46.dp).background(background, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(entry.icon, animationSpec = tween(160), label = "Category icon") { icon ->
            Illustration(icon.art, Modifier.size(39.dp))
        }
    }
}

@Composable
internal fun CategoryStylePicker(
    entry: Category,
    setTone: (Int) -> Unit,
    setIcon: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    val palette = tones()
    val index = entry.tone.takeIf { it in palette.indices } ?: 0
    val tone = palette[index]
    Text(tr("Color", "Color") + " · " + tone.name, style = type.labelLarge)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            maxItemsInEachRow = if (maxWidth >= 288.dp) 6 else 3,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            palette.forEachIndexed { i, color ->
                val checked = index == i
                Box(
                    Modifier.size(48.dp)
                        .clip(CircleShape)
                        .selectable(checked, role = Role.RadioButton) {
                            focus.clearFocus()
                            setTone(i)
                        }
                        .semantics { contentDescription = color.name },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(38.dp)
                            .background(color.surface, CircleShape)
                            .border(
                                if (checked) 2.dp else 1.dp,
                                if (checked) color.ink else color.ink.copy(alpha = .24f),
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (checked) Icon(Icons.Outlined.Check, null, tint = color.ink)
                    }
                }
            }
        }
    }
    val current = entry.icon
    Text(tr("Icon", "Icono") + " · " + current.label(), style = type.labelLarge)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Keep each target at least 48 dp, even when the dialog is narrow.
        val columns =
            when {
                maxWidth >= 300.dp -> 6
                maxWidth >= 192.dp -> 4
                else -> 3
            }
        val tile =
            with(LocalDensity.current) {
                (constraints.maxWidth / columns).toDp().coerceIn(48.dp, 66.dp)
            }
        val tint = tone.background()
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            maxItemsInEachRow = columns,
        ) {
            for (icon in CategoryIcon.entries) {
                IconChoice(icon, current == icon, tile, tint) {
                    focus.clearFocus()
                    setIcon(icon.id)
                }
            }
        }
    }
}

@Composable
private fun IconChoice(
    icon: CategoryIcon,
    selected: Boolean,
    tile: Dp,
    tint: Color,
    choose: () -> Unit,
) {
    val shape = RoundedCornerShape(15.dp)
    val scale by animateFloatAsState(if (selected) .91f else .80f, tween(160), label = "Icon size")
    val label = icon.label()
    Box(
        Modifier.size(tile)
            .clip(shape)
            .selectable(selected, role = Role.RadioButton, onClick = choose)
            .semantics { contentDescription = label }
            .padding(3.dp)
            .background(if (selected) tint else colors.surface, shape)
            .then(if (selected) Modifier.border(2.dp, colors.primary, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Illustration(
            icon.art,
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        )
        if (selected)
            Icon(
                Icons.Outlined.Check,
                null,
                Modifier.align(Alignment.BottomEnd)
                    .size(17.dp)
                    .background(colors.primary, CircleShape)
                    .padding(2.dp),
                tint = colors.onPrimary,
            )
    }
}
