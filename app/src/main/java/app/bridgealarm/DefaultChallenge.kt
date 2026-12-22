package app.bridgealarm

/** Dismiss, until the person stars another challenge. */
internal fun defaultTask(saved: String?) =
    Task.entries.firstOrNull { it.name == saved } ?: Task.SIMPLE

/** The order every list shows. The enum keeps its own, because saved alarms use its names. */
internal val challengeOrder =
    listOf(
        Task.SIMPLE,
        Task.PHRASE,
        Task.MEMORY,
        Task.MATH,
        Task.CODE,
        Task.PHOTO,
        Task.QR,
        Task.RANDOM,
        Task.COMBO,
    )

/** Strict ringing needs a challenge: it swaps Dismiss for a phrase, and gives Dismiss back when off. */
internal data class StrictSwap(val task: Task, val swapped: Boolean = false) {
    fun turn(strict: Boolean) =
        when {
            strict && !task.allowedWithStrictLock -> StrictSwap(Task.PHRASE, swapped = true)
            !strict && swapped -> StrictSwap(Task.SIMPLE)
            else -> this
        }
}
