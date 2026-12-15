package app.bridgealarm

import android.content.Context
import androidx.core.content.edit
import java.util.Locale

// Per-app locales can be unavailable before the first unlock. Keep only the language
// code in device storage, never the account or the calendar in this fallback.
object BridgeLanguage {
    private const val KEY = "ringLanguage"
    @Volatile private var directBoot: String? = null

    fun choose(unlocked: Boolean, system: String, saved: String?): String {
        val language = if (!unlocked && saved in setOf("en", "es")) saved else system
        return if (language == "es") "es" else "en"
    }

    val spanish: Boolean
        get() = (directBoot ?: Locale.getDefault().language) == "es"

    fun refresh(context: Context) {
        val unlocked = context.unlocked()
        if (unlocked) directBoot = null
        val prefs =
            context
                .createDeviceProtectedStorageContext()
                .getSharedPreferences("wake", Context.MODE_PRIVATE)
        val system =
            context.resources.configuration.locales[0]?.language ?: Locale.getDefault().language
        val last = prefs.getString(KEY, null)
        val actual = choose(unlocked, system, last)
        if (!unlocked) directBoot = actual
        else if (actual != last) prefs.edit { putString(KEY, actual) }
    }
}
