package app.bridgealarm

import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

/** Advance the worker one task at a time, including a save after the receipt was read. */
class GroupRefreshQueueTest {
    private val jobs = ArrayDeque<Runnable>()
    private val serial = Executor { jobs.addLast(it) }

    private fun drain() {
        var left = 10
        while (jobs.isNotEmpty()) {
            check(left-- > 0) { "Refresh cycle" }
            jobs.removeFirst().run()
        }
    }

    @Test
    fun overlappingEditsPublishTheLastTimeOnceAndReleaseWaiters() {
        val log = mutableListOf<String>()
        var time = "08:00"
        lateinit var queue: GroupRefreshQueue
        queue =
            GroupRefreshQueue(serial) {
                log.add(time)
                if (log.size == 1) {
                    time = "07:45"
                    queue.request(true, null)
                    time = "07:30"
                    queue.request(true, null)
                    queue.request(false) { log.add("completed") }
                }
            }
        queue.request(false, null)
        queue.request(true, null)
        assertEquals(1, jobs.size)
        drain()
        assertEquals(listOf("08:00", "07:30", "completed"), log)
    }

    @Test
    fun ordinaryPollsDuringAReadDoNotStartAnExtraRequest() {
        var reads = 0
        lateinit var queue: GroupRefreshQueue
        queue =
            GroupRefreshQueue(serial) {
                reads++
                repeat(5) { queue.request(false, null) }
            }
        repeat(6) { queue.request(false, null) }
        drain()
        assertEquals(1, reads)
    }

    @Test
    fun aFailedReadDoesNotSwallowTheNextEditOrRepeatIt() {
        var reads = 0
        var callbacks = 0
        lateinit var queue: GroupRefreshQueue
        queue =
            GroupRefreshQueue(serial) {
                if (++reads == 1) {
                    queue.request(true) { callbacks++ }
                    error("offline")
                }
            }
        queue.request(false) { callbacks++ }
        assertTrue(runCatching { jobs.removeFirst().run() }.isFailure)
        drain()
        assertEquals(2, reads)
        assertEquals(2, callbacks)
        queue.request(false, null)
        drain()
        assertEquals(3, reads)
    }
}
