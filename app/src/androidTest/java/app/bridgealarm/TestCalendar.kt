package app.bridgealarm

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.provider.CalendarContract as C
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import androidx.test.platform.app.InstrumentationRegistry

/** A local calendar on the test phone. Only tests write to it: the app has read access only. */
internal class TestCalendar(
    private val resolver: ContentResolver,
    private val name: String,
    private val account: String,
) {
    private fun Uri.asAdapter() =
        buildUpon()
            .appendQueryParameter(C.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(Calendars.ACCOUNT_NAME, account)
            .appendQueryParameter(Calendars.ACCOUNT_TYPE, C.ACCOUNT_TYPE_LOCAL)
            .build()

    private fun <T> write(block: () -> T): T {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.adoptShellPermissionIdentity(Manifest.permission.WRITE_CALENDAR)
        try {
            return block()
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }

    private val uri = write {
        checkNotNull(
            resolver.insert(
                Calendars.CONTENT_URI.asAdapter(),
                ContentValues().apply {
                    put(Calendars.ACCOUNT_NAME, account)
                    put(Calendars.ACCOUNT_TYPE, C.ACCOUNT_TYPE_LOCAL)
                    put(Calendars.NAME, name.lowercase())
                    put(Calendars.OWNER_ACCOUNT, account)
                    put(Calendars.CALENDAR_DISPLAY_NAME, name)
                    put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
                    put(Calendars.SYNC_EVENTS, 1)
                    put(Calendars.VISIBLE, 1)
                    put(Calendars.CALENDAR_TIME_ZONE, "UTC")
                },
            ),
        )
    }

    fun add(title: String, start: Long, end: Long, allDay: Boolean = false) = write {
        checkNotNull(
            resolver.insert(
                Events.CONTENT_URI.asAdapter(),
                ContentValues().apply {
                    put(Events.CALENDAR_ID, ContentUris.parseId(uri))
                    put(Events.TITLE, title)
                    put(Events.EVENT_TIMEZONE, "UTC")
                    put(Events.DTSTART, start)
                    put(Events.DTEND, end)
                    if (allDay) put(Events.ALL_DAY, 1)
                },
            ),
        )
    }

    fun remove() = write { resolver.delete(uri.asAdapter(), null, null) }
}
