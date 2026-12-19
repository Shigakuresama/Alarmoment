package app.bridgealarm

internal const val SETUP_DONE = "alarmoment.setup.dismissed"

internal enum class OpeningPage {
    LOADING,
    WELCOME,
    ALARMS,
    READ_ERROR,
}

/** An empty first snapshot can mean Room is still opening an existing Beta 10 database. */
internal fun ViewData.openingPage(): OpeningPage =
    when {
        !ready && error.isNotEmpty() -> OpeningPage.READ_ERROR
        !ready -> OpeningPage.LOADING
        alarms.isEmpty() && sources.isEmpty() -> OpeningPage.WELCOME
        else -> OpeningPage.ALARMS
    }

internal enum class SetupStep {
    WELCOME,
    TIMING,
    ALERTS,
    LOCK_SCREEN,
    OVER_APPS,
    SOUND,
    CALENDAR;

    fun ready(status: DeviceStatus): Boolean =
        when (this) {
            TIMING -> status.exact
            ALERTS -> status.notifications && !status.disabledChannel && status.backup
            LOCK_SCREEN -> status.full
            CALENDAR -> status.calendar
            WELCOME,
            OVER_APPS,
            SOUND -> false
        }

    /** The OS is authoritative. A skipped step is never recorded as granted. */
    fun next(status: DeviceStatus): SetupStep =
        alarmAccess.firstOrNull { it.ordinal > ordinal && !it.ready(status) }
            // Every run explains the two optional over-apps choices once before the summary.
            ?: if (ordinal < OVER_APPS.ordinal && AlarmDisplay.available) OVER_APPS else SOUND

    companion object {
        val alarmAccess = listOf(TIMING, ALERTS, LOCK_SCREEN)

        fun outstanding(status: DeviceStatus) = alarmAccess.filterNot { it.ready(status) }
    }
}
