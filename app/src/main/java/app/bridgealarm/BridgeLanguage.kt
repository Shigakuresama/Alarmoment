package app.bridgealarm

import android.content.Context
import androidx.core.content.edit
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Per-app locales can be unavailable before the first unlock. Keep only the language
// code in device storage, never the account or the calendar in this fallback.
object BridgeLanguage {
    private const val KEY = "ringLanguage"
    @Volatile private var active: String? = null

    fun choose(unlocked: Boolean, system: String, saved: String?): String {
        val language = if (!unlocked && saved in setOf("en", "es")) saved else system
        return if (language == "es") "es" else "en"
    }

    val spanish: Boolean
        get() = (active ?: Locale.getDefault().language) == "es"

    val locale: Locale
        get() {
            val device = Locale.getDefault()
            val language = if (spanish) "es" else "en"
            return if (device.language == language) device else Locale.forLanguageTag(language)
        }

    fun refresh(context: Context) {
        val unlocked = context.unlocked()
        val prefs =
            context
                .createDeviceProtectedStorageContext()
                .getSharedPreferences("wake", Context.MODE_PRIVATE)
        val system =
            context.resources.configuration.locales[0]?.language ?: Locale.getDefault().language
        val last = prefs.getString(KEY, null)
        val selected = if (unlocked) AppLocale.selected(context).ifBlank { system } else system
        val actual = choose(unlocked, selected, last)
        active = actual
        if (unlocked && actual != last) prefs.edit { putString(KEY, actual) }
    }
}

/** The pattern of a short date, as each language writes it: "Fri, Jan 1" or "vie 1 ene". */
internal val shortDate: String
    get() = if (BridgeLanguage.spanish) "EEE d MMM" else "EEE, MMM d"

internal fun LocalDate.short(): String =
    format(DateTimeFormatter.ofPattern(shortDate, BridgeLanguage.locale))

/** Spanish says "la 1:05" but "las 2:05". [clock] is a time as this phone writes it. */
internal fun las(clock: String) =
    (if (clock.startsWith("1:") || clock.startsWith("01:")) "la " else "las ") + clock

/** For dates that can be more than a year away. */
internal fun LocalDate.shortWithYear(): String =
    format(
        DateTimeFormatter.ofPattern(
            if (BridgeLanguage.spanish) "$shortDate yyyy" else "$shortDate, yyyy",
            BridgeLanguage.locale,
        ),
    )
