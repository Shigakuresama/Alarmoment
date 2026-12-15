package app.bridgealarm

// Device hints never gate an alarm, change sync policy or claim Google delivery.
// A user's explicit background restriction has priority over either battery mode.
enum class PowerState {
    RESTRICTED,
    SAVER,
    OPTIMIZED,
    UNRESTRICTED,
}

data class BackgroundAccess(
    val saver: Boolean,
    val restricted: Boolean,
    val exempt: Boolean,
) {
    val state: PowerState
        get() =
            when {
                restricted -> PowerState.RESTRICTED
                exempt -> PowerState.UNRESTRICTED
                saver -> PowerState.SAVER
                else -> PowerState.OPTIMIZED
            }

    fun warnOnHome(linked: Boolean): Boolean = restricted || (linked && state == PowerState.SAVER)

    // Only local system switches. Never add an account, model number or event.
    fun summary(): String {
        fun flag(value: Boolean) = if (value) tr("on", "sí") else tr("off", "no")
        return listOf(
                tr("Battery saver ${flag(saver)}", "Ahorro de batería · ${flag(saver)}"),
                tr(
                    "Background restricted · ${flag(restricted)}",
                    "Segundo plano restringido · ${flag(restricted)}",
                ),
                tr("Battery exemption · ${flag(exempt)}", "Exención de batería · ${flag(exempt)}"),
            )
            .joinToString("\n")
    }
}
