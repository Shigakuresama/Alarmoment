package app.bridgealarm

import java.util.concurrent.Executor

/** How far a read goes. */
internal enum class Reach {
    /** A routine look at this phone. After a visit that failed, the service is left alone. */
    LOOK,
    /** Something happened on this phone. The service hears about it if that is news. */
    TELL,
    /** The service is asked, whatever this phone knows. */
    ASK,
}

/** Use the Groups serial executor. A queued read will see every edit made before it starts. */
internal class GroupRefreshQueue(
    private val serial: Executor,
    private val read: (Reach) -> Unit,
) {
    private var queued: Reach? = null
    private var running: Reach? = null

    fun request(scheduleChanged: Boolean, done: (() -> Unit)?) =
        add(Reach.ASK, scheduleChanged, done)

    fun tell(scheduleChanged: Boolean, done: (() -> Unit)?) =
        add(if (scheduleChanged) Reach.TELL else Reach.LOOK, scheduleChanged, done)

    @Synchronized
    private fun add(wanted: Reach, scheduleChanged: Boolean, done: (() -> Unit)?) {
        val waiting = queued
        if (waiting != null) queued = maxOf(waiting, wanted)
        // A periodic poll may share the active read. A new local receipt may have missed it.
        if (waiting != null || (!scheduleChanged && running?.let { it >= wanted } == true)) {
            if (done != null) serial.execute { done() }
            return
        }
        queued = wanted
        serial.execute {
            val reach =
                synchronized(this) {
                    checkNotNull(queued).also {
                        queued = null
                        running = it
                    }
                }
            try {
                read(reach)
            } finally {
                synchronized(this) { running = null }
                done?.invoke()
            }
        }
    }
}
