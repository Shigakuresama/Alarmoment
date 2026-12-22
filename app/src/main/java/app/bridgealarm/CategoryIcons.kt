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
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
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
private fun CalendarTone.foreground() = if (colors.surface.luminance() < .5f) surface else ink

/** A category tone is a preset's position, or an opaque ARGB color, which is always negative. */
@Composable
private fun toneColor(tone: Int): Color =
    if (tone < 0) Color(tone) else tones().let { it.getOrElse(tone) { _ -> it.first() } }.background()

@Composable
fun CategoryBadge(entry: Category) {
    val background by
        animateColorAsState(toneColor(entry.tone), tween(175), label = "Category color")
    Box(
        Modifier.size(46.dp).background(background, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(entry.glyph, animationSpec = tween(160), label = "Category icon") { glyph ->
            CategoryMark(entry.copy(glyph = glyph), Modifier.size(39.dp))
        }
    }
}

@Composable
internal fun CategoryStylePicker(
    entry: Category,
    setTone: (Int) -> Unit,
    setIcon: (String) -> Unit,
    onInvalidEmoji: (Boolean) -> Unit = {},
) {
    val focus = LocalFocusManager.current
    val palette = tones()
    val custom = entry.tone.takeIf { it < 0 }
    val index = if (custom != null) -1 else entry.tone.takeIf { it in palette.indices } ?: 0
    val applied = toneColor(entry.tone)
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking)
        ColorPickerDialog(
            applied.toArgb(),
            {
                setTone(it)
                picking = false
            },
        ) {
            picking = false
        }
    Text(
        tr("Color", "Color") + " · " + (custom?.let(::hexColor) ?: palette[index].name),
        style = type.labelLarge,
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val across = if (maxWidth >= 336.dp) 7 else 4
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            maxItemsInEachRow = across,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            // Each swatch shows the color the category will really have in this theme.
            palette.forEachIndexed { i, color ->
                Swatch(
                    Brush.linearGradient(listOf(color.background(), color.background())),
                    color.foreground(),
                    index == i,
                    color.name,
                ) {
                    focus.clearFocus()
                    setTone(i)
                }
            }
            val wheel = List(7) { Color.hsv(it * 60f, .75f, .95f) }
            Swatch(
                custom?.let { Brush.linearGradient(listOf(applied, applied)) }
                    ?: Brush.sweepGradient(wheel),
                if (custom != null && applied.luminance() < .5f) Color.White else Color.Black,
                custom != null,
                tr("Custom color", "Color personalizado"),
                Icons.Outlined.Colorize,
            ) {
                focus.clearFocus()
                picking = true
            }
            // Seven choices: an empty place keeps the second row under the first.
            if (across == 4) Spacer(Modifier.size(48.dp))
        }
    }
    var emoji by rememberSaveable { mutableStateOf(entry.glyph.startsWith(EMOJI)) }
    Text(tr("Icon", "Icono"), style = type.labelLarge)
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (useEmoji in listOf(false, true)) {
            val selected = emoji == useEmoji
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                    .background(if (selected) colors.secondaryContainer else colors.surfaceVariant)
                    .selectable(selected, role = Role.RadioButton) {
                        focus.clearFocus()
                        if (!useEmoji) onInvalidEmoji(false)
                        emoji = useEmoji
                    }.padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (useEmoji) EmojiPicture("🙂", Modifier.size(32.dp))
                else Illustration(Artwork.PAINT, Modifier.size(32.dp))
                Text(if (useEmoji) tr("Emoji", "Emojis") else tr("Pictures", "Dibujos"), style = type.labelLarge)
            }
        }
    }
    if (emoji) {
        EmojiGrid(entry.glyph, setIcon, onInvalidEmoji)
        return
    }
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
        val tint = applied
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            maxItemsInEachRow = columns,
        ) {
            for (icon in CategoryIcon.entries) {
                IconChoice(icon, entry.glyph == icon.id, tile, tint) {
                    focus.clearFocus()
                    setIcon(icon.id)
                }
            }
        }
    }
}

@Composable
private fun Swatch(
    fill: Brush,
    mark: Color,
    checked: Boolean,
    name: String,
    idle: ImageVector? = null,
    choose: () -> Unit,
) {
    Box(
        Modifier.size(48.dp)
            .clip(CircleShape)
            .selectable(checked, role = Role.RadioButton, onClick = choose)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(38.dp)
                .background(fill, CircleShape)
                .border(
                    if (checked) 2.dp else 1.dp,
                    if (checked) colors.primary else colors.outlineVariant,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(Icons.Outlined.Check, null, tint = mark)
            else idle?.let { Icon(it, null, Modifier.size(20.dp), tint = mark) }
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

private const val EMOJI = "emoji:"

internal fun singleEmoji(value: String) = value.length in 1..32 && value in emojiSequences

internal fun drawableEmoji(value: String) = singleEmoji(value) && android.graphics.Paint().hasGlyph(value)

@Composable
internal fun CategoryMark(category: Category, modifier: Modifier) {
    val emoji = remember(category.glyph) {
        category.glyph.takeIf { it.startsWith(EMOJI) }?.removePrefix(EMOJI)?.takeIf(::drawableEmoji)
    }
    if (emoji != null) EmojiPicture(emoji, modifier)
    else {
        val label = category.name.ifBlank { category.icon.label() }
        Illustration(category.icon.art, modifier.semantics { contentDescription = label })
    }
}

// Size this like the picture it replaces, independently of the user's text scale.
@Composable
private fun EmojiPicture(value: String, modifier: Modifier) {
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
    } }
    val ink = colors.onSurface.toArgb()
    Canvas(modifier.semantics { contentDescription = value }) {
        paint.color = ink
        paint.textSize = size.minDimension * .76f
        val baseline = center.y - (paint.ascent() + paint.descent()) / 2
        drawContext.canvas.nativeCanvas.drawText(value, center.x, baseline, paint)
    }
}

@Composable
private fun EmojiGrid(glyph: String, setIcon: (String) -> Unit, onInvalid: (Boolean) -> Unit) {
    val focus = LocalFocusManager.current
    var input by rememberSaveable { mutableStateOf("") }
    val invalid = input.isNotEmpty() && !drawableEmoji(input)
    OutlinedTextField(
        input,
        { value ->
            input = value.take(34)
            val valid = drawableEmoji(value)
            onInvalid(value.isNotEmpty() && !valid)
            if (valid) setIcon(EMOJI + value)
        },
        Modifier.fillMaxWidth(),
        label = { Text(tr("Emoji", "Emoji")) },
        placeholder = { Text(tr("Type or paste", "Escribe o pega")) },
        singleLine = true,
        isError = invalid,
    )
    if (invalid) Text(
        tr("Use one emoji your phone can show.", "Usa un solo emoji que tu teléfono pueda mostrar."),
        color = colors.error,
    )
    val groups = listOf(
        tr("Work", "Trabajo") to "💼 💻 📞 📅 📊 🛠️",
        tr("Study", "Estudio") to "📚 🎓 ✏️ 📝 🔬 🧠",
        tr("Health", "Salud") to "💊 🩺 🏥 🦷 💧 🧘",
        tr("Home", "Casa") to "🏠 🧹 🛏️ 🪴 🛒 🔑",
        tr("Food", "Comida") to "☕ 🍎 🍕 🌮 🍳 🍱",
        tr("Sports", "Deportes") to "⚽ 🏀 🎾 🏃 🏊 🚴",
        tr("Travel", "Viajes") to "✈️ 🚗 🚆 🚌 🧳 🏝️",
        tr("Pets", "Mascotas") to "🐶 🐱 🐰 🐾 🐠 🦜",
        tr("Music", "Música") to "🎵 🎧 🎸 🎤 🎹 🥁",
        tr("Celebrations", "Fiestas") to "🎂 🎁 🎉 🎈 🥳 🎊",
        tr("Faces", "Caras") to "😀 😍 😂 😴 🤓 😎",
        tr("Symbols", "Símbolos") to "❤️ ⭐ 🔔 ✅ ⏰ 🔥",
    )
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        for ((title, values) in groups) {
            val available = remember(values) { values.split(' ').filter(::drawableEmoji) }
            if (available.isEmpty()) continue
            Text(title, style = type.labelLarge)
            FlowRow {
                for (value in available) {
                    val selected = glyph == EMOJI + value
                    EmojiPicture(value, Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (selected) colors.secondaryContainer else Color.Transparent)
                        .selectable(selected, role = Role.RadioButton) {
                            input = ""
                            onInvalid(false)
                            focus.clearFocus()
                            setIcon(EMOJI + value)
                        }.padding(5.dp))
                }
            }
        }
    }
}

