package app.bridgealarm

import java.util.concurrent.Executor

/** Use the Groups serial executor. A queued read will see every edit made before it starts. */
internal class GroupRefreshQueue(private val serial: Executor, private val read: () -> Unit) {
    private var queued = false
    private var running = false

    @Synchronized
    fun request(scheduleChanged: Boolean, done: (() -> Unit)?) {
        // A periodic poll may share the active read. A new local receipt may have missed it.
        if (queued || (running && !scheduleChanged)) {
            if (done != null) serial.execute { done() }
            return
        }
        queued = true
        serial.execute {
            synchronized(this) {
                queued = false
                running = true
            }
            try {
                read()
            } finally {
                synchronized(this) { running = false }
                done?.invoke()
            }
        }
    }
}
