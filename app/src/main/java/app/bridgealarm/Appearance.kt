package app.bridgealarm

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

internal enum class Appearance(val mode: Int) {
    PHONE(UiModeManager.MODE_NIGHT_AUTO),
    LIGHT(UiModeManager.MODE_NIGHT_NO),
    DARK(UiModeManager.MODE_NIGHT_YES);

    fun dark(phoneDark: Boolean) = this == DARK || (this == PHONE && phoneDark)

    fun label() = when (this) {
        PHONE -> tr("Phone setting", "Como el teléfono")
        LIGHT -> tr("Light", "Claro")
        DARK -> tr("Dark", "Oscuro")
    }

    fun select(activity: MainActivity) {
        preferences(activity).edit { putString(KEY, name) }
        // UiModeManagerService maps AUTO to UI_MODE_NIGHT_UNDEFINED for per-app mode.
        if (Build.VERSION.SDK_INT >= 31)
            activity.getSystemService(UiModeManager::class.java).setApplicationNightMode(mode)
        else activity.recreate()
    }

    companion object {
        private const val KEY = "appearance"
        private fun preferences(context: Context) =
            context.createDeviceProtectedStorageContext().getSharedPreferences("wake", Context.MODE_PRIVATE)

        fun from(value: String?) = entries.find { it.name == value } ?: PHONE
        fun selected(context: Context) = from(preferences(context).getString(KEY, null))

        /**
         * Up to Android 11 the app applies the choice itself (see [AppLocale.wrap]). Later versions
         * remember it for the app, but don't know a choice made before the phone was updated.
         */
        fun restore(app: Context) {
            if (Build.VERSION.SDK_INT < 31) return
            val shown = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val night = shown == Configuration.UI_MODE_NIGHT_YES
            val chosen = selected(app)
            if (chosen.dark(night) != night) runCatching {
                app.getSystemService(UiModeManager::class.java).setApplicationNightMode(chosen.mode)
            }
        }
    }
}

@Composable
internal fun AppearanceSetting(a: MainActivity) {
    // Changing to a mode already matching the phone causes no configuration change.
    var current by remember(a) { mutableStateOf(Appearance.selected(a)) }
    Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("Appearance", "Apariencia"), style = type.titleMedium)
        BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
            val stacked = maxWidth / LocalDensity.current.fontScale < 255.dp
            @Composable fun Option(choice: Appearance, modifier: Modifier) {
                val selected = current == choice
                val shape = RoundedCornerShape(16.dp)
                val target = modifier.clip(shape)
                    .background(if (selected) colors.secondaryContainer else colors.surface)
                    .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
                    .selectable(selected, role = Role.RadioButton) {
                        if (!selected) {
                            current = choice
                            choice.select(a)
                        }
                    }.padding(7.dp)
                if (stacked) Row(target, verticalAlignment = Alignment.CenterVertically) {
                    AppearancePreview(choice, Modifier.width(64.dp))
                    Text(choice.label(), Modifier.padding(start = 10.dp), style = type.labelLarge)
                } else Column(target, horizontalAlignment = Alignment.CenterHorizontally) {
                    AppearancePreview(choice, Modifier.fillMaxWidth())
                    Text(choice.label(), Modifier.padding(top = 6.dp), style = type.labelLarge, textAlign = TextAlign.Center)
                }
            }
            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (choice in Appearance.entries) Option(choice, Modifier.fillMaxWidth())
            } else Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (choice in Appearance.entries) Option(choice, Modifier.weight(1f).fillMaxHeight())
            }
        }
        Hint(tr("Home screen widgets follow your phone.", "Los widgets de inicio siguen el modo del teléfono."))
    }
}

@Composable
private fun AppearancePreview(choice: Appearance, modifier: Modifier) {
    Canvas(modifier.height(60.dp).clip(RoundedCornerShape(10.dp))) {
        val w = size.width
        val h = size.height
        for (dark in listOf(false, true)) {
            if (choice.dark(dark) != dark) continue
            val split = choice == Appearance.PHONE
            clipRect(left = if (split && dark) w / 2 else 0f, right = if (split && !dark) w / 2 else w) {
                drawRect(if (dark) Color(0xff111123) else Color(0xffeeebfa))
                val accent = if (dark) Lavender else Color(0xff5446b7)
                drawCircle(if (dark) Lavender else Peach, h * .09f, Offset(w * .2f, h * .19f))
                for (y in listOf(.37f, .68f)) {
                    drawRoundRect(if (dark) Color(0xff34334f) else Color.White,
                        Offset(w * .08f, h * y), Size(w * .84f, h * .24f), CornerRadius(5.dp.toPx()))
                    drawRoundRect(accent, Offset(w * .16f, h * (y + .09f)), Size(w * .3f, h * .06f), CornerRadius(2.dp.toPx()))
                    drawCircle(if (y < .5f) accent else Color.Gray, h * .065f, Offset(w * .78f, h * (y + .12f)))
                }
            }
        }
    }
}
