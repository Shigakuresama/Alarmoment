package app.bridgealarm

import android.content.SharedPreferences
import androidx.core.content.edit

internal enum class Diagnostic {
    HOURLY_NEXT_COMPUTED, QUIET_HOURS_SUPPRESSED_HOURLY, QUIET_HOURS_BYPASSED_NON_HOURLY,
    REPEAT_ENDED_DURATION, REPEAT_STOPPED_EARLY, SLOT_DISPLACED_128, OVERDUE_DETECTED,
    AUDIO_ROUTE_RESOLVED
}

internal class AlarmDiagnostics(private val prefs: SharedPreferences) {
    private fun entries() = prefs.getString("transitions", "").orEmpty().split(',')
        .mapNotNull { code -> Diagnostic.entries.find { it.name == code } }

    @Synchronized fun record(code: Diagnostic) {
        val recent = (entries() + code).takeLast(100)
        prefs.edit { putString("transitions", recent.joinToString(",")) }
    }
    fun summary() = entries().groupingBy { it }.eachCount().entries.joinToString("\n")
}
