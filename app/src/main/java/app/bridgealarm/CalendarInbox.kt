package app.bridgealarm

// Mutable only on Engine's single writer thread. Collapse ordinary change storms
// into one trailing read. Explicit selections remain distinct and ordered.
internal data class ScanRequest(
    val askAdapter: Boolean = false,
    val manual: Boolean = false,
    val selection: EventSelection? = null,
    val completions: List<() -> Unit> = emptyList(),
) {
    fun finish() {
        completions.forEach { runCatching { it() } }
    }
}

internal class CalendarInbox {
    private val waiting = ArrayDeque<ScanRequest>()
    private var busy = false

    fun add(request: ScanRequest) {
        val last = waiting.lastOrNull()
        if (last != null && request.selection == null && last.selection == null) {
            waiting.removeLast()
            waiting.addLast(
                ScanRequest(
                    askAdapter = last.askAdapter || request.askAdapter,
                    manual = last.manual || request.manual,
                    completions = last.completions + request.completions,
                ),
            )
        } else waiting.addLast(request)
    }

    fun next(): ScanRequest? {
        if (busy || waiting.isEmpty()) return null
        busy = true
        return waiting.removeFirst()
    }

    fun retry(request: ScanRequest) {
        waiting.addFirst(request)
    }

    fun finished() {
        busy = false
    }
}

internal data class CalendarBatch(
    val checked: Long,
    val choices: List<CalendarChoice> = emptyList(),
    val reports: Map<String, CalendarReport> = emptyMap(),
    val automatic: Boolean? = null,
    val changes: List<CalendarChange> = emptyList(),
    val error: String = "",
    val skipped: Int = 0,
) {
    // A snooze, answer or manual edit may have committed while the provider was busy.
    // Never allow a revision made from an older snapshot to replace the newer one.
    fun matches(current: List<Alarm>): Boolean {
        val byId = current.associateBy { it.id }
        return changes.all { byId[it.next.id] == it.previous }
    }
}
