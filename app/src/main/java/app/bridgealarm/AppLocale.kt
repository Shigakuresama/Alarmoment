package app.bridgealarm

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import java.util.Locale

/** An empty choice follows future device language changes. Android 13+ owns per-app selection. */
internal object AppLocale {
    private const val KEY = "appLanguage"

    private fun Context.preferences() =
        createDeviceProtectedStorageContext().getSharedPreferences("wake", Context.MODE_PRIVATE)

    fun selected(context: Context): String {
        val value =
            if (Build.VERSION.SDK_INT >= 33)
                context.getSystemService(LocaleManager::class.java).applicationLocales[0]?.language
            else context.preferences().getString(KEY, "")
        return value?.takeIf { it == "es" || it == "en" }.orEmpty()
    }

    fun apply(activity: MainActivity, code: String) {
        if (code !in listOf("", "en", "es") || selected(activity) == code) return
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                LocaleList.forLanguageTags(code)
        } else {
            activity.preferences().edit { putString(KEY, code) }
            BridgeLanguage.refresh(activity.applicationContext)
            activity.recreate()
        }
    }

    fun wrap(context: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return context
        val code = selected(context)
        val appearance = if (Build.VERSION.SDK_INT < 31) Appearance.selected(context) else Appearance.PHONE
        if (code.isBlank() && appearance == Appearance.PHONE) return context
        val config = Configuration().apply {
            if (code.isNotBlank()) setLocale(Locale.forLanguageTag(code))
            if (appearance != Appearance.PHONE)
                uiMode = if (appearance == Appearance.DARK) Configuration.UI_MODE_NIGHT_YES
                    else Configuration.UI_MODE_NIGHT_NO
        }
        return context.createConfigurationContext(config)
    }
}

@Composable
internal fun LanguageSetting(a: MainActivity) {
    val current = remember(a, a.tick) { AppLocale.selected(a) }
    Column(
        Modifier.fillMaxWidth().padding(17.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Outlined.Language, null, tint = colors.primary)
            Text(
                tr("Language", "Idioma"),
                style = type.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Choices(
            listOf("", "en", "es"),
            current,
            {
                when (it) {
                    "es" -> "Español"
                    "en" -> "English"
                    else -> tr("Device", "Dispositivo")
                }
            },
        ) {
            AppLocale.apply(a, it)
        }
        if (current.isBlank())
            Hint(
                tr(
                    "Follows your phone. Other languages use English.",
                    "Sigue a tu teléfono. Para otros idiomas se usa inglés.",
                ),
            )
    }
}
