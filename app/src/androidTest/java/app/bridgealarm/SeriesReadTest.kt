package app.bridgealarm

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.CursorWrapper
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Read-only provider. A time-only edit can leave Instances with just the first date. */
@SdkSuppress(minSdkVersion = 29)
class SeriesReadTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private val calendar = CalendarChoice("art", 77L, "Art", "art@example.invalid", true, false)
    private val source = Source(calendar.id, Mode.TIMED, 300, Task.MEMORY)

    private class Table(var start: Long) : ContentProvider() {
        var rule = "FREQ=DAILY;COUNT=3"
        var title = "Sketch"
        var dates = listOf<Long>()
        var failure = false
        var skip = 0L

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            val c = MatrixCursor(checkNotNull(projection))
            if (uri == Events.CONTENT_URI) {
                c.newRow()
                    .add(Events._ID, 1L)
                    .add(Events._SYNC_ID, "classes")
                    .add(Events.DTSTART, start)
                    .add(Events.TITLE, title)
                    .add(Events.EVENT_TIMEZONE, "UTC")
                    .add(Events.RRULE, rule)
                if (skip != 0L)
                    c.newRow()
                        .add(Events._ID, 2L)
                        .add(Events._SYNC_ID, "skip")
                        .add(Events.ORIGINAL_ID, 1L)
                        .add(Events.ORIGINAL_INSTANCE_TIME, skip)
                        .add(Events.DTSTART, skip)
                        .add(Events.STATUS, Events.STATUS_CANCELED)
            } else {
                check(uri.path.orEmpty().startsWith("/instances/"))
                dates.forEach { c.newRow().add(Instances.EVENT_ID, 1L).add(Instances.BEGIN, it) }
                if (failure)
                    return object : CursorWrapper(c) {
                        override fun moveToNext(): Boolean {
                            check(position < 0) { "Interrupted while reading the next date" }
                            return super.moveToNext()
                        }
                    }
            }
            return c
        }

        override fun onCreate() = true

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri = error("Read only")

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
            error("Read only")

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = error("Read only")
    }

    private val table =
        Table(now + 3_600_000L).apply {
            attachInfo(
                InstrumentationRegistry.getInstrumentation().targetContext,
                ProviderInfo().apply {
                    authority = Events.CONTENT_URI.authority
                    exported = true
                },
            )
        }
    private val feed = CalendarFeed(ContentResolver.wrap(table))
    private var saved = emptyList<Alarm>()
    private val active
        get() = saved.filter { it.active }.sortedBy { it.start }

    private fun refresh(vararg starts: Long): CalendarScan {
        table.dates = starts.toList()
        val scan = feed.read(calendar, now, saved)
        val changes =
            CalendarPlanner.changes(listOf(ReadCalendar(source, calendar, scan)), saved, now)
        saved = (saved + changes.map { it.next }).associateBy { it.id }.values.toList()
        return scan
    }

    @Test
    fun providerNeverTurnsAnOverlongTitleIntoAPartialAnswer() {
        val literal = source.copy(task = Task.PHRASE, phraseStyle = PhraseStyle.EVENT_TITLE)
        fun read(title: String, previous: List<Alarm>): List<Alarm> {
            table.title = title
            table.dates = List(3) { table.start + it * day }
            val results = ReadCalendar(literal, calendar, feed.read(calendar, now, previous))
            return CalendarPlanner.changes(listOf(results), previous, now).map { it.next }
        }
        val accepted = "a".repeat(160)
        val first = read(accepted, emptyList())
        assertEquals(3, first.size)
        assertTrue(first.all { it.phrase == accepted })
        val oversized = "a".repeat(158) + " meeting"
        val updated = read(oversized, first)
        assertEquals(first.map { it.id }, updated.map { it.id })
        assertTrue(updated.all { it.phrase == CalendarPhrases.text(literal, calendar.name) })
        assertTrue(read(oversized, updated).isEmpty())
    }

    @Test
    fun aClockEditWithOneReportedDatePreservesTheRestUntilSync() {
        val old = table.start
        refresh(old, old + day, old + 2 * day)
        assertEquals(3, active.size)
        val moved = old - 900_000L
        table.start = moved
        val scan = refresh(moved)
        val expected = listOf(moved, moved + day, moved + 2 * day)
        assertEquals(expected, active.map { it.start })
        assertEquals(expected.map { it - 300_000L }, active.map { it.fire })
        assertTrue(scan.seriesUnavailable)
        val ids = active.map { it.id }
        refresh(moved)
        assertEquals(ids, active.map { it.id })
        assertFalse(refresh(*expected.toLongArray()).seriesUnavailable)
        assertEquals(ids, active.map { it.id })
    }

    @Test
    fun aFailedReadPreservesDatesAndAShorterRuleActuallyRemovesThem() {
        val old = table.start
        refresh(old, old + day, old + 2 * day)
        val before = saved
        table.start -= 900_000L
        table.failure = true
        assertTrue(refresh(table.start, table.start + day).seriesUnavailable)
        assertEquals(before, saved)
        table.failure = false
        table.rule = "FREQ=DAILY;COUNT=1"
        assertFalse(refresh(table.start).seriesUnavailable)
        assertEquals(listOf(table.start), active.map { it.start })
    }

    @Test
    fun aCancelledOccurrenceWinsOverItsSeries() {
        val old = table.start
        refresh(old, old + day, old + 2 * day)
        table.skip = old + day
        refresh(old, old + day, old + 2 * day)
        assertEquals(listOf(old, old + 2 * day), active.map { it.start })
    }
}
