package app.bridgealarm

import android.content.*
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract.Calendars
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

@SdkSuppress(minSdkVersion = 29)
class CalendarColorTest {
    @Test
    fun readsFreshColorAndToleratesMissingColumn() {
        var color: Int? = -1
        var supported = true
        val provider = object : ContentProvider() {
            override fun query(
                uri: Uri, projection: Array<out String>?, selection: String?,
                selectionArgs: Array<out String>?, sortOrder: String?,
            ): MatrixCursor {
                val fields = checkNotNull(projection)
                require(supported || Calendars.CALENDAR_COLOR !in fields)
                val result = MatrixCursor(fields)
                val row = result.newRow()
                    .add(Calendars._ID, 11L)
                    .add(Calendars.ACCOUNT_TYPE, "com.google")
                    .add(Calendars.ACCOUNT_NAME, "studio@example.invalid")
                    .add(Calendars.NAME, "Studio")
                    .add(Calendars.SYNC_EVENTS, 1)
                if (Calendars.CALENDAR_COLOR in fields) row.add(Calendars.CALENDAR_COLOR, color)
                return result
            }

            override fun onCreate() = true
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri = error("Read only")
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
                error("Read only")
            override fun update(
                uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?,
            ): Int = error("Read only")
        }
        provider.attachInfo(
            InstrumentationRegistry.getInstrumentation().targetContext,
            ProviderInfo().apply { authority = Calendars.CONTENT_URI.authority; exported = true },
        )
        val feed = CalendarFeed(ContentResolver.wrap(provider))
        val first = feed.choices().single()
        assertEquals(color, first.calendarColor)
        color = -16777216
        assertEquals(first.copy(calendarColor = color), feed.choices().single())
        color = null
        assertNull(feed.choices().single().calendarColor)
        supported = false
        assertEquals(first.copy(calendarColor = null), feed.choices().single())
    }
}
