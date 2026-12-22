package app.bridgealarm

/** Android's alarm stream. [SoundMonitor] keeps the current value while the app is visible. */
internal data class AlarmLevel(val current: Int, val maximum: Int) {
    val muted
        get() = current == 0
}
