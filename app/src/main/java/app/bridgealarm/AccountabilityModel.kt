package app.bridgealarm

import org.json.JSONObject

internal const val MINUTE_MS = 60_000L
internal const val MIN_CHECKIN_INTERVAL_MS = MINUTE_MS
internal const val MAX_CHECKIN_INTERVAL_MS = 24 * 3_600_000L
internal const val MIN_RESPONSE_WINDOW_MS = MINUTE_MS
internal const val MAX_RESPONSE_WINDOW_MS = 3_600_000L
internal const val MAX_LOCK_EDITS_BEFORE_MS = 7 * 86_400_000L

/** Presets in minutes. Any whole number of minutes or hours within the limits also works. */
internal val checkinIntervalPresets = listOf(30, 60, 120)
internal val responseWindowPresets = listOf(5, 10, 15)
internal val checkinLockPresets = listOf(0, 15, 30, 60, 120)

/** A strict friend check-in as the person sets it up, before it goes to the service. */
internal data class StrictCheckDraft(
    val strict: Boolean = false,
    val intervalMinutes: Long = 60,
    val windowMinutes: Long = 10,
    val lockMinutes: Long = 0,
    val lockInvalid: Boolean = false,
) {
    val checkinIntervalMs
        get() = intervalMinutes * MINUTE_MS

    val responseWindowMs
        get() = windowMinutes * MINUTE_MS

    val lockEditsBeforeMs
        get() = lockMinutes * MINUTE_MS

    /** Null when the service will accept it, otherwise what to fix. */
    fun problem(): String? {
        if (!strict) return null
        return when {
            checkinIntervalMs !in MIN_CHECKIN_INTERVAL_MS..MAX_CHECKIN_INTERVAL_MS ->
                tr(
                    "Choose a check-in interval from 1 minute to 24 hours.",
                    "Elige un intervalo de 1 minuto a 24 horas.",
                )
            responseWindowMs !in MIN_RESPONSE_WINDOW_MS..MAX_RESPONSE_WINDOW_MS ->
                tr(
                    "Choose a response window from 1 to 60 minutes.",
                    "Elige un margen de respuesta de 1 a 60 minutos.",
                )
            responseWindowMs >= checkinIntervalMs ->
                tr(
                    "The response window must be shorter than the check-in interval.",
                    "El margen de respuesta debe ser menor que el intervalo.",
                )
            lockInvalid ->
                tr(
                    "Enter a whole number of minutes or hours for the edit lock.",
                    "Escribe un número entero de minutos u horas para bloquear cambios.",
                )
            lockEditsBeforeMs !in 0..MAX_LOCK_EDITS_BEFORE_MS ->
                tr(
                    "Lock changes at most 7 days before.",
                    "Bloquea los cambios como máximo 7 días antes.",
                )
            else -> null
        }
    }

    /** Adds the strict fields to a requestCheck body. A relaxed check-in sends none. */
    fun applyTo(body: JSONObject): JSONObject {
        if (!strict) return body
        return body
            .put("strict", true)
            .put("checkinIntervalMs", checkinIntervalMs)
            .put("responseWindowMs", responseWindowMs)
            .put("lockEditsBeforeMs", lockEditsBeforeMs)
    }
}

/** Parse what the person typed as a whole number of minutes, or of hours when [hours]. */
internal fun typedMinutes(text: String, hours: Boolean): Long? {
    val value = text.trim().toLongOrNull()?.takeIf { it in 1..10_080 } ?: return null
    return if (hours) value * 60 else value
}

internal fun durationLabel(minutes: Long): String =
    when {
        minutes <= 0 -> tr("Off", "Desactivado")
        minutes % 60 == 0L -> tr("${minutes / 60} h", "${minutes / 60} h")
        minutes > 60 -> tr("${minutes / 60} h ${minutes % 60} min", "${minutes / 60} h ${minutes % 60} min")
        else -> tr("$minutes min", "$minutes min")
    }

/** Whole days left on the cheat banner, rounding up so a fresh banner says 7. */
internal fun cheatDaysLeft(until: Long, now: Long): Int =
    if (until <= now) 0 else ((until - now + 86_399_999L) / 86_400_000L).toInt()

internal fun cheatBannerMessage() =
    tr(
        "You have cheated your way out of the alarm. Do you feel proud? Be accountable.",
        "Hiciste trampa para salir de la alarma. ¿Te sientes orgulloso? Sé responsable.",
    )

internal fun cheatDaysLabel(days: Int) =
    if (days == 1) tr("1 day left", "1 día restante")
    else tr("$days days left", "$days días restantes")

internal fun cheatReasonLabel(reason: String) =
    when (reason) {
        "reboot" -> tr("Phone restarted during the lock", "Se reinició el teléfono durante el bloqueo")
        "force_stop" -> tr("Alarmoment was force-stopped", "Se forzó la detención de Alarmoment")
        "clock_tamper" -> tr("The clock was changed", "Se cambió la hora")
        "permission_revoked" -> tr("Access was turned off", "Se desactivó un permiso")
        "emergency_exit" -> tr("Emergency exit used", "Se usó la salida de emergencia")
        "uninstall_reinstall" -> tr("App reinstalled", "Se reinstaló la app")
        else -> tr("Lock bypassed", "Bloqueo evadido")
    }

/** Minutes, rounded up, until a strict check-in unlocks fairly without the friend's answer. */
internal fun minutesToDeadline(deadline: Long, now: Long): Long =
    if (deadline <= now) 0 else (deadline - now + MINUTE_MS - 1) / MINUTE_MS
