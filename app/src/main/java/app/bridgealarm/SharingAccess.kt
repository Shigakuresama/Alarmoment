package app.bridgealarm

import android.content.Context
import java.time.DateTimeException
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The date lives only in the form. Only a local mode can cross this boundary. */
internal fun ageCheck(
    year: String,
    month: String,
    day: String,
    today: LocalDate = LocalDate.now(),
): Boolean? {
    if (
        year.length != 4 ||
            month.length !in 1..2 ||
            day.length !in 1..2 ||
            (year + month + day).any { it !in '0'..'9' }
    )
        return null
    val birth =
        try {
            LocalDate.of(year.toInt(), month.toInt(), day.toInt())
        } catch (_: DateTimeException) {
            return null
        }
    if (birth > today || birth < today.minusYears(125)) return null
    return birth <= today.minusYears(18)
}

internal enum class SharingMode {
    ASK,
    PERSONAL,
    OFF,
    ADULT;

    val connected
        get() = this == ADULT

    companion object {
        fun read(value: String?) = entries.firstOrNull { it.name == value } ?: ASK
    }
}

/** Not backed up or carried by Restore Credentials. Every new device starts offline. */
internal class SharingAccess(app: Context) {
    private val prefs =
        app.createDeviceProtectedStorageContext()
            .getSharedPreferences("alarmoment-family", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(SharingMode.read(prefs.getString("mode", null)))
    val mode = current.asStateFlow()
    val allowed
        get() = current.value.connected

    // KTX edit returns Unit. Only enable online tools when the device confirms the write.
    @android.annotation.SuppressLint("UseKtx")
    @Synchronized
    private fun change(expected: SharingMode, next: SharingMode): Boolean {
        if (current.value != expected || !prefs.edit().putString("mode", next.name).commit())
            return false
        current.value = next
        return true
    }

    fun choose(adult: Boolean) =
        change(SharingMode.ASK, if (adult) SharingMode.ADULT else SharingMode.PERSONAL)

    fun disable() = change(current.value, SharingMode.OFF)

    // Only reached after a successful Android device-credential prompt. Never grants access.
    fun resetAfterUnlock(): Boolean {
        val saved = current.value
        return (saved == SharingMode.PERSONAL || saved == SharingMode.OFF) &&
            change(saved, SharingMode.ASK)
    }
}