/* Generated from https://unicode.org/Public/18.0.0/emoji/emoji-test.txt
   Include all qualification forms except standalone components.
UNICODE LICENSE V3

COPYRIGHT AND PERMISSION NOTICE

Copyright © 1991-2026 Unicode, Inc.

NOTICE TO USER: Carefully read the following legal agreement. BY
DOWNLOADING, INSTALLING, COPYING OR OTHERWISE USING DATA FILES, AND/OR
SOFTWARE, YOU UNEQUIVOCALLY ACCEPT, AND AGREE TO BE BOUND BY, ALL OF THE
TERMS AND CONDITIONS OF THIS AGREEMENT. IF YOU DO NOT AGREE, DO NOT
DOWNLOAD, INSTALL, COPY, DISTRIBUTE OR USE THE DATA FILES OR SOFTWARE.

Permission is hereby granted, free of charge, to any person obtaining a
copy of data files and any associated documentation (the "Data Files") or
software and any associated documentation (the "Software") to deal in the
Data Files or Software without restriction, including without limitation
the rights to use, copy, modify, merge, publish, distribute, and/or sell
copies of the Data Files or Software, and to permit persons to whom the
Data Files or Software are furnished to do so, provided that either (a)
this copyright and permission notice appear with all copies of the Data
Files or Software, or (b) this copyright and permission notice appear in
associated Documentation.

THE DATA FILES AND SOFTWARE ARE PROVIDED "AS IS", WITHOUT WARRANTY OF ANY
KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT OF
THIRD PARTY RIGHTS.

IN NO EVENT SHALL THE COPYRIGHT HOLDER OR HOLDERS INCLUDED IN THIS NOTICE
BE LIABLE FOR ANY CLAIM, OR ANY SPECIAL INDIRECT OR CONSEQUENTIAL DAMAGES,
OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS,
WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION,
ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THE DATA
FILES OR SOFTWARE.

Except as contained in this notice, the name of a copyright holder shall
not be used in advertising or otherwise to promote the sale, use or other
dealings in these Data Files or Software without prior written
authorization of the copyright holder.
*/
private val emojiSequences by lazy {
    buildSet {
        addAll("😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 🫠 🫫 😉 😊 😇 🥰 😍 🤩 😘 😗 ☺️ ☺ 😚 😙 🥲 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🫢 🫣".split(' '))
        addAll("🤫 🤔 🫡 🤐 🤨 😐 😑 😶 🫥 😶‍🌫️ 😶‍🌫 😏 😒 🙄 😬 😮‍💨 🤥 🫨 🙂‍↔️ 🙂‍↔ 🙂‍↕️ 🙂‍↕ 😌 😔 😪 🤤 😴 🫩 😷 🤒 🤕 🤢 🤮 🤧 🥵".split(' '))
        addAll("🥶 🥴 😵 😵‍💫 🤯 🤠 🥳 🥸 😎 🤓 🧐 😕 🫤 😟 🙁 ☹️ ☹ 😮 😯 😲 😳 🫪 🥺 🥹 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞".split(' '))
        addAll("😓 😩 😫 🥱 😤 😡 😠 🤬 😈 👿 💀 ☠️ ☠ 💩 🤡 👹 👺 👻 👽 👾 🤖 😺 😸 😹 😻 😼 😽 🙀 😿 😾 🙈 🙉 🙊 💌 💘".split(' '))
        addAll("💝 💖 💗 💓 💞 💕 💟 ❣️ ❣ 💔 ❤️‍🔥 ❤‍🔥 ❤️‍🩹 ❤‍🩹 ❤️ ❤ 🩷 🧡 💛 💚 💙 🩵 💜 🤎 🖤 🩶 🤍 💋 💯 💢 🫯 💥 💫 💦 💨".split(' '))
        addAll("🕳️ 🕳 💬 👁️‍🗨️ 👁‍🗨️ 👁️‍🗨 👁‍🗨 🗨️ 🗨 🗯️ 🗯 💭 💤 👋 👋🏻 👋🏼 👋🏽 👋🏾 👋🏿 🤚 🤚🏻 🤚🏼 🤚🏽 🤚🏾 🤚🏿 🖐️ 🖐 🖐🏻 🖐🏼 🖐🏽 🖐🏾 🖐🏿 ✋ ✋🏻 ✋🏼".split(' '))
        addAll("✋🏽 ✋🏾 ✋🏿 🖖 🖖🏻 🖖🏼 🖖🏽 🖖🏾 🖖🏿 🫱 🫱🏻 🫱🏼 🫱🏽 🫱🏾 🫱🏿 🫲 🫲🏻 🫲🏼 🫲🏽 🫲🏾 🫲🏿 🫳 🫳🏻 🫳🏼 🫳🏽 🫳🏾 🫳🏿 🫴 🫴🏻 🫴🏼 🫴🏽 🫴🏾 🫴🏿 🫷 🫷🏻".split(' '))
        addAll("🫷🏼 🫷🏽 🫷🏾 🫷🏿 🫸 🫸🏻 🫸🏼 🫸🏽 🫸🏾 🫸🏿 👌 👌🏻 👌🏼 👌🏽 👌🏾 👌🏿 🤌 🤌🏻 🤌🏼 🤌🏽 🤌🏾 🤌🏿 🤏 🤏🏻 🤏🏼 🤏🏽 🤏🏾 🤏🏿 ✌️ ✌ ✌🏻 ✌🏼 ✌🏽 ✌🏾 ✌🏿".split(' '))
        addAll("🤞 🤞🏻 🤞🏼 🤞🏽 🤞🏾 🤞🏿 🫰 🫰🏻 🫰🏼 🫰🏽 🫰🏾 🫰🏿 🤟 🤟🏻 🤟🏼 🤟🏽 🤟🏾 🤟🏿 🤘 🤘🏻 🤘🏼 🤘🏽 🤘🏾 🤘🏿 🤙 🤙🏻 🤙🏼 🤙🏽 🤙🏾 🤙🏿 👈 👈🏻 👈🏼 👈🏽 👈🏾".split(' '))
        addAll("👈🏿 👉 👉🏻 👉🏼 👉🏽 👉🏾 👉🏿 👆 👆🏻 👆🏼 👆🏽 👆🏾 👆🏿 🖕 🖕🏻 🖕🏼 🖕🏽 🖕🏾 🖕🏿 👇 👇🏻 👇🏼 👇🏽 👇🏾 👇🏿 ☝️ ☝ ☝🏻 ☝🏼 ☝🏽 ☝🏾 ☝🏿 🫵 🫵🏻 🫵🏼".split(' '))
        addAll("🫵🏽 🫵🏾 🫵🏿 👍 👍🏻 👍🏼 👍🏽 👍🏾 👍🏿 👎 👎🏻 👎🏼 👎🏽 👎🏾 👎🏿 🫹 🫹🏻 🫹🏼 🫹🏽 🫹🏾 🫹🏿 🫺 🫺🏻 🫺🏼 🫺🏽 🫺🏾 🫺🏿 ✊ ✊🏻 ✊🏼 ✊🏽 ✊🏾 ✊🏿 👊 👊🏻".split(' '))
        addAll("👊🏼 👊🏽 👊🏾 👊🏿 🤛 🤛🏻 🤛🏼 🤛🏽 🤛🏾 🤛🏿 🤜 🤜🏻 🤜🏼 🤜🏽 🤜🏾 🤜🏿 👏 👏🏻 👏🏼 👏🏽 👏🏾 👏🏿 🙌 🙌🏻 🙌🏼 🙌🏽 🙌🏾 🙌🏿 🫶 🫶🏻 🫶🏼 🫶🏽 🫶🏾 🫶🏿 👐".split(' '))
        addAll("👐🏻 👐🏼 👐🏽 👐🏾 👐🏿 🤲 🤲🏻 🤲🏼 🤲🏽 🤲🏾 🤲🏿 🤝 🤝🏻 🤝🏼 🤝🏽 🤝🏾 🤝🏿 🫱🏻‍🫲🏼 🫱🏻‍🫲🏽 🫱🏻‍🫲🏾 🫱🏻‍🫲🏿 🫱🏼‍🫲🏻 🫱🏼‍🫲🏽 🫱🏼‍🫲🏾 🫱🏼‍🫲🏿 🫱🏽‍🫲🏻 🫱🏽‍🫲🏼 🫱🏽‍🫲🏾 🫱🏽‍🫲🏿 🫱🏾‍🫲🏻 🫱🏾‍🫲🏼 🫱🏾‍🫲🏽 🫱🏾‍🫲🏿 🫱🏿‍🫲🏻 🫱🏿‍🫲🏼".split(' '))
        addAll("🫱🏿‍🫲🏽 🫱🏿‍🫲🏾 🙏 🙏🏻 🙏🏼 🙏🏽 🙏🏾 🙏🏿 ✍️ ✍ ✍🏻 ✍🏼 ✍🏽 ✍🏾 ✍🏿 💅 💅🏻 💅🏼 💅🏽 💅🏾 💅🏿 🤳 🤳🏻 🤳🏼 🤳🏽 🤳🏾 🤳🏿 💪 💪🏻 💪🏼 💪🏽 💪🏾 💪🏿 🦾 🦿".split(' '))
        addAll("🦵 🦵🏻 🦵🏼 🦵🏽 🦵🏾 🦵🏿 🦶 🦶🏻 🦶🏼 🦶🏽 🦶🏾 🦶🏿 👂 👂🏻 👂🏼 👂🏽 👂🏾 👂🏿 🦻 🦻🏻 🦻🏼 🦻🏽 🦻🏾 🦻🏿 👃 👃🏻 👃🏼 👃🏽 👃🏾 👃🏿 🧠 🫀 🫁 🦷 🦴".split(' '))
        addAll("👀 👁️ 👁 👅 👄 🫦 👶 👶🏻 👶🏼 👶🏽 👶🏾 👶🏿 🧒 🧒🏻 🧒🏼 🧒🏽 🧒🏾 🧒🏿 👦 👦🏻 👦🏼 👦🏽 👦🏾 👦🏿 👧 👧🏻 👧🏼 👧🏽 👧🏾 👧🏿 🧑 🧑🏻 🧑🏼 🧑🏽 🧑🏾".split(' '))
        addAll("🧑🏿 👱 👱🏻 👱🏼 👱🏽 👱🏾 👱🏿 👨 👨🏻 👨🏼 👨🏽 👨🏾 👨🏿 🧔 🧔🏻 🧔🏼 🧔🏽 🧔🏾 🧔🏿 🧔‍♂️ 🧔‍♂ 🧔🏻‍♂️ 🧔🏻‍♂ 🧔🏼‍♂️ 🧔🏼‍♂ 🧔🏽‍♂️ 🧔🏽‍♂ 🧔🏾‍♂️ 🧔🏾‍♂ 🧔🏿‍♂️ 🧔🏿‍♂ 🧔‍♀️ 🧔‍♀ 🧔🏻‍♀️ 🧔🏻‍♀".split(' '))
        addAll("🧔🏼‍♀️ 🧔🏼‍♀ 🧔🏽‍♀️ 🧔🏽‍♀ 🧔🏾‍♀️ 🧔🏾‍♀ 🧔🏿‍♀️ 🧔🏿‍♀ 👨‍🦰 👨🏻‍🦰 👨🏼‍🦰 👨🏽‍🦰 👨🏾‍🦰 👨🏿‍🦰 👨‍🦱 👨🏻‍🦱 👨🏼‍🦱 👨🏽‍🦱 👨🏾‍🦱 👨🏿‍🦱 👨‍🦳 👨🏻‍🦳 👨🏼‍🦳 👨🏽‍🦳 👨🏾‍🦳 👨🏿‍🦳 👨‍🦲 👨🏻‍🦲 👨🏼‍🦲 👨🏽‍🦲 👨🏾‍🦲 👨🏿‍🦲 👩 👩🏻 👩🏼".split(' '))
        addAll("👩🏽 👩🏾 👩🏿 👩‍🦰 👩🏻‍🦰 👩🏼‍🦰 👩🏽‍🦰 👩🏾‍🦰 👩🏿‍🦰 🧑‍🦰 🧑🏻‍🦰 🧑🏼‍🦰 🧑🏽‍🦰 🧑🏾‍🦰 🧑🏿‍🦰 👩‍🦱 👩🏻‍🦱 👩🏼‍🦱 👩🏽‍🦱 👩🏾‍🦱 👩🏿‍🦱 🧑‍🦱 🧑🏻‍🦱 🧑🏼‍🦱 🧑🏽‍🦱 🧑🏾‍🦱 🧑🏿‍🦱 👩‍🦳 👩🏻‍🦳 👩🏼‍🦳 👩🏽‍🦳 👩🏾‍🦳 👩🏿‍🦳 🧑‍🦳 🧑🏻‍🦳".split(' '))
        addAll("🧑🏼‍🦳 🧑🏽‍🦳 🧑🏾‍🦳 🧑🏿‍🦳 👩‍🦲 👩🏻‍🦲 👩🏼‍🦲 👩🏽‍🦲 👩🏾‍🦲 👩🏿‍🦲 🧑‍🦲 🧑🏻‍🦲 🧑🏼‍🦲 🧑🏽‍🦲 🧑🏾‍🦲 🧑🏿‍🦲 👱‍♀️ 👱‍♀ 👱🏻‍♀️ 👱🏻‍♀ 👱🏼‍♀️ 👱🏼‍♀ 👱🏽‍♀️ 👱🏽‍♀ 👱🏾‍♀️ 👱🏾‍♀ 👱🏿‍♀️ 👱🏿‍♀ 👱‍♂️ 👱‍♂ 👱🏻‍♂️ 👱🏻‍♂ 👱🏼‍♂️ 👱🏼‍♂ 👱🏽‍♂️".split(' '))
        addAll("👱🏽‍♂ 👱🏾‍♂️ 👱🏾‍♂ 👱🏿‍♂️ 👱🏿‍♂ 🧓 🧓🏻 🧓🏼 🧓🏽 🧓🏾 🧓🏿 👴 👴🏻 👴🏼 👴🏽 👴🏾 👴🏿 👵 👵🏻 👵🏼 👵🏽 👵🏾 👵🏿 🙍 🙍🏻 🙍🏼 🙍🏽 🙍🏾 🙍🏿 🙍‍♂️ 🙍‍♂ 🙍🏻‍♂️ 🙍🏻‍♂ 🙍🏼‍♂️ 🙍🏼‍♂".split(' '))
        addAll("🙍🏽‍♂️ 🙍🏽‍♂ 🙍🏾‍♂️ 🙍🏾‍♂ 🙍🏿‍♂️ 🙍🏿‍♂ 🙍‍♀️ 🙍‍♀ 🙍🏻‍♀️ 🙍🏻‍♀ 🙍🏼‍♀️ 🙍🏼‍♀ 🙍🏽‍♀️ 🙍🏽‍♀ 🙍🏾‍♀️ 🙍🏾‍♀ 🙍🏿‍♀️ 🙍🏿‍♀ 🙎 🙎🏻 🙎🏼 🙎🏽 🙎🏾 🙎🏿 🙎‍♂️ 🙎‍♂ 🙎🏻‍♂️ 🙎🏻‍♂ 🙎🏼‍♂️ 🙎🏼‍♂ 🙎🏽‍♂️ 🙎🏽‍♂ 🙎🏾‍♂️ 🙎🏾‍♂ 🙎🏿‍♂️".split(' '))
        addAll("🙎🏿‍♂ 🙎‍♀️ 🙎‍♀ 🙎🏻‍♀️ 🙎🏻‍♀ 🙎🏼‍♀️ 🙎🏼‍♀ 🙎🏽‍♀️ 🙎🏽‍♀ 🙎🏾‍♀️ 🙎🏾‍♀ 🙎🏿‍♀️ 🙎🏿‍♀ 🙅 🙅🏻 🙅🏼 🙅🏽 🙅🏾 🙅🏿 🙅‍♂️ 🙅‍♂ 🙅🏻‍♂️ 🙅🏻‍♂ 🙅🏼‍♂️ 🙅🏼‍♂ 🙅🏽‍♂️ 🙅🏽‍♂ 🙅🏾‍♂️ 🙅🏾‍♂ 🙅🏿‍♂️ 🙅🏿‍♂ 🙅‍♀️ 🙅‍♀ 🙅🏻‍♀️ 🙅🏻‍♀".split(' '))
        addAll("🙅🏼‍♀️ 🙅🏼‍♀ 🙅🏽‍♀️ 🙅🏽‍♀ 🙅🏾‍♀️ 🙅🏾‍♀ 🙅🏿‍♀️ 🙅🏿‍♀ 🙆 🙆🏻 🙆🏼 🙆🏽 🙆🏾 🙆🏿 🙆‍♂️ 🙆‍♂ 🙆🏻‍♂️ 🙆🏻‍♂ 🙆🏼‍♂️ 🙆🏼‍♂ 🙆🏽‍♂️ 🙆🏽‍♂ 🙆🏾‍♂️ 🙆🏾‍♂ 🙆🏿‍♂️ 🙆🏿‍♂ 🙆‍♀️ 🙆‍♀ 🙆🏻‍♀️ 🙆🏻‍♀ 🙆🏼‍♀️ 🙆🏼‍♀ 🙆🏽‍♀️ 🙆🏽‍♀ 🙆🏾‍♀️".split(' '))
        addAll("🙆🏾‍♀ 🙆🏿‍♀️ 🙆🏿‍♀ 💁 💁🏻 💁🏼 💁🏽 💁🏾 💁🏿 💁‍♂️ 💁‍♂ 💁🏻‍♂️ 💁🏻‍♂ 💁🏼‍♂️ 💁🏼‍♂ 💁🏽‍♂️ 💁🏽‍♂ 💁🏾‍♂️ 💁🏾‍♂ 💁🏿‍♂️ 💁🏿‍♂ 💁‍♀️ 💁‍♀ 💁🏻‍♀️ 💁🏻‍♀ 💁🏼‍♀️ 💁🏼‍♀ 💁🏽‍♀️ 💁🏽‍♀ 💁🏾‍♀️ 💁🏾‍♀ 💁🏿‍♀️ 💁🏿‍♀ 🙋 🙋🏻".split(' '))
        addAll("🙋🏼 🙋🏽 🙋🏾 🙋🏿 🙋‍♂️ 🙋‍♂ 🙋🏻‍♂️ 🙋🏻‍♂ 🙋🏼‍♂️ 🙋🏼‍♂ 🙋🏽‍♂️ 🙋🏽‍♂ 🙋🏾‍♂️ 🙋🏾‍♂ 🙋🏿‍♂️ 🙋🏿‍♂ 🙋‍♀️ 🙋‍♀ 🙋🏻‍♀️ 🙋🏻‍♀ 🙋🏼‍♀️ 🙋🏼‍♀ 🙋🏽‍♀️ 🙋🏽‍♀ 🙋🏾‍♀️ 🙋🏾‍♀ 🙋🏿‍♀️ 🙋🏿‍♀ 🧏 🧏🏻 🧏🏼 🧏🏽 🧏🏾 🧏🏿 🧏‍♂️".split(' '))
        addAll("🧏‍♂ 🧏🏻‍♂️ 🧏🏻‍♂ 🧏🏼‍♂️ 🧏🏼‍♂ 🧏🏽‍♂️ 🧏🏽‍♂ 🧏🏾‍♂️ 🧏🏾‍♂ 🧏🏿‍♂️ 🧏🏿‍♂ 🧏‍♀️ 🧏‍♀ 🧏🏻‍♀️ 🧏🏻‍♀ 🧏🏼‍♀️ 🧏🏼‍♀ 🧏🏽‍♀️ 🧏🏽‍♀ 🧏🏾‍♀️ 🧏🏾‍♀ 🧏🏿‍♀️ 🧏🏿‍♀ 🙇 🙇🏻 🙇🏼 🙇🏽 🙇🏾 🙇🏿 🙇‍♂️ 🙇‍♂ 🙇🏻‍♂️ 🙇🏻‍♂ 🙇🏼‍♂️ 🙇🏼‍♂".split(' '))
        addAll("🙇🏽‍♂️ 🙇🏽‍♂ 🙇🏾‍♂️ 🙇🏾‍♂ 🙇🏿‍♂️ 🙇🏿‍♂ 🙇‍♀️ 🙇‍♀ 🙇🏻‍♀️ 🙇🏻‍♀ 🙇🏼‍♀️ 🙇🏼‍♀ 🙇🏽‍♀️ 🙇🏽‍♀ 🙇🏾‍♀️ 🙇🏾‍♀ 🙇🏿‍♀️ 🙇🏿‍♀ 🤦 🤦🏻 🤦🏼 🤦🏽 🤦🏾 🤦🏿 🤦‍♂️ 🤦‍♂ 🤦🏻‍♂️ 🤦🏻‍♂ 🤦🏼‍♂️ 🤦🏼‍♂ 🤦🏽‍♂️ 🤦🏽‍♂ 🤦🏾‍♂️ 🤦🏾‍♂ 🤦🏿‍♂️".split(' '))
        addAll("🤦🏿‍♂ 🤦‍♀️ 🤦‍♀ 🤦🏻‍♀️ 🤦🏻‍♀ 🤦🏼‍♀️ 🤦🏼‍♀ 🤦🏽‍♀️ 🤦🏽‍♀ 🤦🏾‍♀️ 🤦🏾‍♀ 🤦🏿‍♀️ 🤦🏿‍♀ 🤷 🤷🏻 🤷🏼 🤷🏽 🤷🏾 🤷🏿 🤷‍♂️ 🤷‍♂ 🤷🏻‍♂️ 🤷🏻‍♂ 🤷🏼‍♂️ 🤷🏼‍♂ 🤷🏽‍♂️ 🤷🏽‍♂ 🤷🏾‍♂️ 🤷🏾‍♂ 🤷🏿‍♂️ 🤷🏿‍♂ 🤷‍♀️ 🤷‍♀ 🤷🏻‍♀️ 🤷🏻‍♀".split(' '))
        addAll("🤷🏼‍♀️ 🤷🏼‍♀ 🤷🏽‍♀️ 🤷🏽‍♀ 🤷🏾‍♀️ 🤷🏾‍♀ 🤷🏿‍♀️ 🤷🏿‍♀ 🧑‍⚕️ 🧑‍⚕ 🧑🏻‍⚕️ 🧑🏻‍⚕ 🧑🏼‍⚕️ 🧑🏼‍⚕ 🧑🏽‍⚕️ 🧑🏽‍⚕ 🧑🏾‍⚕️ 🧑🏾‍⚕ 🧑🏿‍⚕️ 🧑🏿‍⚕ 👨‍⚕️ 👨‍⚕ 👨🏻‍⚕️ 👨🏻‍⚕ 👨🏼‍⚕️ 👨🏼‍⚕ 👨🏽‍⚕️ 👨🏽‍⚕ 👨🏾‍⚕️ 👨🏾‍⚕ 👨🏿‍⚕️ 👨🏿‍⚕ 👩‍⚕️ 👩‍⚕ 👩🏻‍⚕️".split(' '))
        addAll("👩🏻‍⚕ 👩🏼‍⚕️ 👩🏼‍⚕ 👩🏽‍⚕️ 👩🏽‍⚕ 👩🏾‍⚕️ 👩🏾‍⚕ 👩🏿‍⚕️ 👩🏿‍⚕ 🧑‍🎓 🧑🏻‍🎓 🧑🏼‍🎓 🧑🏽‍🎓 🧑🏾‍🎓 🧑🏿‍🎓 👨‍🎓 👨🏻‍🎓 👨🏼‍🎓 👨🏽‍🎓 👨🏾‍🎓 👨🏿‍🎓 👩‍🎓 👩🏻‍🎓 👩🏼‍🎓 👩🏽‍🎓 👩🏾‍🎓 👩🏿‍🎓 🧑‍🏫 🧑🏻‍🏫 🧑🏼‍🏫 🧑🏽‍🏫 🧑🏾‍🏫 🧑🏿‍🏫 👨‍🏫 👨🏻‍🏫".split(' '))
        addAll("👨🏼‍🏫 👨🏽‍🏫 👨🏾‍🏫 👨🏿‍🏫 👩‍🏫 👩🏻‍🏫 👩🏼‍🏫 👩🏽‍🏫 👩🏾‍🏫 👩🏿‍🏫 🧑‍⚖️ 🧑‍⚖ 🧑🏻‍⚖️ 🧑🏻‍⚖ 🧑🏼‍⚖️ 🧑🏼‍⚖ 🧑🏽‍⚖️ 🧑🏽‍⚖ 🧑🏾‍⚖️ 🧑🏾‍⚖ 🧑🏿‍⚖️ 🧑🏿‍⚖ 👨‍⚖️ 👨‍⚖ 👨🏻‍⚖️ 👨🏻‍⚖ 👨🏼‍⚖️ 👨🏼‍⚖ 👨🏽‍⚖️ 👨🏽‍⚖ 👨🏾‍⚖️ 👨🏾‍⚖ 👨🏿‍⚖️ 👨🏿‍⚖ 👩‍⚖️".split(' '))
        addAll("👩‍⚖ 👩🏻‍⚖️ 👩🏻‍⚖ 👩🏼‍⚖️ 👩🏼‍⚖ 👩🏽‍⚖️ 👩🏽‍⚖ 👩🏾‍⚖️ 👩🏾‍⚖ 👩🏿‍⚖️ 👩🏿‍⚖ 🧑‍🌾 🧑🏻‍🌾 🧑🏼‍🌾 🧑🏽‍🌾 🧑🏾‍🌾 🧑🏿‍🌾 👨‍🌾 👨🏻‍🌾 👨🏼‍🌾 👨🏽‍🌾 👨🏾‍🌾 👨🏿‍🌾 👩‍🌾 👩🏻‍🌾 👩🏼‍🌾 👩🏽‍🌾 👩🏾‍🌾 👩🏿‍🌾 🧑‍🍳 🧑🏻‍🍳 🧑🏼‍🍳 🧑🏽‍🍳 🧑🏾‍🍳 🧑🏿‍🍳".split(' '))
        addAll("👨‍🍳 👨🏻‍🍳 👨🏼‍🍳 👨🏽‍🍳 👨🏾‍🍳 👨🏿‍🍳 👩‍🍳 👩🏻‍🍳 👩🏼‍🍳 👩🏽‍🍳 👩🏾‍🍳 👩🏿‍🍳 🧑‍🔧 🧑🏻‍🔧 🧑🏼‍🔧 🧑🏽‍🔧 🧑🏾‍🔧 🧑🏿‍🔧 👨‍🔧 👨🏻‍🔧 👨🏼‍🔧 👨🏽‍🔧 👨🏾‍🔧 👨🏿‍🔧 👩‍🔧 👩🏻‍🔧 👩🏼‍🔧 👩🏽‍🔧 👩🏾‍🔧 👩🏿‍🔧 🧑‍🏭 🧑🏻‍🏭 🧑🏼‍🏭 🧑🏽‍🏭 🧑🏾‍🏭".split(' '))
        addAll("🧑🏿‍🏭 👨‍🏭 👨🏻‍🏭 👨🏼‍🏭 👨🏽‍🏭 👨🏾‍🏭 👨🏿‍🏭 👩‍🏭 👩🏻‍🏭 👩🏼‍🏭 👩🏽‍🏭 👩🏾‍🏭 👩🏿‍🏭 🧑‍💼 🧑🏻‍💼 🧑🏼‍💼 🧑🏽‍💼 🧑🏾‍💼 🧑🏿‍💼 👨‍💼 👨🏻‍💼 👨🏼‍💼 👨🏽‍💼 👨🏾‍💼 👨🏿‍💼 👩‍💼 👩🏻‍💼 👩🏼‍💼 👩🏽‍💼 👩🏾‍💼 👩🏿‍💼 🧑‍🔬 🧑🏻‍🔬 🧑🏼‍🔬 🧑🏽‍🔬".split(' '))
        addAll("🧑🏾‍🔬 🧑🏿‍🔬 👨‍🔬 👨🏻‍🔬 👨🏼‍🔬 👨🏽‍🔬 👨🏾‍🔬 👨🏿‍🔬 👩‍🔬 👩🏻‍🔬 👩🏼‍🔬 👩🏽‍🔬 👩🏾‍🔬 👩🏿‍🔬 🧑‍💻 🧑🏻‍💻 🧑🏼‍💻 🧑🏽‍💻 🧑🏾‍💻 🧑🏿‍💻 👨‍💻 👨🏻‍💻 👨🏼‍💻 👨🏽‍💻 👨🏾‍💻 👨🏿‍💻 👩‍💻 👩🏻‍💻 👩🏼‍💻 👩🏽‍💻 👩🏾‍💻 👩🏿‍💻 🧑‍🎤 🧑🏻‍🎤 🧑🏼‍🎤".split(' '))
        addAll("🧑🏽‍🎤 🧑🏾‍🎤 🧑🏿‍🎤 👨‍🎤 👨🏻‍🎤 👨🏼‍🎤 👨🏽‍🎤 👨🏾‍🎤 👨🏿‍🎤 👩‍🎤 👩🏻‍🎤 👩🏼‍🎤 👩🏽‍🎤 👩🏾‍🎤 👩🏿‍🎤 🧑‍🎨 🧑🏻‍🎨 🧑🏼‍🎨 🧑🏽‍🎨 🧑🏾‍🎨 🧑🏿‍🎨 👨‍🎨 👨🏻‍🎨 👨🏼‍🎨 👨🏽‍🎨 👨🏾‍🎨 👨🏿‍🎨 👩‍🎨 👩🏻‍🎨 👩🏼‍🎨 👩🏽‍🎨 👩🏾‍🎨 👩🏿‍🎨 🧑‍✈️ 🧑‍✈".split(' '))
        addAll("🧑🏻‍✈️ 🧑🏻‍✈ 🧑🏼‍✈️ 🧑🏼‍✈ 🧑🏽‍✈️ 🧑🏽‍✈ 🧑🏾‍✈️ 🧑🏾‍✈ 🧑🏿‍✈️ 🧑🏿‍✈ 👨‍✈️ 👨‍✈ 👨🏻‍✈️ 👨🏻‍✈ 👨🏼‍✈️ 👨🏼‍✈ 👨🏽‍✈️ 👨🏽‍✈ 👨🏾‍✈️ 👨🏾‍✈ 👨🏿‍✈️ 👨🏿‍✈ 👩‍✈️ 👩‍✈ 👩🏻‍✈️ 👩🏻‍✈ 👩🏼‍✈️ 👩🏼‍✈ 👩🏽‍✈️ 👩🏽‍✈ 👩🏾‍✈️ 👩🏾‍✈ 👩🏿‍✈️ 👩🏿‍✈ 🧑‍🚀".split(' '))
        addAll("🧑🏻‍🚀 🧑🏼‍🚀 🧑🏽‍🚀 🧑🏾‍🚀 🧑🏿‍🚀 👨‍🚀 👨🏻‍🚀 👨🏼‍🚀 👨🏽‍🚀 👨🏾‍🚀 👨🏿‍🚀 👩‍🚀 👩🏻‍🚀 👩🏼‍🚀 👩🏽‍🚀 👩🏾‍🚀 👩🏿‍🚀 🧑‍🚒 🧑🏻‍🚒 🧑🏼‍🚒 🧑🏽‍🚒 🧑🏾‍🚒 🧑🏿‍🚒 👨‍🚒 👨🏻‍🚒 👨🏼‍🚒 👨🏽‍🚒 👨🏾‍🚒 👨🏿‍🚒 👩‍🚒 👩🏻‍🚒 👩🏼‍🚒 👩🏽‍🚒 👩🏾‍🚒 👩🏿‍🚒".split(' '))
        addAll("👮 👮🏻 👮🏼 👮🏽 👮🏾 👮🏿 👮‍♂️ 👮‍♂ 👮🏻‍♂️ 👮🏻‍♂ 👮🏼‍♂️ 👮🏼‍♂ 👮🏽‍♂️ 👮🏽‍♂ 👮🏾‍♂️ 👮🏾‍♂ 👮🏿‍♂️ 👮🏿‍♂ 👮‍♀️ 👮‍♀ 👮🏻‍♀️ 👮🏻‍♀ 👮🏼‍♀️ 👮🏼‍♀ 👮🏽‍♀️ 👮🏽‍♀ 👮🏾‍♀️ 👮🏾‍♀ 👮🏿‍♀️ 👮🏿‍♀ 🕵️ 🕵 🕵🏻 🕵🏼 🕵🏽".split(' '))
        addAll("🕵🏾 🕵🏿 🕵️‍♂️ 🕵‍♂️ 🕵️‍♂ 🕵‍♂ 🕵🏻‍♂️ 🕵🏻‍♂ 🕵🏼‍♂️ 🕵🏼‍♂ 🕵🏽‍♂️ 🕵🏽‍♂ 🕵🏾‍♂️ 🕵🏾‍♂ 🕵🏿‍♂️ 🕵🏿‍♂ 🕵️‍♀️ 🕵‍♀️ 🕵️‍♀ 🕵‍♀ 🕵🏻‍♀️ 🕵🏻‍♀ 🕵🏼‍♀️ 🕵🏼‍♀ 🕵🏽‍♀️ 🕵🏽‍♀ 🕵🏾‍♀️ 🕵🏾‍♀ 🕵🏿‍♀️ 🕵🏿‍♀ 💂 💂🏻 💂🏼 💂🏽 💂🏾".split(' '))
        addAll("💂🏿 💂‍♂️ 💂‍♂ 💂🏻‍♂️ 💂🏻‍♂ 💂🏼‍♂️ 💂🏼‍♂ 💂🏽‍♂️ 💂🏽‍♂ 💂🏾‍♂️ 💂🏾‍♂ 💂🏿‍♂️ 💂🏿‍♂ 💂‍♀️ 💂‍♀ 💂🏻‍♀️ 💂🏻‍♀ 💂🏼‍♀️ 💂🏼‍♀ 💂🏽‍♀️ 💂🏽‍♀ 💂🏾‍♀️ 💂🏾‍♀ 💂🏿‍♀️ 💂🏿‍♀ 🥷 🥷🏻 🥷🏼 🥷🏽 🥷🏾 🥷🏿 👷 👷🏻 👷🏼 👷🏽".split(' '))
        addAll("👷🏾 👷🏿 👷‍♂️ 👷‍♂ 👷🏻‍♂️ 👷🏻‍♂ 👷🏼‍♂️ 👷🏼‍♂ 👷🏽‍♂️ 👷🏽‍♂ 👷🏾‍♂️ 👷🏾‍♂ 👷🏿‍♂️ 👷🏿‍♂ 👷‍♀️ 👷‍♀ 👷🏻‍♀️ 👷🏻‍♀ 👷🏼‍♀️ 👷🏼‍♀ 👷🏽‍♀️ 👷🏽‍♀ 👷🏾‍♀️ 👷🏾‍♀ 👷🏿‍♀️ 👷🏿‍♀ 🫅 🫅🏻 🫅🏼 🫅🏽 🫅🏾 🫅🏿 🤴 🤴🏻 🤴🏼".split(' '))
        addAll("🤴🏽 🤴🏾 🤴🏿 👸 👸🏻 👸🏼 👸🏽 👸🏾 👸🏿 👳 👳🏻 👳🏼 👳🏽 👳🏾 👳🏿 👳‍♂️ 👳‍♂ 👳🏻‍♂️ 👳🏻‍♂ 👳🏼‍♂️ 👳🏼‍♂ 👳🏽‍♂️ 👳🏽‍♂ 👳🏾‍♂️ 👳🏾‍♂ 👳🏿‍♂️ 👳🏿‍♂ 👳‍♀️ 👳‍♀ 👳🏻‍♀️ 👳🏻‍♀ 👳🏼‍♀️ 👳🏼‍♀ 👳🏽‍♀️ 👳🏽‍♀".split(' '))
        addAll("👳🏾‍♀️ 👳🏾‍♀ 👳🏿‍♀️ 👳🏿‍♀ 👲 👲🏻 👲🏼 👲🏽 👲🏾 👲🏿 🧕 🧕🏻 🧕🏼 🧕🏽 🧕🏾 🧕🏿 🤵 🤵🏻 🤵🏼 🤵🏽 🤵🏾 🤵🏿 🤵‍♂️ 🤵‍♂ 🤵🏻‍♂️ 🤵🏻‍♂ 🤵🏼‍♂️ 🤵🏼‍♂ 🤵🏽‍♂️ 🤵🏽‍♂ 🤵🏾‍♂️ 🤵🏾‍♂ 🤵🏿‍♂️ 🤵🏿‍♂ 🤵‍♀️".split(' '))
        addAll("🤵‍♀ 🤵🏻‍♀️ 🤵🏻‍♀ 🤵🏼‍♀️ 🤵🏼‍♀ 🤵🏽‍♀️ 🤵🏽‍♀ 🤵🏾‍♀️ 🤵🏾‍♀ 🤵🏿‍♀️ 🤵🏿‍♀ 👰 👰🏻 👰🏼 👰🏽 👰🏾 👰🏿 👰‍♂️ 👰‍♂ 👰🏻‍♂️ 👰🏻‍♂ 👰🏼‍♂️ 👰🏼‍♂ 👰🏽‍♂️ 👰🏽‍♂ 👰🏾‍♂️ 👰🏾‍♂ 👰🏿‍♂️ 👰🏿‍♂ 👰‍♀️ 👰‍♀ 👰🏻‍♀️ 👰🏻‍♀ 👰🏼‍♀️ 👰🏼‍♀".split(' '))
        addAll("👰🏽‍♀️ 👰🏽‍♀ 👰🏾‍♀️ 👰🏾‍♀ 👰🏿‍♀️ 👰🏿‍♀ 🤰 🤰🏻 🤰🏼 🤰🏽 🤰🏾 🤰🏿 🫃 🫃🏻 🫃🏼 🫃🏽 🫃🏾 🫃🏿 🫄 🫄🏻 🫄🏼 🫄🏽 🫄🏾 🫄🏿 🤱 🤱🏻 🤱🏼 🤱🏽 🤱🏾 🤱🏿 👩‍🍼 👩🏻‍🍼 👩🏼‍🍼 👩🏽‍🍼 👩🏾‍🍼".split(' '))
        addAll("👩🏿‍🍼 👨‍🍼 👨🏻‍🍼 👨🏼‍🍼 👨🏽‍🍼 👨🏾‍🍼 👨🏿‍🍼 🧑‍🍼 🧑🏻‍🍼 🧑🏼‍🍼 🧑🏽‍🍼 🧑🏾‍🍼 🧑🏿‍🍼 👼 👼🏻 👼🏼 👼🏽 👼🏾 👼🏿 🎅 🎅🏻 🎅🏼 🎅🏽 🎅🏾 🎅🏿 🤶 🤶🏻 🤶🏼 🤶🏽 🤶🏾 🤶🏿 🧑‍🎄 🧑🏻‍🎄 🧑🏼‍🎄 🧑🏽‍🎄".split(' '))
        addAll("🧑🏾‍🎄 🧑🏿‍🎄 🦸 🦸🏻 🦸🏼 🦸🏽 🦸🏾 🦸🏿 🦸‍♂️ 🦸‍♂ 🦸🏻‍♂️ 🦸🏻‍♂ 🦸🏼‍♂️ 🦸🏼‍♂ 🦸🏽‍♂️ 🦸🏽‍♂ 🦸🏾‍♂️ 🦸🏾‍♂ 🦸🏿‍♂️ 🦸🏿‍♂ 🦸‍♀️ 🦸‍♀ 🦸🏻‍♀️ 🦸🏻‍♀ 🦸🏼‍♀️ 🦸🏼‍♀ 🦸🏽‍♀️ 🦸🏽‍♀ 🦸🏾‍♀️ 🦸🏾‍♀ 🦸🏿‍♀️ 🦸🏿‍♀ 🦹 🦹🏻 🦹🏼".split(' '))
        addAll("🦹🏽 🦹🏾 🦹🏿 🦹‍♂️ 🦹‍♂ 🦹🏻‍♂️ 🦹🏻‍♂ 🦹🏼‍♂️ 🦹🏼‍♂ 🦹🏽‍♂️ 🦹🏽‍♂ 🦹🏾‍♂️ 🦹🏾‍♂ 🦹🏿‍♂️ 🦹🏿‍♂ 🦹‍♀️ 🦹‍♀ 🦹🏻‍♀️ 🦹🏻‍♀ 🦹🏼‍♀️ 🦹🏼‍♀ 🦹🏽‍♀️ 🦹🏽‍♀ 🦹🏾‍♀️ 🦹🏾‍♀ 🦹🏿‍♀️ 🦹🏿‍♀ 🧙 🧙🏻 🧙🏼 🧙🏽 🧙🏾 🧙🏿 🧙‍♂️ 🧙‍♂".split(' '))
        addAll("🧙🏻‍♂️ 🧙🏻‍♂ 🧙🏼‍♂️ 🧙🏼‍♂ 🧙🏽‍♂️ 🧙🏽‍♂ 🧙🏾‍♂️ 🧙🏾‍♂ 🧙🏿‍♂️ 🧙🏿‍♂ 🧙‍♀️ 🧙‍♀ 🧙🏻‍♀️ 🧙🏻‍♀ 🧙🏼‍♀️ 🧙🏼‍♀ 🧙🏽‍♀️ 🧙🏽‍♀ 🧙🏾‍♀️ 🧙🏾‍♀ 🧙🏿‍♀️ 🧙🏿‍♀ 🧚 🧚🏻 🧚🏼 🧚🏽 🧚🏾 🧚🏿 🧚‍♂️ 🧚‍♂ 🧚🏻‍♂️ 🧚🏻‍♂ 🧚🏼‍♂️ 🧚🏼‍♂ 🧚🏽‍♂️".split(' '))
        addAll("🧚🏽‍♂ 🧚🏾‍♂️ 🧚🏾‍♂ 🧚🏿‍♂️ 🧚🏿‍♂ 🧚‍♀️ 🧚‍♀ 🧚🏻‍♀️ 🧚🏻‍♀ 🧚🏼‍♀️ 🧚🏼‍♀ 🧚🏽‍♀️ 🧚🏽‍♀ 🧚🏾‍♀️ 🧚🏾‍♀ 🧚🏿‍♀️ 🧚🏿‍♀ 🧛 🧛🏻 🧛🏼 🧛🏽 🧛🏾 🧛🏿 🧛‍♂️ 🧛‍♂ 🧛🏻‍♂️ 🧛🏻‍♂ 🧛🏼‍♂️ 🧛🏼‍♂ 🧛🏽‍♂️ 🧛🏽‍♂ 🧛🏾‍♂️ 🧛🏾‍♂ 🧛🏿‍♂️ 🧛🏿‍♂".split(' '))
        addAll("🧛‍♀️ 🧛‍♀ 🧛🏻‍♀️ 🧛🏻‍♀ 🧛🏼‍♀️ 🧛🏼‍♀ 🧛🏽‍♀️ 🧛🏽‍♀ 🧛🏾‍♀️ 🧛🏾‍♀ 🧛🏿‍♀️ 🧛🏿‍♀ 🧜 🧜🏻 🧜🏼 🧜🏽 🧜🏾 🧜🏿 🧜‍♂️ 🧜‍♂ 🧜🏻‍♂️ 🧜🏻‍♂ 🧜🏼‍♂️ 🧜🏼‍♂ 🧜🏽‍♂️ 🧜🏽‍♂ 🧜🏾‍♂️ 🧜🏾‍♂ 🧜🏿‍♂️ 🧜🏿‍♂ 🧜‍♀️ 🧜‍♀ 🧜🏻‍♀️ 🧜🏻‍♀ 🧜🏼‍♀️".split(' '))
        addAll("🧜🏼‍♀ 🧜🏽‍♀️ 🧜🏽‍♀ 🧜🏾‍♀️ 🧜🏾‍♀ 🧜🏿‍♀️ 🧜🏿‍♀ 🧝 🧝🏻 🧝🏼 🧝🏽 🧝🏾 🧝🏿 🧝‍♂️ 🧝‍♂ 🧝🏻‍♂️ 🧝🏻‍♂ 🧝🏼‍♂️ 🧝🏼‍♂ 🧝🏽‍♂️ 🧝🏽‍♂ 🧝🏾‍♂️ 🧝🏾‍♂ 🧝🏿‍♂️ 🧝🏿‍♂ 🧝‍♀️ 🧝‍♀ 🧝🏻‍♀️ 🧝🏻‍♀ 🧝🏼‍♀️ 🧝🏼‍♀ 🧝🏽‍♀️ 🧝🏽‍♀ 🧝🏾‍♀️ 🧝🏾‍♀".split(' '))
        addAll("🧝🏿‍♀️ 🧝🏿‍♀ 🧞 🧞‍♂️ 🧞‍♂ 🧞‍♀️ 🧞‍♀ 🧟 🧟‍♂️ 🧟‍♂ 🧟‍♀️ 🧟‍♀ 🧌 🫈 💆 💆🏻 💆🏼 💆🏽 💆🏾 💆🏿 💆‍♂️ 💆‍♂ 💆🏻‍♂️ 💆🏻‍♂ 💆🏼‍♂️ 💆🏼‍♂ 💆🏽‍♂️ 💆🏽‍♂ 💆🏾‍♂️ 💆🏾‍♂ 💆🏿‍♂️ 💆🏿‍♂ 💆‍♀️ 💆‍♀ 💆🏻‍♀️".split(' '))
        addAll("💆🏻‍♀ 💆🏼‍♀️ 💆🏼‍♀ 💆🏽‍♀️ 💆🏽‍♀ 💆🏾‍♀️ 💆🏾‍♀ 💆🏿‍♀️ 💆🏿‍♀ 💇 💇🏻 💇🏼 💇🏽 💇🏾 💇🏿 💇‍♂️ 💇‍♂ 💇🏻‍♂️ 💇🏻‍♂ 💇🏼‍♂️ 💇🏼‍♂ 💇🏽‍♂️ 💇🏽‍♂ 💇🏾‍♂️ 💇🏾‍♂ 💇🏿‍♂️ 💇🏿‍♂ 💇‍♀️ 💇‍♀ 💇🏻‍♀️ 💇🏻‍♀ 💇🏼‍♀️ 💇🏼‍♀ 💇🏽‍♀️ 💇🏽‍♀".split(' '))
        addAll("💇🏾‍♀️ 💇🏾‍♀ 💇🏿‍♀️ 💇🏿‍♀ 🚶 🚶🏻 🚶🏼 🚶🏽 🚶🏾 🚶🏿 🚶‍♂️ 🚶‍♂ 🚶🏻‍♂️ 🚶🏻‍♂ 🚶🏼‍♂️ 🚶🏼‍♂ 🚶🏽‍♂️ 🚶🏽‍♂ 🚶🏾‍♂️ 🚶🏾‍♂ 🚶🏿‍♂️ 🚶🏿‍♂ 🚶‍♀️ 🚶‍♀ 🚶🏻‍♀️ 🚶🏻‍♀ 🚶🏼‍♀️ 🚶🏼‍♀ 🚶🏽‍♀️ 🚶🏽‍♀ 🚶🏾‍♀️ 🚶🏾‍♀ 🚶🏿‍♀️ 🚶🏿‍♀ 🚶‍➡️".split(' '))
        addAll("🚶‍➡ 🚶🏻‍➡️ 🚶🏻‍➡ 🚶🏼‍➡️ 🚶🏼‍➡ 🚶🏽‍➡️ 🚶🏽‍➡ 🚶🏾‍➡️ 🚶🏾‍➡ 🚶🏿‍➡️ 🚶🏿‍➡ 🚶‍♀️‍➡️ 🚶‍♀‍➡️ 🚶‍♀️‍➡ 🚶‍♀‍➡ 🚶🏻‍♀️‍➡️ 🚶🏻‍♀‍➡️ 🚶🏻‍♀️‍➡ 🚶🏻‍♀‍➡ 🚶🏼‍♀️‍➡️ 🚶🏼‍♀‍➡️ 🚶🏼‍♀️‍➡ 🚶🏼‍♀‍➡ 🚶🏽‍♀️‍➡️ 🚶🏽‍♀‍➡️ 🚶🏽‍♀️‍➡ 🚶🏽‍♀‍➡ 🚶🏾‍♀️‍➡️ 🚶🏾‍♀‍➡️ 🚶🏾‍♀️‍➡ 🚶🏾‍♀‍➡ 🚶🏿‍♀️‍➡️ 🚶🏿‍♀‍➡️ 🚶🏿‍♀️‍➡ 🚶🏿‍♀‍➡".split(' '))
        addAll("🚶‍♂️‍➡️ 🚶‍♂‍➡️ 🚶‍♂️‍➡ 🚶‍♂‍➡ 🚶🏻‍♂️‍➡️ 🚶🏻‍♂‍➡️ 🚶🏻‍♂️‍➡ 🚶🏻‍♂‍➡ 🚶🏼‍♂️‍➡️ 🚶🏼‍♂‍➡️ 🚶🏼‍♂️‍➡ 🚶🏼‍♂‍➡ 🚶🏽‍♂️‍➡️ 🚶🏽‍♂‍➡️ 🚶🏽‍♂️‍➡ 🚶🏽‍♂‍➡ 🚶🏾‍♂️‍➡️ 🚶🏾‍♂‍➡️ 🚶🏾‍♂️‍➡ 🚶🏾‍♂‍➡ 🚶🏿‍♂️‍➡️ 🚶🏿‍♂‍➡️ 🚶🏿‍♂️‍➡ 🚶🏿‍♂‍➡ 🧍 🧍🏻 🧍🏼 🧍🏽 🧍🏾 🧍🏿 🧍‍♂️ 🧍‍♂ 🧍🏻‍♂️ 🧍🏻‍♂ 🧍🏼‍♂️".split(' '))
        addAll("🧍🏼‍♂ 🧍🏽‍♂️ 🧍🏽‍♂ 🧍🏾‍♂️ 🧍🏾‍♂ 🧍🏿‍♂️ 🧍🏿‍♂ 🧍‍♀️ 🧍‍♀ 🧍🏻‍♀️ 🧍🏻‍♀ 🧍🏼‍♀️ 🧍🏼‍♀ 🧍🏽‍♀️ 🧍🏽‍♀ 🧍🏾‍♀️ 🧍🏾‍♀ 🧍🏿‍♀️ 🧍🏿‍♀ 🧎 🧎🏻 🧎🏼 🧎🏽 🧎🏾 🧎🏿 🧎‍♂️ 🧎‍♂ 🧎🏻‍♂️ 🧎🏻‍♂ 🧎🏼‍♂️ 🧎🏼‍♂ 🧎🏽‍♂️ 🧎🏽‍♂ 🧎🏾‍♂️ 🧎🏾‍♂".split(' '))
        addAll("🧎🏿‍♂️ 🧎🏿‍♂ 🧎‍♀️ 🧎‍♀ 🧎🏻‍♀️ 🧎🏻‍♀ 🧎🏼‍♀️ 🧎🏼‍♀ 🧎🏽‍♀️ 🧎🏽‍♀ 🧎🏾‍♀️ 🧎🏾‍♀ 🧎🏿‍♀️ 🧎🏿‍♀ 🧎‍➡️ 🧎‍➡ 🧎🏻‍➡️ 🧎🏻‍➡ 🧎🏼‍➡️ 🧎🏼‍➡ 🧎🏽‍➡️ 🧎🏽‍➡ 🧎🏾‍➡️ 🧎🏾‍➡ 🧎🏿‍➡️ 🧎🏿‍➡ 🧎‍♀️‍➡️ 🧎‍♀‍➡️ 🧎‍♀️‍➡ 🧎‍♀‍➡ 🧎🏻‍♀️‍➡️ 🧎🏻‍♀‍➡️ 🧎🏻‍♀️‍➡ 🧎🏻‍♀‍➡ 🧎🏼‍♀️‍➡️".split(' '))
        addAll("🧎🏼‍♀‍➡️ 🧎🏼‍♀️‍➡ 🧎🏼‍♀‍➡ 🧎🏽‍♀️‍➡️ 🧎🏽‍♀‍➡️ 🧎🏽‍♀️‍➡ 🧎🏽‍♀‍➡ 🧎🏾‍♀️‍➡️ 🧎🏾‍♀‍➡️ 🧎🏾‍♀️‍➡ 🧎🏾‍♀‍➡ 🧎🏿‍♀️‍➡️ 🧎🏿‍♀‍➡️ 🧎🏿‍♀️‍➡ 🧎🏿‍♀‍➡ 🧎‍♂️‍➡️ 🧎‍♂‍➡️ 🧎‍♂️‍➡ 🧎‍♂‍➡ 🧎🏻‍♂️‍➡️ 🧎🏻‍♂‍➡️ 🧎🏻‍♂️‍➡ 🧎🏻‍♂‍➡ 🧎🏼‍♂️‍➡️ 🧎🏼‍♂‍➡️ 🧎🏼‍♂️‍➡ 🧎🏼‍♂‍➡ 🧎🏽‍♂️‍➡️ 🧎🏽‍♂‍➡️ 🧎🏽‍♂️‍➡ 🧎🏽‍♂‍➡ 🧎🏾‍♂️‍➡️ 🧎🏾‍♂‍➡️ 🧎🏾‍♂️‍➡ 🧎🏾‍♂‍➡".split(' '))
        addAll("🧎🏿‍♂️‍➡️ 🧎🏿‍♂‍➡️ 🧎🏿‍♂️‍➡ 🧎🏿‍♂‍➡ 🧑‍🦯 🧑🏻‍🦯 🧑🏼‍🦯 🧑🏽‍🦯 🧑🏾‍🦯 🧑🏿‍🦯 🧑‍🦯‍➡️ 🧑‍🦯‍➡ 🧑🏻‍🦯‍➡️ 🧑🏻‍🦯‍➡ 🧑🏼‍🦯‍➡️ 🧑🏼‍🦯‍➡ 🧑🏽‍🦯‍➡️ 🧑🏽‍🦯‍➡ 🧑🏾‍🦯‍➡️ 🧑🏾‍🦯‍➡ 🧑🏿‍🦯‍➡️ 🧑🏿‍🦯‍➡ 👨‍🦯 👨🏻‍🦯 👨🏼‍🦯 👨🏽‍🦯 👨🏾‍🦯 👨🏿‍🦯 👨‍🦯‍➡️ 👨‍🦯‍➡ 👨🏻‍🦯‍➡️ 👨🏻‍🦯‍➡ 👨🏼‍🦯‍➡️ 👨🏼‍🦯‍➡ 👨🏽‍🦯‍➡️".split(' '))
        addAll("👨🏽‍🦯‍➡ 👨🏾‍🦯‍➡️ 👨🏾‍🦯‍➡ 👨🏿‍🦯‍➡️ 👨🏿‍🦯‍➡ 👩‍🦯 👩🏻‍🦯 👩🏼‍🦯 👩🏽‍🦯 👩🏾‍🦯 👩🏿‍🦯 👩‍🦯‍➡️ 👩‍🦯‍➡ 👩🏻‍🦯‍➡️ 👩🏻‍🦯‍➡ 👩🏼‍🦯‍➡️ 👩🏼‍🦯‍➡ 👩🏽‍🦯‍➡️ 👩🏽‍🦯‍➡ 👩🏾‍🦯‍➡️ 👩🏾‍🦯‍➡ 👩🏿‍🦯‍➡️ 👩🏿‍🦯‍➡ 🧑‍🦼 🧑🏻‍🦼 🧑🏼‍🦼 🧑🏽‍🦼 🧑🏾‍🦼 🧑🏿‍🦼 🧑‍🦼‍➡️ 🧑‍🦼‍➡ 🧑🏻‍🦼‍➡️ 🧑🏻‍🦼‍➡ 🧑🏼‍🦼‍➡️ 🧑🏼‍🦼‍➡".split(' '))
        addAll("🧑🏽‍🦼‍➡️ 🧑🏽‍🦼‍➡ 🧑🏾‍🦼‍➡️ 🧑🏾‍🦼‍➡ 🧑🏿‍🦼‍➡️ 🧑🏿‍🦼‍➡ 👨‍🦼 👨🏻‍🦼 👨🏼‍🦼 👨🏽‍🦼 👨🏾‍🦼 👨🏿‍🦼 👨‍🦼‍➡️ 👨‍🦼‍➡ 👨🏻‍🦼‍➡️ 👨🏻‍🦼‍➡ 👨🏼‍🦼‍➡️ 👨🏼‍🦼‍➡ 👨🏽‍🦼‍➡️ 👨🏽‍🦼‍➡ 👨🏾‍🦼‍➡️ 👨🏾‍🦼‍➡ 👨🏿‍🦼‍➡️ 👨🏿‍🦼‍➡ 👩‍🦼 👩🏻‍🦼 👩🏼‍🦼 👩🏽‍🦼 👩🏾‍🦼 👩🏿‍🦼 👩‍🦼‍➡️ 👩‍🦼‍➡ 👩🏻‍🦼‍➡️ 👩🏻‍🦼‍➡ 👩🏼‍🦼‍➡️".split(' '))
        addAll("👩🏼‍🦼‍➡ 👩🏽‍🦼‍➡️ 👩🏽‍🦼‍➡ 👩🏾‍🦼‍➡️ 👩🏾‍🦼‍➡ 👩🏿‍🦼‍➡️ 👩🏿‍🦼‍➡ 🧑‍🦽 🧑🏻‍🦽 🧑🏼‍🦽 🧑🏽‍🦽 🧑🏾‍🦽 🧑🏿‍🦽 🧑‍🦽‍➡️ 🧑‍🦽‍➡ 🧑🏻‍🦽‍➡️ 🧑🏻‍🦽‍➡ 🧑🏼‍🦽‍➡️ 🧑🏼‍🦽‍➡ 🧑🏽‍🦽‍➡️ 🧑🏽‍🦽‍➡ 🧑🏾‍🦽‍➡️ 🧑🏾‍🦽‍➡ 🧑🏿‍🦽‍➡️ 🧑🏿‍🦽‍➡ 👨‍🦽 👨🏻‍🦽 👨🏼‍🦽 👨🏽‍🦽 👨🏾‍🦽 👨🏿‍🦽 👨‍🦽‍➡️ 👨‍🦽‍➡ 👨🏻‍🦽‍➡️ 👨🏻‍🦽‍➡".split(' '))
        addAll("👨🏼‍🦽‍➡️ 👨🏼‍🦽‍➡ 👨🏽‍🦽‍➡️ 👨🏽‍🦽‍➡ 👨🏾‍🦽‍➡️ 👨🏾‍🦽‍➡ 👨🏿‍🦽‍➡️ 👨🏿‍🦽‍➡ 👩‍🦽 👩🏻‍🦽 👩🏼‍🦽 👩🏽‍🦽 👩🏾‍🦽 👩🏿‍🦽 👩‍🦽‍➡️ 👩‍🦽‍➡ 👩🏻‍🦽‍➡️ 👩🏻‍🦽‍➡ 👩🏼‍🦽‍➡️ 👩🏼‍🦽‍➡ 👩🏽‍🦽‍➡️ 👩🏽‍🦽‍➡ 👩🏾‍🦽‍➡️ 👩🏾‍🦽‍➡ 👩🏿‍🦽‍➡️ 👩🏿‍🦽‍➡ 🏃 🏃🏻 🏃🏼 🏃🏽 🏃🏾 🏃🏿 🏃‍♂️ 🏃‍♂ 🏃🏻‍♂️".split(' '))
        addAll("🏃🏻‍♂ 🏃🏼‍♂️ 🏃🏼‍♂ 🏃🏽‍♂️ 🏃🏽‍♂ 🏃🏾‍♂️ 🏃🏾‍♂ 🏃🏿‍♂️ 🏃🏿‍♂ 🏃‍♀️ 🏃‍♀ 🏃🏻‍♀️ 🏃🏻‍♀ 🏃🏼‍♀️ 🏃🏼‍♀ 🏃🏽‍♀️ 🏃🏽‍♀ 🏃🏾‍♀️ 🏃🏾‍♀ 🏃🏿‍♀️ 🏃🏿‍♀ 🏃‍➡️ 🏃‍➡ 🏃🏻‍➡️ 🏃🏻‍➡ 🏃🏼‍➡️ 🏃🏼‍➡ 🏃🏽‍➡️ 🏃🏽‍➡ 🏃🏾‍➡️ 🏃🏾‍➡ 🏃🏿‍➡️ 🏃🏿‍➡ 🏃‍♀️‍➡️ 🏃‍♀‍➡️".split(' '))
        addAll("🏃‍♀️‍➡ 🏃‍♀‍➡ 🏃🏻‍♀️‍➡️ 🏃🏻‍♀‍➡️ 🏃🏻‍♀️‍➡ 🏃🏻‍♀‍➡ 🏃🏼‍♀️‍➡️ 🏃🏼‍♀‍➡️ 🏃🏼‍♀️‍➡ 🏃🏼‍♀‍➡ 🏃🏽‍♀️‍➡️ 🏃🏽‍♀‍➡️ 🏃🏽‍♀️‍➡ 🏃🏽‍♀‍➡ 🏃🏾‍♀️‍➡️ 🏃🏾‍♀‍➡️ 🏃🏾‍♀️‍➡ 🏃🏾‍♀‍➡ 🏃🏿‍♀️‍➡️ 🏃🏿‍♀‍➡️ 🏃🏿‍♀️‍➡ 🏃🏿‍♀‍➡ 🏃‍♂️‍➡️ 🏃‍♂‍➡️ 🏃‍♂️‍➡ 🏃‍♂‍➡ 🏃🏻‍♂️‍➡️ 🏃🏻‍♂‍➡️ 🏃🏻‍♂️‍➡ 🏃🏻‍♂‍➡ 🏃🏼‍♂️‍➡️ 🏃🏼‍♂‍➡️ 🏃🏼‍♂️‍➡ 🏃🏼‍♂‍➡ 🏃🏽‍♂️‍➡️".split(' '))
        addAll("🏃🏽‍♂‍➡️ 🏃🏽‍♂️‍➡ 🏃🏽‍♂‍➡ 🏃🏾‍♂️‍➡️ 🏃🏾‍♂‍➡️ 🏃🏾‍♂️‍➡ 🏃🏾‍♂‍➡ 🏃🏿‍♂️‍➡️ 🏃🏿‍♂‍➡️ 🏃🏿‍♂️‍➡ 🏃🏿‍♂‍➡ 🧑‍🩰 🧑🏻‍🩰 🧑🏼‍🩰 🧑🏽‍🩰 🧑🏾‍🩰 🧑🏿‍🩰 💃 💃🏻 💃🏼 💃🏽 💃🏾 💃🏿 🕺 🕺🏻 🕺🏼 🕺🏽 🕺🏾 🕺🏿 🕴️ 🕴 🕴🏻 🕴🏼 🕴🏽 🕴🏾".split(' '))
        addAll("🕴🏿 👯 👯🏻 👯🏼 👯🏽 👯🏾 👯🏿 👯‍♂️ 👯‍♂ 👯🏻‍♂️ 👯🏻‍♂ 👯🏼‍♂️ 👯🏼‍♂ 👯🏽‍♂️ 👯🏽‍♂ 👯🏾‍♂️ 👯🏾‍♂ 👯🏿‍♂️ 👯🏿‍♂ 👯‍♀️ 👯‍♀ 👯🏻‍♀️ 👯🏻‍♀ 👯🏼‍♀️ 👯🏼‍♀ 👯🏽‍♀️ 👯🏽‍♀ 👯🏾‍♀️ 👯🏾‍♀ 👯🏿‍♀️ 👯🏿‍♀ 🧑🏻‍🐰‍🧑🏼 🧑🏻‍🐰‍🧑🏽 🧑🏻‍🐰‍🧑🏾 🧑🏻‍🐰‍🧑🏿".split(' '))
        addAll("🧑🏼‍🐰‍🧑🏻 🧑🏼‍🐰‍🧑🏽 🧑🏼‍🐰‍🧑🏾 🧑🏼‍🐰‍🧑🏿 🧑🏽‍🐰‍🧑🏻 🧑🏽‍🐰‍🧑🏼 🧑🏽‍🐰‍🧑🏾 🧑🏽‍🐰‍🧑🏿 🧑🏾‍🐰‍🧑🏻 🧑🏾‍🐰‍🧑🏼 🧑🏾‍🐰‍🧑🏽 🧑🏾‍🐰‍🧑🏿 🧑🏿‍🐰‍🧑🏻 🧑🏿‍🐰‍🧑🏼 🧑🏿‍🐰‍🧑🏽 🧑🏿‍🐰‍🧑🏾 👨🏻‍🐰‍👨🏼 👨🏻‍🐰‍👨🏽 👨🏻‍🐰‍👨🏾 👨🏻‍🐰‍👨🏿 👨🏼‍🐰‍👨🏻 👨🏼‍🐰‍👨🏽 👨🏼‍🐰‍👨🏾 👨🏼‍🐰‍👨🏿 👨🏽‍🐰‍👨🏻 👨🏽‍🐰‍👨🏼 👨🏽‍🐰‍👨🏾 👨🏽‍🐰‍👨🏿 👨🏾‍🐰‍👨🏻 👨🏾‍🐰‍👨🏼 👨🏾‍🐰‍👨🏽 👨🏾‍🐰‍👨🏿 👨🏿‍🐰‍👨🏻 👨🏿‍🐰‍👨🏼 👨🏿‍🐰‍👨🏽".split(' '))
        addAll("👨🏿‍🐰‍👨🏾 👩🏻‍🐰‍👩🏼 👩🏻‍🐰‍👩🏽 👩🏻‍🐰‍👩🏾 👩🏻‍🐰‍👩🏿 👩🏼‍🐰‍👩🏻 👩🏼‍🐰‍👩🏽 👩🏼‍🐰‍👩🏾 👩🏼‍🐰‍👩🏿 👩🏽‍🐰‍👩🏻 👩🏽‍🐰‍👩🏼 👩🏽‍🐰‍👩🏾 👩🏽‍🐰‍👩🏿 👩🏾‍🐰‍👩🏻 👩🏾‍🐰‍👩🏼 👩🏾‍🐰‍👩🏽 👩🏾‍🐰‍👩🏿 👩🏿‍🐰‍👩🏻 👩🏿‍🐰‍👩🏼 👩🏿‍🐰‍👩🏽 👩🏿‍🐰‍👩🏾 🧖 🧖🏻 🧖🏼 🧖🏽 🧖🏾 🧖🏿 🧖‍♂️ 🧖‍♂ 🧖🏻‍♂️ 🧖🏻‍♂ 🧖🏼‍♂️ 🧖🏼‍♂ 🧖🏽‍♂️ 🧖🏽‍♂".split(' '))
        addAll("🧖🏾‍♂️ 🧖🏾‍♂ 🧖🏿‍♂️ 🧖🏿‍♂ 🧖‍♀️ 🧖‍♀ 🧖🏻‍♀️ 🧖🏻‍♀ 🧖🏼‍♀️ 🧖🏼‍♀ 🧖🏽‍♀️ 🧖🏽‍♀ 🧖🏾‍♀️ 🧖🏾‍♀ 🧖🏿‍♀️ 🧖🏿‍♀ 🧗 🧗🏻 🧗🏼 🧗🏽 🧗🏾 🧗🏿 🧗‍♂️ 🧗‍♂ 🧗🏻‍♂️ 🧗🏻‍♂ 🧗🏼‍♂️ 🧗🏼‍♂ 🧗🏽‍♂️ 🧗🏽‍♂ 🧗🏾‍♂️ 🧗🏾‍♂ 🧗🏿‍♂️ 🧗🏿‍♂ 🧗‍♀️".split(' '))
        addAll("🧗‍♀ 🧗🏻‍♀️ 🧗🏻‍♀ 🧗🏼‍♀️ 🧗🏼‍♀ 🧗🏽‍♀️ 🧗🏽‍♀ 🧗🏾‍♀️ 🧗🏾‍♀ 🧗🏿‍♀️ 🧗🏿‍♀ 🤺 🏇 🏇🏻 🏇🏼 🏇🏽 🏇🏾 🏇🏿 ⛷️ ⛷ 🏂 🏂🏻 🏂🏼 🏂🏽 🏂🏾 🏂🏿 🏌️ 🏌 🏌🏻 🏌🏼 🏌🏽 🏌🏾 🏌🏿 🏌️‍♂️ 🏌‍♂️".split(' '))
        addAll("🏌️‍♂ 🏌‍♂ 🏌🏻‍♂️ 🏌🏻‍♂ 🏌🏼‍♂️ 🏌🏼‍♂ 🏌🏽‍♂️ 🏌🏽‍♂ 🏌🏾‍♂️ 🏌🏾‍♂ 🏌🏿‍♂️ 🏌🏿‍♂ 🏌️‍♀️ 🏌‍♀️ 🏌️‍♀ 🏌‍♀ 🏌🏻‍♀️ 🏌🏻‍♀ 🏌🏼‍♀️ 🏌🏼‍♀ 🏌🏽‍♀️ 🏌🏽‍♀ 🏌🏾‍♀️ 🏌🏾‍♀ 🏌🏿‍♀️ 🏌🏿‍♀ 🏄 🏄🏻 🏄🏼 🏄🏽 🏄🏾 🏄🏿 🏄‍♂️ 🏄‍♂ 🏄🏻‍♂️".split(' '))
        addAll("🏄🏻‍♂ 🏄🏼‍♂️ 🏄🏼‍♂ 🏄🏽‍♂️ 🏄🏽‍♂ 🏄🏾‍♂️ 🏄🏾‍♂ 🏄🏿‍♂️ 🏄🏿‍♂ 🏄‍♀️ 🏄‍♀ 🏄🏻‍♀️ 🏄🏻‍♀ 🏄🏼‍♀️ 🏄🏼‍♀ 🏄🏽‍♀️ 🏄🏽‍♀ 🏄🏾‍♀️ 🏄🏾‍♀ 🏄🏿‍♀️ 🏄🏿‍♀ 🚣 🚣🏻 🚣🏼 🚣🏽 🚣🏾 🚣🏿 🚣‍♂️ 🚣‍♂ 🚣🏻‍♂️ 🚣🏻‍♂ 🚣🏼‍♂️ 🚣🏼‍♂ 🚣🏽‍♂️ 🚣🏽‍♂".split(' '))
        addAll("🚣🏾‍♂️ 🚣🏾‍♂ 🚣🏿‍♂️ 🚣🏿‍♂ 🚣‍♀️ 🚣‍♀ 🚣🏻‍♀️ 🚣🏻‍♀ 🚣🏼‍♀️ 🚣🏼‍♀ 🚣🏽‍♀️ 🚣🏽‍♀ 🚣🏾‍♀️ 🚣🏾‍♀ 🚣🏿‍♀️ 🚣🏿‍♀ 🏊 🏊🏻 🏊🏼 🏊🏽 🏊🏾 🏊🏿 🏊‍♂️ 🏊‍♂ 🏊🏻‍♂️ 🏊🏻‍♂ 🏊🏼‍♂️ 🏊🏼‍♂ 🏊🏽‍♂️ 🏊🏽‍♂ 🏊🏾‍♂️ 🏊🏾‍♂ 🏊🏿‍♂️ 🏊🏿‍♂ 🏊‍♀️".split(' '))
        addAll("🏊‍♀ 🏊🏻‍♀️ 🏊🏻‍♀ 🏊🏼‍♀️ 🏊🏼‍♀ 🏊🏽‍♀️ 🏊🏽‍♀ 🏊🏾‍♀️ 🏊🏾‍♀ 🏊🏿‍♀️ 🏊🏿‍♀ ⛹️ ⛹ ⛹🏻 ⛹🏼 ⛹🏽 ⛹🏾 ⛹🏿 ⛹️‍♂️ ⛹‍♂️ ⛹️‍♂ ⛹‍♂ ⛹🏻‍♂️ ⛹🏻‍♂ ⛹🏼‍♂️ ⛹🏼‍♂ ⛹🏽‍♂️ ⛹🏽‍♂ ⛹🏾‍♂️ ⛹🏾‍♂ ⛹🏿‍♂️ ⛹🏿‍♂ ⛹️‍♀️ ⛹‍♀️ ⛹️‍♀".split(' '))
        addAll("⛹‍♀ ⛹🏻‍♀️ ⛹🏻‍♀ ⛹🏼‍♀️ ⛹🏼‍♀ ⛹🏽‍♀️ ⛹🏽‍♀ ⛹🏾‍♀️ ⛹🏾‍♀ ⛹🏿‍♀️ ⛹🏿‍♀ 🏋️ 🏋 🏋🏻 🏋🏼 🏋🏽 🏋🏾 🏋🏿 🏋️‍♂️ 🏋‍♂️ 🏋️‍♂ 🏋‍♂ 🏋🏻‍♂️ 🏋🏻‍♂ 🏋🏼‍♂️ 🏋🏼‍♂ 🏋🏽‍♂️ 🏋🏽‍♂ 🏋🏾‍♂️ 🏋🏾‍♂ 🏋🏿‍♂️ 🏋🏿‍♂ 🏋️‍♀️ 🏋‍♀️ 🏋️‍♀".split(' '))
        addAll("🏋‍♀ 🏋🏻‍♀️ 🏋🏻‍♀ 🏋🏼‍♀️ 🏋🏼‍♀ 🏋🏽‍♀️ 🏋🏽‍♀ 🏋🏾‍♀️ 🏋🏾‍♀ 🏋🏿‍♀️ 🏋🏿‍♀ 🚴 🚴🏻 🚴🏼 🚴🏽 🚴🏾 🚴🏿 🚴‍♂️ 🚴‍♂ 🚴🏻‍♂️ 🚴🏻‍♂ 🚴🏼‍♂️ 🚴🏼‍♂ 🚴🏽‍♂️ 🚴🏽‍♂ 🚴🏾‍♂️ 🚴🏾‍♂ 🚴🏿‍♂️ 🚴🏿‍♂ 🚴‍♀️ 🚴‍♀ 🚴🏻‍♀️ 🚴🏻‍♀ 🚴🏼‍♀️ 🚴🏼‍♀".split(' '))
        addAll("🚴🏽‍♀️ 🚴🏽‍♀ 🚴🏾‍♀️ 🚴🏾‍♀ 🚴🏿‍♀️ 🚴🏿‍♀ 🚵 🚵🏻 🚵🏼 🚵🏽 🚵🏾 🚵🏿 🚵‍♂️ 🚵‍♂ 🚵🏻‍♂️ 🚵🏻‍♂ 🚵🏼‍♂️ 🚵🏼‍♂ 🚵🏽‍♂️ 🚵🏽‍♂ 🚵🏾‍♂️ 🚵🏾‍♂ 🚵🏿‍♂️ 🚵🏿‍♂ 🚵‍♀️ 🚵‍♀ 🚵🏻‍♀️ 🚵🏻‍♀ 🚵🏼‍♀️ 🚵🏼‍♀ 🚵🏽‍♀️ 🚵🏽‍♀ 🚵🏾‍♀️ 🚵🏾‍♀ 🚵🏿‍♀️".split(' '))
        addAll("🚵🏿‍♀ 🤸 🤸🏻 🤸🏼 🤸🏽 🤸🏾 🤸🏿 🤸‍♂️ 🤸‍♂ 🤸🏻‍♂️ 🤸🏻‍♂ 🤸🏼‍♂️ 🤸🏼‍♂ 🤸🏽‍♂️ 🤸🏽‍♂ 🤸🏾‍♂️ 🤸🏾‍♂ 🤸🏿‍♂️ 🤸🏿‍♂ 🤸‍♀️ 🤸‍♀ 🤸🏻‍♀️ 🤸🏻‍♀ 🤸🏼‍♀️ 🤸🏼‍♀ 🤸🏽‍♀️ 🤸🏽‍♀ 🤸🏾‍♀️ 🤸🏾‍♀ 🤸🏿‍♀️ 🤸🏿‍♀ 🤼 🤼🏻 🤼🏼 🤼🏽".split(' '))
        addAll("🤼🏾 🤼🏿 🤼‍♂️ 🤼‍♂ 🤼🏻‍♂️ 🤼🏻‍♂ 🤼🏼‍♂️ 🤼🏼‍♂ 🤼🏽‍♂️ 🤼🏽‍♂ 🤼🏾‍♂️ 🤼🏾‍♂ 🤼🏿‍♂️ 🤼🏿‍♂ 🤼‍♀️ 🤼‍♀ 🤼🏻‍♀️ 🤼🏻‍♀ 🤼🏼‍♀️ 🤼🏼‍♀ 🤼🏽‍♀️ 🤼🏽‍♀ 🤼🏾‍♀️ 🤼🏾‍♀ 🤼🏿‍♀️ 🤼🏿‍♀ 🧑🏻‍🫯‍🧑🏼 🧑🏻‍🫯‍🧑🏽 🧑🏻‍🫯‍🧑🏾 🧑🏻‍🫯‍🧑🏿 🧑🏼‍🫯‍🧑🏻 🧑🏼‍🫯‍🧑🏽 🧑🏼‍🫯‍🧑🏾 🧑🏼‍🫯‍🧑🏿 🧑🏽‍🫯‍🧑🏻".split(' '))
        addAll("🧑🏽‍🫯‍🧑🏼 🧑🏽‍🫯‍🧑🏾 🧑🏽‍🫯‍🧑🏿 🧑🏾‍🫯‍🧑🏻 🧑🏾‍🫯‍🧑🏼 🧑🏾‍🫯‍🧑🏽 🧑🏾‍🫯‍🧑🏿 🧑🏿‍🫯‍🧑🏻 🧑🏿‍🫯‍🧑🏼 🧑🏿‍🫯‍🧑🏽 🧑🏿‍🫯‍🧑🏾 👨🏻‍🫯‍👨🏼 👨🏻‍🫯‍👨🏽 👨🏻‍🫯‍👨🏾 👨🏻‍🫯‍👨🏿 👨🏼‍🫯‍👨🏻 👨🏼‍🫯‍👨🏽 👨🏼‍🫯‍👨🏾 👨🏼‍🫯‍👨🏿 👨🏽‍🫯‍👨🏻 👨🏽‍🫯‍👨🏼 👨🏽‍🫯‍👨🏾 👨🏽‍🫯‍👨🏿 👨🏾‍🫯‍👨🏻 👨🏾‍🫯‍👨🏼 👨🏾‍🫯‍👨🏽 👨🏾‍🫯‍👨🏿 👨🏿‍🫯‍👨🏻 👨🏿‍🫯‍👨🏼 👨🏿‍🫯‍👨🏽 👨🏿‍🫯‍👨🏾 👩🏻‍🫯‍👩🏼 👩🏻‍🫯‍👩🏽 👩🏻‍🫯‍👩🏾 👩🏻‍🫯‍👩🏿".split(' '))
        addAll("👩🏼‍🫯‍👩🏻 👩🏼‍🫯‍👩🏽 👩🏼‍🫯‍👩🏾 👩🏼‍🫯‍👩🏿 👩🏽‍🫯‍👩🏻 👩🏽‍🫯‍👩🏼 👩🏽‍🫯‍👩🏾 👩🏽‍🫯‍👩🏿 👩🏾‍🫯‍👩🏻 👩🏾‍🫯‍👩🏼 👩🏾‍🫯‍👩🏽 👩🏾‍🫯‍👩🏿 👩🏿‍🫯‍👩🏻 👩🏿‍🫯‍👩🏼 👩🏿‍🫯‍👩🏽 👩🏿‍🫯‍👩🏾 🤽 🤽🏻 🤽🏼 🤽🏽 🤽🏾 🤽🏿 🤽‍♂️ 🤽‍♂ 🤽🏻‍♂️ 🤽🏻‍♂ 🤽🏼‍♂️ 🤽🏼‍♂ 🤽🏽‍♂️ 🤽🏽‍♂ 🤽🏾‍♂️ 🤽🏾‍♂ 🤽🏿‍♂️ 🤽🏿‍♂ 🤽‍♀️".split(' '))
        addAll("🤽‍♀ 🤽🏻‍♀️ 🤽🏻‍♀ 🤽🏼‍♀️ 🤽🏼‍♀ 🤽🏽‍♀️ 🤽🏽‍♀ 🤽🏾‍♀️ 🤽🏾‍♀ 🤽🏿‍♀️ 🤽🏿‍♀ 🤾 🤾🏻 🤾🏼 🤾🏽 🤾🏾 🤾🏿 🤾‍♂️ 🤾‍♂ 🤾🏻‍♂️ 🤾🏻‍♂ 🤾🏼‍♂️ 🤾🏼‍♂ 🤾🏽‍♂️ 🤾🏽‍♂ 🤾🏾‍♂️ 🤾🏾‍♂ 🤾🏿‍♂️ 🤾🏿‍♂ 🤾‍♀️ 🤾‍♀ 🤾🏻‍♀️ 🤾🏻‍♀ 🤾🏼‍♀️ 🤾🏼‍♀".split(' '))
        addAll("🤾🏽‍♀️ 🤾🏽‍♀ 🤾🏾‍♀️ 🤾🏾‍♀ 🤾🏿‍♀️ 🤾🏿‍♀ 🤹 🤹🏻 🤹🏼 🤹🏽 🤹🏾 🤹🏿 🤹‍♂️ 🤹‍♂ 🤹🏻‍♂️ 🤹🏻‍♂ 🤹🏼‍♂️ 🤹🏼‍♂ 🤹🏽‍♂️ 🤹🏽‍♂ 🤹🏾‍♂️ 🤹🏾‍♂ 🤹🏿‍♂️ 🤹🏿‍♂ 🤹‍♀️ 🤹‍♀ 🤹🏻‍♀️ 🤹🏻‍♀ 🤹🏼‍♀️ 🤹🏼‍♀ 🤹🏽‍♀️ 🤹🏽‍♀ 🤹🏾‍♀️ 🤹🏾‍♀ 🤹🏿‍♀️".split(' '))
        addAll("🤹🏿‍♀ 🧘 🧘🏻 🧘🏼 🧘🏽 🧘🏾 🧘🏿 🧘‍♂️ 🧘‍♂ 🧘🏻‍♂️ 🧘🏻‍♂ 🧘🏼‍♂️ 🧘🏼‍♂ 🧘🏽‍♂️ 🧘🏽‍♂ 🧘🏾‍♂️ 🧘🏾‍♂ 🧘🏿‍♂️ 🧘🏿‍♂ 🧘‍♀️ 🧘‍♀ 🧘🏻‍♀️ 🧘🏻‍♀ 🧘🏼‍♀️ 🧘🏼‍♀ 🧘🏽‍♀️ 🧘🏽‍♀ 🧘🏾‍♀️ 🧘🏾‍♀ 🧘🏿‍♀️ 🧘🏿‍♀ 🛀 🛀🏻 🛀🏼 🛀🏽".split(' '))
        addAll("🛀🏾 🛀🏿 🛌 🛌🏻 🛌🏼 🛌🏽 🛌🏾 🛌🏿 🧑‍🤝‍🧑 🧑🏻‍🤝‍🧑🏻 🧑🏻‍🤝‍🧑🏼 🧑🏻‍🤝‍🧑🏽 🧑🏻‍🤝‍🧑🏾 🧑🏻‍🤝‍🧑🏿 🧑🏼‍🤝‍🧑🏻 🧑🏼‍🤝‍🧑🏼 🧑🏼‍🤝‍🧑🏽 🧑🏼‍🤝‍🧑🏾 🧑🏼‍🤝‍🧑🏿 🧑🏽‍🤝‍🧑🏻 🧑🏽‍🤝‍🧑🏼 🧑🏽‍🤝‍🧑🏽 🧑🏽‍🤝‍🧑🏾 🧑🏽‍🤝‍🧑🏿 🧑🏾‍🤝‍🧑🏻 🧑🏾‍🤝‍🧑🏼 🧑🏾‍🤝‍🧑🏽 🧑🏾‍🤝‍🧑🏾 🧑🏾‍🤝‍🧑🏿 🧑🏿‍🤝‍🧑🏻 🧑🏿‍🤝‍🧑🏼 🧑🏿‍🤝‍🧑🏽 🧑🏿‍🤝‍🧑🏾 🧑🏿‍🤝‍🧑🏿 👭".split(' '))
        addAll("👭🏻 👩🏻‍🤝‍👩🏼 👩🏻‍🤝‍👩🏽 👩🏻‍🤝‍👩🏾 👩🏻‍🤝‍👩🏿 👩🏼‍🤝‍👩🏻 👭🏼 👩🏼‍🤝‍👩🏽 👩🏼‍🤝‍👩🏾 👩🏼‍🤝‍👩🏿 👩🏽‍🤝‍👩🏻 👩🏽‍🤝‍👩🏼 👭🏽 👩🏽‍🤝‍👩🏾 👩🏽‍🤝‍👩🏿 👩🏾‍🤝‍👩🏻 👩🏾‍🤝‍👩🏼 👩🏾‍🤝‍👩🏽 👭🏾 👩🏾‍🤝‍👩🏿 👩🏿‍🤝‍👩🏻 👩🏿‍🤝‍👩🏼 👩🏿‍🤝‍👩🏽 👩🏿‍🤝‍👩🏾 👭🏿 👫 👫🏻 👩🏻‍🤝‍👨🏼 👩🏻‍🤝‍👨🏽 👩🏻‍🤝‍👨🏾 👩🏻‍🤝‍👨🏿 👩🏼‍🤝‍👨🏻 👫🏼 👩🏼‍🤝‍👨🏽 👩🏼‍🤝‍👨🏾".split(' '))
        addAll("👩🏼‍🤝‍👨🏿 👩🏽‍🤝‍👨🏻 👩🏽‍🤝‍👨🏼 👫🏽 👩🏽‍🤝‍👨🏾 👩🏽‍🤝‍👨🏿 👩🏾‍🤝‍👨🏻 👩🏾‍🤝‍👨🏼 👩🏾‍🤝‍👨🏽 👫🏾 👩🏾‍🤝‍👨🏿 👩🏿‍🤝‍👨🏻 👩🏿‍🤝‍👨🏼 👩🏿‍🤝‍👨🏽 👩🏿‍🤝‍👨🏾 👫🏿 👬 👬🏻 👨🏻‍🤝‍👨🏼 👨🏻‍🤝‍👨🏽 👨🏻‍🤝‍👨🏾 👨🏻‍🤝‍👨🏿 👨🏼‍🤝‍👨🏻 👬🏼 👨🏼‍🤝‍👨🏽 👨🏼‍🤝‍👨🏾 👨🏼‍🤝‍👨🏿 👨🏽‍🤝‍👨🏻 👨🏽‍🤝‍👨🏼 👬🏽 👨🏽‍🤝‍👨🏾 👨🏽‍🤝‍👨🏿 👨🏾‍🤝‍👨🏻 👨🏾‍🤝‍👨🏼 👨🏾‍🤝‍👨🏽".split(' '))
        addAll("👬🏾 👨🏾‍🤝‍👨🏿 👨🏿‍🤝‍👨🏻 👨🏿‍🤝‍👨🏼 👨🏿‍🤝‍👨🏽 👨🏿‍🤝‍👨🏾 👬🏿 💏 💏🏻 💏🏼 💏🏽 💏🏾 💏🏿 🧑🏻‍❤️‍💋‍🧑🏼 🧑🏻‍❤‍💋‍🧑🏼 🧑🏻‍❤️‍💋‍🧑🏽 🧑🏻‍❤‍💋‍🧑🏽 🧑🏻‍❤️‍💋‍🧑🏾 🧑🏻‍❤‍💋‍🧑🏾 🧑🏻‍❤️‍💋‍🧑🏿 🧑🏻‍❤‍💋‍🧑🏿 🧑🏼‍❤️‍💋‍🧑🏻 🧑🏼‍❤‍💋‍🧑🏻 🧑🏼‍❤️‍💋‍🧑🏽 🧑🏼‍❤‍💋‍🧑🏽 🧑🏼‍❤️‍💋‍🧑🏾 🧑🏼‍❤‍💋‍🧑🏾 🧑🏼‍❤️‍💋‍🧑🏿 🧑🏼‍❤‍💋‍🧑🏿 🧑🏽‍❤️‍💋‍🧑🏻 🧑🏽‍❤‍💋‍🧑🏻 🧑🏽‍❤️‍💋‍🧑🏼 🧑🏽‍❤‍💋‍🧑🏼 🧑🏽‍❤️‍💋‍🧑🏾 🧑🏽‍❤‍💋‍🧑🏾".split(' '))
        addAll("🧑🏽‍❤️‍💋‍🧑🏿 🧑🏽‍❤‍💋‍🧑🏿 🧑🏾‍❤️‍💋‍🧑🏻 🧑🏾‍❤‍💋‍🧑🏻 🧑🏾‍❤️‍💋‍🧑🏼 🧑🏾‍❤‍💋‍🧑🏼 🧑🏾‍❤️‍💋‍🧑🏽 🧑🏾‍❤‍💋‍🧑🏽 🧑🏾‍❤️‍💋‍🧑🏿 🧑🏾‍❤‍💋‍🧑🏿 🧑🏿‍❤️‍💋‍🧑🏻 🧑🏿‍❤‍💋‍🧑🏻 🧑🏿‍❤️‍💋‍🧑🏼 🧑🏿‍❤‍💋‍🧑🏼 🧑🏿‍❤️‍💋‍🧑🏽 🧑🏿‍❤‍💋‍🧑🏽 🧑🏿‍❤️‍💋‍🧑🏾 🧑🏿‍❤‍💋‍🧑🏾 👩‍❤️‍💋‍👨 👩‍❤‍💋‍👨 👩🏻‍❤️‍💋‍👨🏻 👩🏻‍❤‍💋‍👨🏻 👩🏻‍❤️‍💋‍👨🏼 👩🏻‍❤‍💋‍👨🏼 👩🏻‍❤️‍💋‍👨🏽 👩🏻‍❤‍💋‍👨🏽 👩🏻‍❤️‍💋‍👨🏾 👩🏻‍❤‍💋‍👨🏾 👩🏻‍❤️‍💋‍👨🏿 👩🏻‍❤‍💋‍👨🏿 👩🏼‍❤️‍💋‍👨🏻 👩🏼‍❤‍💋‍👨🏻 👩🏼‍❤️‍💋‍👨🏼 👩🏼‍❤‍💋‍👨🏼 👩🏼‍❤️‍💋‍👨🏽".split(' '))
        addAll("👩🏼‍❤‍💋‍👨🏽 👩🏼‍❤️‍💋‍👨🏾 👩🏼‍❤‍💋‍👨🏾 👩🏼‍❤️‍💋‍👨🏿 👩🏼‍❤‍💋‍👨🏿 👩🏽‍❤️‍💋‍👨🏻 👩🏽‍❤‍💋‍👨🏻 👩🏽‍❤️‍💋‍👨🏼 👩🏽‍❤‍💋‍👨🏼 👩🏽‍❤️‍💋‍👨🏽 👩🏽‍❤‍💋‍👨🏽 👩🏽‍❤️‍💋‍👨🏾 👩🏽‍❤‍💋‍👨🏾 👩🏽‍❤️‍💋‍👨🏿 👩🏽‍❤‍💋‍👨🏿 👩🏾‍❤️‍💋‍👨🏻 👩🏾‍❤‍💋‍👨🏻 👩🏾‍❤️‍💋‍👨🏼 👩🏾‍❤‍💋‍👨🏼 👩🏾‍❤️‍💋‍👨🏽 👩🏾‍❤‍💋‍👨🏽 👩🏾‍❤️‍💋‍👨🏾 👩🏾‍❤‍💋‍👨🏾 👩🏾‍❤️‍💋‍👨🏿 👩🏾‍❤‍💋‍👨🏿 👩🏿‍❤️‍💋‍👨🏻 👩🏿‍❤‍💋‍👨🏻 👩🏿‍❤️‍💋‍👨🏼 👩🏿‍❤‍💋‍👨🏼 👩🏿‍❤️‍💋‍👨🏽 👩🏿‍❤‍💋‍👨🏽 👩🏿‍❤️‍💋‍👨🏾 👩🏿‍❤‍💋‍👨🏾 👩🏿‍❤️‍💋‍👨🏿 👩🏿‍❤‍💋‍👨🏿".split(' '))
        addAll("👨‍❤️‍💋‍👨 👨‍❤‍💋‍👨 👨🏻‍❤️‍💋‍👨🏻 👨🏻‍❤‍💋‍👨🏻 👨🏻‍❤️‍💋‍👨🏼 👨🏻‍❤‍💋‍👨🏼 👨🏻‍❤️‍💋‍👨🏽 👨🏻‍❤‍💋‍👨🏽 👨🏻‍❤️‍💋‍👨🏾 👨🏻‍❤‍💋‍👨🏾 👨🏻‍❤️‍💋‍👨🏿 👨🏻‍❤‍💋‍👨🏿 👨🏼‍❤️‍💋‍👨🏻 👨🏼‍❤‍💋‍👨🏻 👨🏼‍❤️‍💋‍👨🏼 👨🏼‍❤‍💋‍👨🏼 👨🏼‍❤️‍💋‍👨🏽 👨🏼‍❤‍💋‍👨🏽 👨🏼‍❤️‍💋‍👨🏾 👨🏼‍❤‍💋‍👨🏾 👨🏼‍❤️‍💋‍👨🏿 👨🏼‍❤‍💋‍👨🏿 👨🏽‍❤️‍💋‍👨🏻 👨🏽‍❤‍💋‍👨🏻 👨🏽‍❤️‍💋‍👨🏼 👨🏽‍❤‍💋‍👨🏼 👨🏽‍❤️‍💋‍👨🏽 👨🏽‍❤‍💋‍👨🏽 👨🏽‍❤️‍💋‍👨🏾 👨🏽‍❤‍💋‍👨🏾 👨🏽‍❤️‍💋‍👨🏿 👨🏽‍❤‍💋‍👨🏿 👨🏾‍❤️‍💋‍👨🏻 👨🏾‍❤‍💋‍👨🏻 👨🏾‍❤️‍💋‍👨🏼".split(' '))
        addAll("👨🏾‍❤‍💋‍👨🏼 👨🏾‍❤️‍💋‍👨🏽 👨🏾‍❤‍💋‍👨🏽 👨🏾‍❤️‍💋‍👨🏾 👨🏾‍❤‍💋‍👨🏾 👨🏾‍❤️‍💋‍👨🏿 👨🏾‍❤‍💋‍👨🏿 👨🏿‍❤️‍💋‍👨🏻 👨🏿‍❤‍💋‍👨🏻 👨🏿‍❤️‍💋‍👨🏼 👨🏿‍❤‍💋‍👨🏼 👨🏿‍❤️‍💋‍👨🏽 👨🏿‍❤‍💋‍👨🏽 👨🏿‍❤️‍💋‍👨🏾 👨🏿‍❤‍💋‍👨🏾 👨🏿‍❤️‍💋‍👨🏿 👨🏿‍❤‍💋‍👨🏿 👩‍❤️‍💋‍👩 👩‍❤‍💋‍👩 👩🏻‍❤️‍💋‍👩🏻 👩🏻‍❤‍💋‍👩🏻 👩🏻‍❤️‍💋‍👩🏼 👩🏻‍❤‍💋‍👩🏼 👩🏻‍❤️‍💋‍👩🏽 👩🏻‍❤‍💋‍👩🏽 👩🏻‍❤️‍💋‍👩🏾 👩🏻‍❤‍💋‍👩🏾 👩🏻‍❤️‍💋‍👩🏿 👩🏻‍❤‍💋‍👩🏿 👩🏼‍❤️‍💋‍👩🏻 👩🏼‍❤‍💋‍👩🏻 👩🏼‍❤️‍💋‍👩🏼 👩🏼‍❤‍💋‍👩🏼 👩🏼‍❤️‍💋‍👩🏽 👩🏼‍❤‍💋‍👩🏽".split(' '))
        addAll("👩🏼‍❤️‍💋‍👩🏾 👩🏼‍❤‍💋‍👩🏾 👩🏼‍❤️‍💋‍👩🏿 👩🏼‍❤‍💋‍👩🏿 👩🏽‍❤️‍💋‍👩🏻 👩🏽‍❤‍💋‍👩🏻 👩🏽‍❤️‍💋‍👩🏼 👩🏽‍❤‍💋‍👩🏼 👩🏽‍❤️‍💋‍👩🏽 👩🏽‍❤‍💋‍👩🏽 👩🏽‍❤️‍💋‍👩🏾 👩🏽‍❤‍💋‍👩🏾 👩🏽‍❤️‍💋‍👩🏿 👩🏽‍❤‍💋‍👩🏿 👩🏾‍❤️‍💋‍👩🏻 👩🏾‍❤‍💋‍👩🏻 👩🏾‍❤️‍💋‍👩🏼 👩🏾‍❤‍💋‍👩🏼 👩🏾‍❤️‍💋‍👩🏽 👩🏾‍❤‍💋‍👩🏽 👩🏾‍❤️‍💋‍👩🏾 👩🏾‍❤‍💋‍👩🏾 👩🏾‍❤️‍💋‍👩🏿 👩🏾‍❤‍💋‍👩🏿 👩🏿‍❤️‍💋‍👩🏻 👩🏿‍❤‍💋‍👩🏻 👩🏿‍❤️‍💋‍👩🏼 👩🏿‍❤‍💋‍👩🏼 👩🏿‍❤️‍💋‍👩🏽 👩🏿‍❤‍💋‍👩🏽 👩🏿‍❤️‍💋‍👩🏾 👩🏿‍❤‍💋‍👩🏾 👩🏿‍❤️‍💋‍👩🏿 👩🏿‍❤‍💋‍👩🏿 💑".split(' '))
        addAll("💑🏻 💑🏼 💑🏽 💑🏾 💑🏿 🧑🏻‍❤️‍🧑🏼 🧑🏻‍❤‍🧑🏼 🧑🏻‍❤️‍🧑🏽 🧑🏻‍❤‍🧑🏽 🧑🏻‍❤️‍🧑🏾 🧑🏻‍❤‍🧑🏾 🧑🏻‍❤️‍🧑🏿 🧑🏻‍❤‍🧑🏿 🧑🏼‍❤️‍🧑🏻 🧑🏼‍❤‍🧑🏻 🧑🏼‍❤️‍🧑🏽 🧑🏼‍❤‍🧑🏽 🧑🏼‍❤️‍🧑🏾 🧑🏼‍❤‍🧑🏾 🧑🏼‍❤️‍🧑🏿 🧑🏼‍❤‍🧑🏿 🧑🏽‍❤️‍🧑🏻 🧑🏽‍❤‍🧑🏻 🧑🏽‍❤️‍🧑🏼 🧑🏽‍❤‍🧑🏼 🧑🏽‍❤️‍🧑🏾 🧑🏽‍❤‍🧑🏾 🧑🏽‍❤️‍🧑🏿 🧑🏽‍❤‍🧑🏿 🧑🏾‍❤️‍🧑🏻 🧑🏾‍❤‍🧑🏻 🧑🏾‍❤️‍🧑🏼 🧑🏾‍❤‍🧑🏼 🧑🏾‍❤️‍🧑🏽 🧑🏾‍❤‍🧑🏽".split(' '))
        addAll("🧑🏾‍❤️‍🧑🏿 🧑🏾‍❤‍🧑🏿 🧑🏿‍❤️‍🧑🏻 🧑🏿‍❤‍🧑🏻 🧑🏿‍❤️‍🧑🏼 🧑🏿‍❤‍🧑🏼 🧑🏿‍❤️‍🧑🏽 🧑🏿‍❤‍🧑🏽 🧑🏿‍❤️‍🧑🏾 🧑🏿‍❤‍🧑🏾 👩‍❤️‍👨 👩‍❤‍👨 👩🏻‍❤️‍👨🏻 👩🏻‍❤‍👨🏻 👩🏻‍❤️‍👨🏼 👩🏻‍❤‍👨🏼 👩🏻‍❤️‍👨🏽 👩🏻‍❤‍👨🏽 👩🏻‍❤️‍👨🏾 👩🏻‍❤‍👨🏾 👩🏻‍❤️‍👨🏿 👩🏻‍❤‍👨🏿 👩🏼‍❤️‍👨🏻 👩🏼‍❤‍👨🏻 👩🏼‍❤️‍👨🏼 👩🏼‍❤‍👨🏼 👩🏼‍❤️‍👨🏽 👩🏼‍❤‍👨🏽 👩🏼‍❤️‍👨🏾 👩🏼‍❤‍👨🏾 👩🏼‍❤️‍👨🏿 👩🏼‍❤‍👨🏿 👩🏽‍❤️‍👨🏻 👩🏽‍❤‍👨🏻 👩🏽‍❤️‍👨🏼".split(' '))
        addAll("👩🏽‍❤‍👨🏼 👩🏽‍❤️‍👨🏽 👩🏽‍❤‍👨🏽 👩🏽‍❤️‍👨🏾 👩🏽‍❤‍👨🏾 👩🏽‍❤️‍👨🏿 👩🏽‍❤‍👨🏿 👩🏾‍❤️‍👨🏻 👩🏾‍❤‍👨🏻 👩🏾‍❤️‍👨🏼 👩🏾‍❤‍👨🏼 👩🏾‍❤️‍👨🏽 👩🏾‍❤‍👨🏽 👩🏾‍❤️‍👨🏾 👩🏾‍❤‍👨🏾 👩🏾‍❤️‍👨🏿 👩🏾‍❤‍👨🏿 👩🏿‍❤️‍👨🏻 👩🏿‍❤‍👨🏻 👩🏿‍❤️‍👨🏼 👩🏿‍❤‍👨🏼 👩🏿‍❤️‍👨🏽 👩🏿‍❤‍👨🏽 👩🏿‍❤️‍👨🏾 👩🏿‍❤‍👨🏾 👩🏿‍❤️‍👨🏿 👩🏿‍❤‍👨🏿 👨‍❤️‍👨 👨‍❤‍👨 👨🏻‍❤️‍👨🏻 👨🏻‍❤‍👨🏻 👨🏻‍❤️‍👨🏼 👨🏻‍❤‍👨🏼 👨🏻‍❤️‍👨🏽 👨🏻‍❤‍👨🏽".split(' '))
        addAll("👨🏻‍❤️‍👨🏾 👨🏻‍❤‍👨🏾 👨🏻‍❤️‍👨🏿 👨🏻‍❤‍👨🏿 👨🏼‍❤️‍👨🏻 👨🏼‍❤‍👨🏻 👨🏼‍❤️‍👨🏼 👨🏼‍❤‍👨🏼 👨🏼‍❤️‍👨🏽 👨🏼‍❤‍👨🏽 👨🏼‍❤️‍👨🏾 👨🏼‍❤‍👨🏾 👨🏼‍❤️‍👨🏿 👨🏼‍❤‍👨🏿 👨🏽‍❤️‍👨🏻 👨🏽‍❤‍👨🏻 👨🏽‍❤️‍👨🏼 👨🏽‍❤‍👨🏼 👨🏽‍❤️‍👨🏽 👨🏽‍❤‍👨🏽 👨🏽‍❤️‍👨🏾 👨🏽‍❤‍👨🏾 👨🏽‍❤️‍👨🏿 👨🏽‍❤‍👨🏿 👨🏾‍❤️‍👨🏻 👨🏾‍❤‍👨🏻 👨🏾‍❤️‍👨🏼 👨🏾‍❤‍👨🏼 👨🏾‍❤️‍👨🏽 👨🏾‍❤‍👨🏽 👨🏾‍❤️‍👨🏾 👨🏾‍❤‍👨🏾 👨🏾‍❤️‍👨🏿 👨🏾‍❤‍👨🏿 👨🏿‍❤️‍👨🏻".split(' '))
        addAll("👨🏿‍❤‍👨🏻 👨🏿‍❤️‍👨🏼 👨🏿‍❤‍👨🏼 👨🏿‍❤️‍👨🏽 👨🏿‍❤‍👨🏽 👨🏿‍❤️‍👨🏾 👨🏿‍❤‍👨🏾 👨🏿‍❤️‍👨🏿 👨🏿‍❤‍👨🏿 👩‍❤️‍👩 👩‍❤‍👩 👩🏻‍❤️‍👩🏻 👩🏻‍❤‍👩🏻 👩🏻‍❤️‍👩🏼 👩🏻‍❤‍👩🏼 👩🏻‍❤️‍👩🏽 👩🏻‍❤‍👩🏽 👩🏻‍❤️‍👩🏾 👩🏻‍❤‍👩🏾 👩🏻‍❤️‍👩🏿 👩🏻‍❤‍👩🏿 👩🏼‍❤️‍👩🏻 👩🏼‍❤‍👩🏻 👩🏼‍❤️‍👩🏼 👩🏼‍❤‍👩🏼 👩🏼‍❤️‍👩🏽 👩🏼‍❤‍👩🏽 👩🏼‍❤️‍👩🏾 👩🏼‍❤‍👩🏾 👩🏼‍❤️‍👩🏿 👩🏼‍❤‍👩🏿 👩🏽‍❤️‍👩🏻 👩🏽‍❤‍👩🏻 👩🏽‍❤️‍👩🏼 👩🏽‍❤‍👩🏼".split(' '))
        addAll("👩🏽‍❤️‍👩🏽 👩🏽‍❤‍👩🏽 👩🏽‍❤️‍👩🏾 👩🏽‍❤‍👩🏾 👩🏽‍❤️‍👩🏿 👩🏽‍❤‍👩🏿 👩🏾‍❤️‍👩🏻 👩🏾‍❤‍👩🏻 👩🏾‍❤️‍👩🏼 👩🏾‍❤‍👩🏼 👩🏾‍❤️‍👩🏽 👩🏾‍❤‍👩🏽 👩🏾‍❤️‍👩🏾 👩🏾‍❤‍👩🏾 👩🏾‍❤️‍👩🏿 👩🏾‍❤‍👩🏿 👩🏿‍❤️‍👩🏻 👩🏿‍❤‍👩🏻 👩🏿‍❤️‍👩🏼 👩🏿‍❤‍👩🏼 👩🏿‍❤️‍👩🏽 👩🏿‍❤‍👩🏽 👩🏿‍❤️‍👩🏾 👩🏿‍❤‍👩🏾 👩🏿‍❤️‍👩🏿 👩🏿‍❤‍👩🏿 👨‍👩‍👦 👨‍👩‍👧 👨‍👩‍👧‍👦 👨‍👩‍👦‍👦 👨‍👩‍👧‍👧 👨‍👨‍👦 👨‍👨‍👧 👨‍👨‍👧‍👦 👨‍👨‍👦‍👦".split(' '))
        addAll("👨‍👨‍👧‍👧 👩‍👩‍👦 👩‍👩‍👧 👩‍👩‍👧‍👦 👩‍👩‍👦‍👦 👩‍👩‍👧‍👧 👨‍👦 👨‍👦‍👦 👨‍👧 👨‍👧‍👦 👨‍👧‍👧 👩‍👦 👩‍👦‍👦 👩‍👧 👩‍👧‍👦 👩‍👧‍👧 🗣️ 🗣 👤 👥 🫂 👪 🧑‍🧑‍🧒 🧑‍🧑‍🧒‍🧒 🧑‍🧒 🧑‍🧒‍🧒 👣 🫆 🐵 🐒 🦍 🦧 🐶 🐕 🦮".split(' '))
        addAll("🐕‍🦺 🐩 🐺 🦊 🦝 🐱 🐈 🐈‍⬛ 🦁 🐯 🐅 🐆 🐴 🫎 🫏 🐎 🦄 🦓 🦌 🦬 🐮 🐂 🐃 🐄 🐷 🐖 🐗 🐽 🐏 🐑 🐐 🐪 🐫 🦙 🦒".split(' '))
        addAll("🐘 🦣 🦏 🦛 🐭 🐁 🐀 🐹 🐰 🐇 🐿️ 🐿 🦫 🦔 🦇 🐻 🐻‍❄️ 🐻‍❄ 🐨 🐼 🦥 🦦 🦨 🦘 🦡 🐾 🦃 🐔 🐓 🐣 🐤 🐥 🐦 🐧 🕊️".split(' '))
        addAll("🕊 🦅 🦆 🦢 🦉 🦤 🪶 🦩 🦚 🦜 🪽 🐦‍⬛ 🪿 🐦‍🔥 🐸 🐊 🐢 🦎 🐍 🐲 🐉 🦕 🦖 🐳 🐋 🐬 🫍 🦭 🐟 🐠 🐡 🦈 🐙 🐚 🪸".split(' '))
        addAll("🪼 🦀 🦞 🦐 🦑 🦪 🐌 🦋 🫌 🐛 🐜 🐝 🪲 🐞 🦗 🪳 🕷️ 🕷 🕸️ 🕸 🦂 🦟 🪰 🪱 🦠 💐 🌸 💮 🪷 🏵️ 🏵 🌹 🥀 🌺 🌻".split(' '))
        addAll("🌼 🌷 🪻 🌱 🪴 🌲 🌳 🌴 🌵 🌾 🌿 ☘️ ☘ 🍀 🍁 🍂 🍃 🪹 🪺 🍄 🪾 🍇 🍈 🍉 🍊 🍋 🍋‍🟩 🍌 🍍 🥭 🍎 🍏 🍐 🍑 🍒".split(' '))
        addAll("🍓 🫐 🥝 🍅 🫒 🥥 🥑 🍆 🥔 🥕 🌽 🌶️ 🌶 🫑 🥒 🫝 🥬 🥦 🧄 🧅 🥜 🫘 🌰 🫚 🫛 🍄‍🟫 🫜 🍞 🥐 🥖 🫓 🥨 🥯 🥞 🧇".split(' '))
        addAll("🧀 🍖 🍗 🥩 🥓 🍔 🍟 🍕 🌭 🥪 🌮 🌯 🫔 🥙 🧆 🥚 🍳 🥘 🍲 🫕 🥣 🥗 🍿 🧈 🧂 🥫 🍱 🍘 🍙 🍚 🍛 🍜 🍝 🍠 🍢".split(' '))
        addAll("🍣 🍤 🍥 🥮 🍡 🥟 🥠 🥡 🍦 🍧 🍨 🍩 🍪 🎂 🍰 🧁 🥧 🍫 🍬 🍭 🍮 🍯 🍼 🥛 ☕ 🫖 🍵 🍶 🍾 🍷 🍸 🍹 🍺 🍻 🥂".split(' '))
        addAll("🥃 🫗 🥤 🧋 🧃 🧉 🧊 🥢 🍽️ 🍽 🍴 🥄 🔪 🫙 🏺 🌍 🌎 🌏 🌐 🗺️ 🗺 🗾 🧭 🏔️ 🏔 ⛰️ ⛰ 🛘 🌋 🗻 🏕️ 🏕 🏖️ 🏖 🏜️".split(' '))
        addAll("🏜 🏝️ 🏝 🏞️ 🏞 🏟️ 🏟 🏛️ 🏛 🏗️ 🏗 🧱 🪨 🪵 🛖 🏘️ 🏘 🏚️ 🏚 🏠 🏡 🏢 🏣 🏤 🏥 🏦 🏨 🏩 🏪 🏫 🏬 🏭 🏯 🏰 💒".split(' '))
        addAll("🗼 🗽 ⛪ 🕌 🛕 🕍 ⛩️ ⛩ 🕋 ⛲ ⛺ 🌁 🌃 🏙️ 🏙 🌄 🌅 🌆 🌇 🌉 ♨️ ♨ 🎠 🛝 🎡 🎢 💈 🎪 🚂 🚃 🚄 🚅 🚆 🚇 🚈".split(' '))
        addAll("🚉 🚊 🚝 🚞 🚋 🚌 🚍 🚎 🚐 🚑 🚒 🚓 🚔 🚕 🚖 🚗 🚘 🚙 🛻 🚚 🚛 🚜 🏎️ 🏎 🏍️ 🏍 🛵 🦽 🦼 🛺 🚲 🛴 🛹 🛼 🚏".split(' '))
        addAll("🛣️ 🛣 🛤️ 🛤 🛢️ 🛢 ⛽ 🛞 🚨 🚥 🚦 🛑 🚧 🛙 ⚓ 🛟 ⛵ 🛶 🚤 🛳️ 🛳 ⛴️ ⛴ 🛥️ 🛥 🚢 ✈️ ✈ 🛩️ 🛩 🛫 🛬 🪂 💺 🚁".split(' '))
        addAll("🚟 🚠 🚡 🛰️ 🛰 🚀 🛸 🛎️ 🛎 🧳 ⌛ ⏳ ⌚ ⏰ ⏱️ ⏱ ⏲️ ⏲ 🕰️ 🕰 🕛 🕧 🕐 🕜 🕑 🕝 🕒 🕞 🕓 🕟 🕔 🕠 🕕 🕡 🕖".split(' '))
        addAll("🕢 🕗 🕣 🕘 🕤 🕙 🕥 🕚 🕦 🌑 🌒 🌓 🌔 🌕 🌖 🌗 🌘 🌙 🌚 🌛 🌜 🌡️ 🌡 ☀️ ☀ 🌝 🌞 🪐 ⭐ 🌟 🌠 🌌 ☁️ ☁ ⛅".split(' '))
        addAll("⛈️ ⛈ 🌤️ 🌤 🌥️ 🌥 🌦️ 🌦 🌧️ 🌧 🌨️ 🌨 🌩️ 🌩 🌪️ 🌪 🌫️ 🌫 🌬️ 🌬 🌀 🌈 🌂 ☂️ ☂ ☔ ⛱️ ⛱ ⚡ ❄️ ❄ ☃️ ☃ ⛄ ☄️".split(' '))
        addAll("☄ 🪋 🔥 💧 🌊 🎃 🎄 🎆 🎇 🧨 ✨ 🎈 🎉 🎊 🎋 🎍 🎎 🎏 🎐 🎑 🧧 🎀 🎁 🎗️ 🎗 🎟️ 🎟 🎫 🎖️ 🎖 🏆 🏅 🥇 🥈 🥉".split(' '))
        addAll("⚽ ⚾ 🥎 🏀 🏐 🏈 🏉 🎾 🥏 🎳 🏏 🏑 🏒 🥍 🏓 🏸 🥊 🥋 🥅 ⛳ ⛸️ ⛸ 🎣 🤿 🎽 🎿 🛷 🥌 🎯 🪀 🪁 🔫 🎱 🔮 🪄".split(' '))
        addAll("🎮 🕹️ 🕹 🎰 🎲 🧩 🧸 🪅 🪩 🪆 ♠️ ♠ ♥️ ♥ ♦️ ♦ ♣️ ♣ ♟️ ♟ 🃏 🀄 🎴 🎭 🖼️ 🖼 🎨 🧵 🪡 🧶 🪢 👓 🕶️ 🕶 🥽".split(' '))
        addAll("🥼 🦺 👔 👕 👖 🧣 🧤 🧥 🧦 👗 👘 🥻 🩱 🩲 🩳 👙 👚 🪭 👛 👜 👝 🛍️ 🛍 🎒 🩴 👞 👟 🥾 🥿 👠 👡 🩰 👢 🪮 👑".split(' '))
        addAll("👒 🎩 🎓 🧢 🪖 ⛑️ ⛑ 📿 💄 💍 💎 🔇 🔈 🔉 🔊 📢 📣 📯 🔔 🔕 🎼 🎵 🎶 🎙️ 🎙 🎚️ 🎚 🎛️ 🎛 🎤 🎧 📻 🎷 🎺 🪊".split(' '))
        addAll("🪗 🎸 🎹 🎻 🪕 🥁 🪘 🪇 🪈 🪉 📱 📲 ☎️ ☎ 📞 📟 📠 🔋 🪫 🔌 💻 🖥️ 🖥 🖨️ 🖨 ⌨️ ⌨ 🖱️ 🖱 🖲️ 🖲 💽 💾 💿 📀".split(' '))
        addAll("🧮 🎥 🎞️ 🎞 📽️ 📽 🎬 📺 📷 📸 📹 📼 🔍 🔎 🕯️ 🕯 💡 🔦 🏮 🪔 📔 📕 📖 📗 📘 📙 📚 📓 📒 📃 📜 📄 📰 🗞️ 🗞".split(' '))
        addAll("📑 🔖 🏷️ 🏷 🪙 💰 🪎 💴 💵 💶 💷 💸 💳 🧾 💹 ✉️ ✉ 📧 📨 📩 📤 📥 📦 📫 📪 📬 📭 📮 🗳️ 🗳 ✏️ ✏ ✒️ ✒ 🖋️".split(' '))
        addAll("🖋 🖊️ 🖊 🖌️ 🖌 🖍️ 🖍 📝 🪌 💼 📁 📂 🗂️ 🗂 📅 📆 🗒️ 🗒 🗓️ 🗓 📇 📈 📉 📊 📋 📌 📍 📎 🖇️ 🖇 📏 📐 ✂️ ✂ 🗃️".split(' '))
        addAll("🗃 🗄️ 🗄 🗑️ 🗑 🔒 🔓 🔏 🔐 🔑 🗝️ 🗝 🪍 🔨 🪓 ⛏️ ⛏ ⚒️ ⚒ 🛠️ 🛠 🗡️ 🗡 ⚔️ ⚔ 💣 🪃 🏹 🛡️ 🛡 🪚 🔧 🪛 🔩 ⚙️".split(' '))
        addAll("⚙ 🗜️ 🗜 ⚖️ ⚖ 🦯 🔗 ⛓️‍💥 ⛓‍💥 ⛓️ ⛓ 🪝 🧰 🧲 🪜 🪏 ⚗️ ⚗ 🧪 🧫 🧬 🔬 🔭 📡 💉 🩸 💊 🩹 🩼 🩺 🩻 🚪 🛗 🪞 🪟".split(' '))
        addAll("🛏️ 🛏 🛋️ 🛋 🪑 🚽 🪠 🚿 🛁 🪤 🪒 🧴 🧷 🧹 🧺 🧻 🪣 🧼 🫧 🪥 🧽 🧯 🛒 🚬 ⚰️ ⚰ 🪦 ⚱️ ⚱ 🧿 🪬 🗿 🪧 🪪 🏧".split(' '))
        addAll("🚮 🚰 ♿ 🚹 🚺 🚻 🚼 🚾 🛂 🛃 🛄 🛅 ⚠️ ⚠ 🚸 ⛔ 🚫 🚳 🚭 🚯 🚱 🚷 📵 🔞 ☢️ ☢ ☣️ ☣ ⬆️ ⬆ ↗️ ↗ ➡️ ➡ ↘️".split(' '))
        addAll("↘ ⬇️ ⬇ ↙️ ↙ ⬅️ ⬅ ↖️ ↖ ↕️ ↕ ↔️ ↔ ↩️ ↩ ↪️ ↪ ⤴️ ⤴ ⤵️ ⤵ 🔃 🔄 🔙 🔚 🔛 🔜 🔝 🛐 ⚛️ ⚛ 🕉️ 🕉 ✡️ ✡".split(' '))
        addAll("☸️ ☸ ☯️ ☯ ✝️ ✝ ☦️ ☦ ☪️ ☪ ☮️ ☮ 🕎 🔯 🪯 ♈ ♉ ♊ ♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ ♓ ⛎ 🔀 🔁 🔂 ▶️ ▶ ⏩ ⏭️".split(' '))
        addAll("⏭ ⏯️ ⏯ ◀️ ◀ ⏪ ⏮️ ⏮ 🔼 ⏫ 🔽 ⏬ ⏸️ ⏸ ⏹️ ⏹ ⏺️ ⏺ ⏏️ ⏏ 🎦 🔅 🔆 📶 🛜 📳 📴 ♀️ ♀ ♂️ ♂ ⚧️ ⚧ ✖️ ✖".split(' '))
        addAll("➕ ➖ ➗ 🟰 ♾️ ♾ ‼️ ‼ ⁉️ ⁉ ❓ ❔ ❕ ❗ 〰️ 〰 💱 💲 ⚕️ ⚕ ♻️ ♻ ⚜️ ⚜ 🔱 📛 🔰 ⭕ ✅ ☑️ ☑ ✔️ ✔ ❌ ❎".split(' '))
        addAll("➰ ➿ 〽️ 〽 ✳️ ✳ ✴️ ✴ ❇️ ❇ ©️ © ®️ ® ™️ ™ 🫟 #️⃣ #⃣ *️⃣ *⃣ 0️⃣ 0⃣ 1️⃣ 1⃣ 2️⃣ 2⃣ 3️⃣ 3⃣ 4️⃣ 4⃣ 5️⃣ 5⃣ 6️⃣ 6⃣".split(' '))
        addAll("7️⃣ 7⃣ 8️⃣ 8⃣ 9️⃣ 9⃣ 🔟 🔠 🔡 🔢 🔣 🔤 🅰️ 🅰 🆎 🅱️ 🅱 🆑 🆒 🆓 ℹ️ ℹ 🆔 Ⓜ️ Ⓜ 🆕 🆖 🅾️ 🅾 🆗 🅿️ 🅿 🆘 🆙 🆚".split(' '))
        addAll("🈁 🈂️ 🈂 🈷️ 🈷 🈶 🈯 🉐 🈹 🈚 🈲 🉑 🈸 🈴 🈳 ㊗️ ㊗ ㊙️ ㊙ 🈺 🈵 🔴 🟠 🟡 🟢 🔵 🟣 🟤 ⚫ ⚪ 🟥 🟧 🟨 🟩 🟦".split(' '))
        addAll("🟪 🟫 ⬛ ⬜ ◼️ ◼ ◻️ ◻ ◾ ◽ ▪️ ▪ ▫️ ▫ 🔶 🔷 🔸 🔹 🔺 🔻 💠 🔘 🔳 🔲 🏁 🚩 🎌 🏴 🏳️ 🏳 🏳️‍🌈 🏳‍🌈 🏳️‍⚧️ 🏳‍⚧️ 🏳️‍⚧".split(' '))
        addAll("🏳‍⚧ 🏴‍☠️ 🏴‍☠ 🇦🇨 🇦🇩 🇦🇪 🇦🇫 🇦🇬 🇦🇮 🇦🇱 🇦🇲 🇦🇴 🇦🇶 🇦🇷 🇦🇸 🇦🇹 🇦🇺 🇦🇼 🇦🇽 🇦🇿 🇧🇦 🇧🇧 🇧🇩 🇧🇪 🇧🇫 🇧🇬 🇧🇭 🇧🇮 🇧🇯 🇧🇱 🇧🇲 🇧🇳 🇧🇴 🇧🇶 🇧🇷".split(' '))
        addAll("🇧🇸 🇧🇹 🇧🇻 🇧🇼 🇧🇾 🇧🇿 🇨🇦 🇨🇨 🇨🇩 🇨🇫 🇨🇬 🇨🇭 🇨🇮 🇨🇰 🇨🇱 🇨🇲 🇨🇳 🇨🇴 🇨🇵 🇨🇶 🇨🇷 🇨🇺 🇨🇻 🇨🇼 🇨🇽 🇨🇾 🇨🇿 🇩🇪 🇩🇬 🇩🇯 🇩🇰 🇩🇲 🇩🇴 🇩🇿 🇪🇦".split(' '))
        addAll("🇪🇨 🇪🇪 🇪🇬 🇪🇭 🇪🇷 🇪🇸 🇪🇹 🇪🇺 🇫🇮 🇫🇯 🇫🇰 🇫🇲 🇫🇴 🇫🇷 🇬🇦 🇬🇧 🇬🇩 🇬🇪 🇬🇫 🇬🇬 🇬🇭 🇬🇮 🇬🇱 🇬🇲 🇬🇳 🇬🇵 🇬🇶 🇬🇷 🇬🇸 🇬🇹 🇬🇺 🇬🇼 🇬🇾 🇭🇰 🇭🇲".split(' '))
        addAll("🇭🇳 🇭🇷 🇭🇹 🇭🇺 🇮🇨 🇮🇩 🇮🇪 🇮🇱 🇮🇲 🇮🇳 🇮🇴 🇮🇶 🇮🇷 🇮🇸 🇮🇹 🇯🇪 🇯🇲 🇯🇴 🇯🇵 🇰🇪 🇰🇬 🇰🇭 🇰🇮 🇰🇲 🇰🇳 🇰🇵 🇰🇷 🇰🇼 🇰🇾 🇰🇿 🇱🇦 🇱🇧 🇱🇨 🇱🇮 🇱🇰".split(' '))
        addAll("🇱🇷 🇱🇸 🇱🇹 🇱🇺 🇱🇻 🇱🇾 🇲🇦 🇲🇨 🇲🇩 🇲🇪 🇲🇫 🇲🇬 🇲🇭 🇲🇰 🇲🇱 🇲🇲 🇲🇳 🇲🇴 🇲🇵 🇲🇶 🇲🇷 🇲🇸 🇲🇹 🇲🇺 🇲🇻 🇲🇼 🇲🇽 🇲🇾 🇲🇿 🇳🇦 🇳🇨 🇳🇪 🇳🇫 🇳🇬 🇳🇮".split(' '))
        addAll("🇳🇱 🇳🇴 🇳🇵 🇳🇷 🇳🇺 🇳🇿 🇴🇲 🇵🇦 🇵🇪 🇵🇫 🇵🇬 🇵🇭 🇵🇰 🇵🇱 🇵🇲 🇵🇳 🇵🇷 🇵🇸 🇵🇹 🇵🇼 🇵🇾 🇶🇦 🇷🇪 🇷🇴 🇷🇸 🇷🇺 🇷🇼 🇸🇦 🇸🇧 🇸🇨 🇸🇩 🇸🇪 🇸🇬 🇸🇭 🇸🇮".split(' '))
        addAll("🇸🇯 🇸🇰 🇸🇱 🇸🇲 🇸🇳 🇸🇴 🇸🇷 🇸🇸 🇸🇹 🇸🇻 🇸🇽 🇸🇾 🇸🇿 🇹🇦 🇹🇨 🇹🇩 🇹🇫 🇹🇬 🇹🇭 🇹🇯 🇹🇰 🇹🇱 🇹🇲 🇹🇳 🇹🇴 🇹🇷 🇹🇹 🇹🇻 🇹🇼 🇹🇿 🇺🇦 🇺🇬 🇺🇲 🇺🇳 🇺🇸".split(' '))
        addAll("🇺🇾 🇺🇿 🇻🇦 🇻🇨 🇻🇪 🇻🇬 🇻🇮 🇻🇳 🇻🇺 🇼🇫 🇼🇸 🇽🇰 🇾🇪 🇾🇹 🇿🇦 🇿🇲 🇿🇼 🏴󠁧󠁢󠁥󠁮󠁧󠁿 🏴󠁧󠁢󠁳󠁣󠁴󠁿 🏴󠁧󠁢󠁷󠁬󠁳󠁿".split(' '))
    }
}
